package com.siya.assistant.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.siya.assistant.actions.DeviceActionExecutor
import com.siya.assistant.data.model.AssistantSettings
import com.siya.assistant.data.model.ChatMessage
import com.siya.assistant.data.model.ChatSession
import com.siya.assistant.data.model.MessageRole
import com.siya.assistant.data.model.NoteItem
import com.siya.assistant.data.model.PendingImage
import com.siya.assistant.data.model.PersonalityMode
import com.siya.assistant.data.model.ReminderItem
import com.siya.assistant.data.model.SiyaUiState
import com.siya.assistant.data.model.SpeechLanguage
import com.siya.assistant.data.model.ThemeMode
import com.siya.assistant.data.remote.GeminiInteractionsClient
import com.siya.assistant.data.storage.LocalStore
import com.siya.assistant.data.storage.SecureKeyStore
import com.siya.assistant.voice.VoiceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

class SiyaViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val keyStore = SecureKeyStore(appContext)
    private val localStore = LocalStore(appContext)
    private val geminiClient = GeminiInteractionsClient()

    private val actionExecutor = DeviceActionExecutor(
        context = appContext,
        onAddReminder = { title, timeLabel -> addReminderInternal(title, timeLabel) },
        onAddNote = { title, content -> addNoteInternal(title, content) }
    )

    val voiceManager = VoiceManager(
        context = appContext,
        onFinalTranscript = { spoken ->
            handleVoiceTranscript(spoken)
        },
        onVoiceError = { err ->
            showToast(err)
        }
    )

    private val _uiState = MutableStateFlow(SiyaUiState())
    val uiState: StateFlow<SiyaUiState> = _uiState.asStateFlow()

    val isListening: StateFlow<Boolean> = voiceManager.isListening
    val isSpeaking: StateFlow<Boolean> = voiceManager.isSpeaking
    val partialTranscript: StateFlow<String> = voiceManager.partialTranscript
    val rmsLevel: StateFlow<Float> = voiceManager.rmsLevel

    init {
        loadInitialData()
    }

    private fun loadInitialData() {
        viewModelScope.launch {
            val sessions = localStore.loadSessions()
            val reminders = localStore.loadReminders()
            val notes = localStore.loadNotes()
            val settings = localStore.loadSettings()
            val initialSessions = if (sessions.isEmpty()) listOf(ChatSession()) else sessions
            voiceManager.setLanguage(settings.speechLanguage.code)

            _uiState.update {
                it.copy(
                    sessions = initialSessions,
                    activeSessionId = initialSessions.first().id,
                    reminders = reminders,
                    notes = notes,
                    settings = settings,
                    hasApiKey = keyStore.hasApiKey(),
                    apiKeyMasked = keyStore.getMaskedKey()
                )
            }
        }
    }

    private fun handleVoiceTranscript(spoken: String) {
        if (spoken.isBlank()) return
        sendMessage(spoken, autoSpeak = true)
    }

    fun sendMessage(rawText: String, autoSpeak: Boolean = false) {
        val state = _uiState.value
        val pendingImg = state.pendingImage
        val text = rawText.trim()
        if (text.isEmpty() && pendingImg == null) return
        if (state.isSending) return

        val activeSession = state.activeSession ?: ChatSession()
        val userMsg = ChatMessage(
            role = MessageRole.USER,
            text = text.ifBlank { "Is photo ko detail mein samjhao." },
            localImagePath = pendingImg?.localPath
        )

        val updatedTitle = if (activeSession.messages.isEmpty()) {
            userMsg.text.take(36).trim().ifBlank { "Photo chat" }
        } else {
            activeSession.title
        }

        val sessionWithUser = activeSession.copy(
            title = updatedTitle,
            messages = activeSession.messages + userMsg,
            updatedAt = System.currentTimeMillis()
        )

        val newSessions = upsertSession(state.sessions, sessionWithUser)
        _uiState.update {
            it.copy(
                sessions = newSessions,
                activeSessionId = sessionWithUser.id,
                pendingImage = null,
                isSending = true,
                statusText = if (keyStore.hasApiKey()) "Siya soch rahi hai..." else "Demo command check ho raha hai..."
            )
        }

        viewModelScope.launch {
            localStore.saveSessions(newSessions)

            val apiKey = keyStore.getApiKey()
            val result = runCatching {
                if (!apiKey.isNullOrBlank()) {
                    geminiClient.sendMessage(
                        apiKey = apiKey,
                        modelId = state.settings.modelId,
                        personality = state.settings.personality,
                        userText = userMsg.text,
                        localImagePath = pendingImg?.localPath,
                        previousInteractionId = activeSession.lastInteractionId,
                        executeTool = { call ->
                            _uiState.update { it.copy(statusText = "Running: ${call.name.replace('_', ' ')}...") }
                            actionExecutor.execute(call)
                        }
                    )
                } else {
                    actionExecutor.handleDemoCommand(userMsg.text, hasImage = pendingImg != null)
                }
            }

            result.onSuccess { turn ->
                val assistantMsg = ChatMessage(
                    role = MessageRole.ASSISTANT,
                    text = turn.text,
                    actions = turn.actions
                )
                val finalSession = sessionWithUser.copy(
                    lastInteractionId = turn.interactionId ?: sessionWithUser.lastInteractionId,
                    messages = sessionWithUser.messages + assistantMsg,
                    updatedAt = System.currentTimeMillis()
                )
                val updatedList = upsertSession(_uiState.value.sessions, finalSession)
                _uiState.update {
                    it.copy(
                        sessions = updatedList,
                        activeSessionId = finalSession.id,
                        isSending = false,
                        statusText = null
                    )
                }
                localStore.saveSessions(updatedList)

                val shouldSpeak = autoSpeak ||
                    _uiState.value.showVoiceOverlay ||
                    _uiState.value.settings.voiceReplyEnabled
                if (shouldSpeak && !turn.text.isBlank()) {
                    voiceManager.speak(turn.text)
                }
            }.onFailure { err ->
                val errMsg = ChatMessage(
                    role = MessageRole.ASSISTANT,
                    text = err.message ?: "Kuch problem aa gayi. Internet aur API key check karke retry karein.",
                    isError = true
                )
                val failedSession = sessionWithUser.copy(
                    messages = sessionWithUser.messages + errMsg,
                    updatedAt = System.currentTimeMillis()
                )
                val updatedList = upsertSession(_uiState.value.sessions, failedSession)
                _uiState.update {
                    it.copy(
                        sessions = updatedList,
                        activeSessionId = failedSession.id,
                        isSending = false,
                        statusText = null
                    )
                }
                localStore.saveSessions(updatedList)
            }
        }
    }

    fun attachImageFromUri(uri: Uri) {
        viewModelScope.launch {
            val savedPath = localStore.persistResizedImage(uri)
            if (savedPath != null) {
                val old = _uiState.value.pendingImage?.localPath
                _uiState.update { it.copy(pendingImage = PendingImage(savedPath)) }
                if (old != null && old != savedPath) {
                    localStore.deleteImageFile(old)
                }
            } else {
                showToast("Photo load nahi ho payi. Dobara try karein.")
            }
        }
    }

    fun clearPendingImage() {
        val path = _uiState.value.pendingImage?.localPath
        _uiState.update { it.copy(pendingImage = null) }
        viewModelScope.launch { localStore.deleteImageFile(path) }
    }

    fun startNewChat() {
        val existingEmpty = _uiState.value.sessions.firstOrNull { it.messages.isEmpty() }
        if (existingEmpty != null) {
            _uiState.update {
                it.copy(
                    activeSessionId = existingEmpty.id,
                    showHistorySheet = false,
                    pendingImage = null
                )
            }
            return
        }
        val fresh = ChatSession(id = UUID.randomUUID().toString())
        val updated = listOf(fresh) + _uiState.value.sessions
        _uiState.update {
            it.copy(
                sessions = updated,
                activeSessionId = fresh.id,
                showHistorySheet = false,
                pendingImage = null
            )
        }
        viewModelScope.launch { localStore.saveSessions(updated) }
    }

    fun selectSession(sessionId: String) {
        voiceManager.stopSpeaking()
        _uiState.update {
            it.copy(
                activeSessionId = sessionId,
                showHistorySheet = false
            )
        }
    }

    fun deleteSession(sessionId: String) {
        val target = _uiState.value.sessions.firstOrNull { it.id == sessionId }
        val remaining = _uiState.value.sessions.filterNot { it.id == sessionId }
        val finalSessions = if (remaining.isEmpty()) listOf(ChatSession()) else remaining
        val nextActive = if (_uiState.value.activeSessionId == sessionId) {
            finalSessions.first().id
        } else {
            _uiState.value.activeSessionId
        }
        _uiState.update { it.copy(sessions = finalSessions, activeSessionId = nextActive) }
        viewModelScope.launch {
            target?.messages?.forEach { localStore.deleteImageFile(it.localImagePath) }
            localStore.saveSessions(finalSessions)
        }
    }

    fun clearAllHistory() {
        val fresh = listOf(ChatSession())
        _uiState.update {
            it.copy(
                sessions = fresh,
                activeSessionId = fresh.first().id,
                showHistorySheet = false
            )
        }
        viewModelScope.launch {
            localStore.clearAllImages()
            localStore.saveSessions(fresh)
            showToast("Saari chat history clear ho gayi.")
        }
    }

    // Reminders & Notes
    fun addReminder(title: String, timeLabel: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            addReminderInternal(clean, timeLabel.trim())
            showToast("Reminder added!")
        }
    }

    private suspend fun addReminderInternal(title: String, timeLabel: String) {
        val item = ReminderItem(title = title, timeLabel = timeLabel)
        val updated = (listOf(item) + _uiState.value.reminders)
            .sortedWith(compareBy<ReminderItem> { it.isDone }.thenByDescending { it.createdAt })
        _uiState.update { it.copy(reminders = updated) }
        localStore.saveReminders(updated)
    }

    fun toggleReminder(id: String) {
        val updated = _uiState.value.reminders
            .map { if (it.id == id) it.copy(isDone = !it.isDone) else it }
            .sortedWith(compareBy<ReminderItem> { it.isDone }.thenByDescending { it.createdAt })
        _uiState.update { it.copy(reminders = updated) }
        viewModelScope.launch { localStore.saveReminders(updated) }
    }

    fun deleteReminder(id: String) {
        val updated = _uiState.value.reminders.filterNot { it.id == id }
        _uiState.update { it.copy(reminders = updated) }
        viewModelScope.launch { localStore.saveReminders(updated) }
    }

    fun addNote(title: String, content: String) {
        val body = content.trim()
        if (body.isEmpty()) return
        viewModelScope.launch {
            addNoteInternal(title.trim().ifBlank { "Quick Note" }, body)
            showToast("Note saved!")
        }
    }

    private suspend fun addNoteInternal(title: String, content: String) {
        val item = NoteItem(title = title, content = content)
        val updated = listOf(item) + _uiState.value.notes
        _uiState.update { it.copy(notes = updated) }
        localStore.saveNotes(updated)
    }

    fun deleteNote(id: String) {
        val updated = _uiState.value.notes.filterNot { it.id == id }
        _uiState.update { it.copy(notes = updated) }
        viewModelScope.launch { localStore.saveNotes(updated) }
    }

    // Settings & API Key
    fun saveApiKey(rawKey: String) {
        keyStore.saveApiKey(rawKey)
        val has = keyStore.hasApiKey()
        _uiState.update {
            it.copy(
                hasApiKey = has,
                apiKeyMasked = keyStore.getMaskedKey(),
                keyTestResult = null
            )
        }
        showToast(if (has) "API key securely saved!" else "API key removed — Demo Mode active.")
    }

    fun clearApiKey() {
        keyStore.clearApiKey()
        _uiState.update {
            it.copy(
                hasApiKey = false,
                apiKeyMasked = "",
                keyTestResult = null
            )
        }
        showToast("API key removed.")
    }

    fun testApiKey(candidateKey: String?) {
        val key = candidateKey?.trim()?.takeIf { it.isNotBlank() } ?: keyStore.getApiKey()
        if (key.isNullOrBlank()) {
            _uiState.update { it.copy(keyTestResult = false to "Pehle Gemini API key enter karein.") }
            return
        }
        val model = _uiState.value.settings.modelId
        _uiState.update { it.copy(isTestingKey = true, keyTestResult = null) }
        viewModelScope.launch {
            val res = geminiClient.testConnection(key, model)
            res.onSuccess { reply ->
                _uiState.update {
                    it.copy(isTestingKey = false, keyTestResult = true to "Connected ($model): $reply")
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isTestingKey = false, keyTestResult = false to (err.message ?: "Connection failed"))
                }
            }
        }
    }

    fun updateModel(modelId: String) {
        updateSettings(_uiState.value.settings.copy(modelId = modelId))
    }

    fun updatePersonality(personality: PersonalityMode) {
        updateSettings(_uiState.value.settings.copy(personality = personality))
    }

    fun updateSpeechLanguage(language: SpeechLanguage) {
        voiceManager.setLanguage(language.code)
        updateSettings(_uiState.value.settings.copy(speechLanguage = language))
    }

    fun updateVoiceReplyEnabled(enabled: Boolean) {
        if (!enabled) voiceManager.stopSpeaking()
        updateSettings(_uiState.value.settings.copy(voiceReplyEnabled = enabled))
    }

    fun updateThemeMode(themeMode: ThemeMode) {
        updateSettings(_uiState.value.settings.copy(themeMode = themeMode))
    }

    private fun updateSettings(newSettings: AssistantSettings) {
        _uiState.update { it.copy(settings = newSettings) }
        viewModelScope.launch { localStore.saveSettings(newSettings) }
    }

    // Voice & Sheet toggles
    fun toggleVoiceOverlay(show: Boolean) {
        if (!show) {
            voiceManager.stopListening()
            voiceManager.stopSpeaking()
        }
        _uiState.update { it.copy(showVoiceOverlay = show) }
    }

    fun startListeningNow() {
        voiceManager.startListening(_uiState.value.settings.speechLanguage.code)
    }

    fun stopListeningNow() {
        voiceManager.stopListening()
    }

    fun speakMessage(text: String) {
        voiceManager.speak(text)
    }

    fun stopSpeaking() {
        voiceManager.stopSpeaking()
    }

    fun setShowHistorySheet(show: Boolean) {
        _uiState.update { it.copy(showHistorySheet = show) }
    }

    fun setShowHubSheet(show: Boolean) {
        _uiState.update { it.copy(showHubSheet = show) }
    }

    fun setShowSettingsSheet(show: Boolean) {
        _uiState.update { it.copy(showSettingsSheet = show, keyTestResult = null) }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun upsertSession(list: List<ChatSession>, target: ChatSession): List<ChatSession> {
        return (list.filterNot { it.id == target.id } + target)
            .sortedByDescending { it.updatedAt }
    }

    override fun onCleared() {
        voiceManager.release()
        super.onCleared()
    }
}
