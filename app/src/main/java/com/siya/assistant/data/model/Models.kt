package com.siya.assistant.data.model

import java.util.UUID

enum class MessageRole {
    USER,
    ASSISTANT
}

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System")
}

enum class PersonalityMode(val label: String, val subtitle: String) {
    FRIENDLY("Friendly Hinglish", "Warm, helpful Hindi + English + Hinglish"),
    PROFESSIONAL("Professional", "Crisp, focused, executive tone"),
    CASUAL("Casual Dost", "Fun, relaxed Hinglish companion")
}

enum class SpeechLanguage(val code: String, val shortLabel: String, val displayLabel: String) {
    HINGLISH("en-IN", "EN-IN", "Hinglish / Indian English"),
    HINDI("hi-IN", "HI-IN", "Hindi (Devanagari)"),
    ENGLISH_US("en-US", "EN-US", "English (US)")
}

enum class GeminiModelOption(val id: String, val label: String, val description: String) {
    HELIUM("gemini-helium", "Gemini Helium", "Fast everyday default (recommended)"),
    NEON("gemini-4-neon", "Gemini 4 Neon", "Stronger reasoning & complex tasks"),
    FLASH_LITE("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Ultra-fast & lightweight")
}

data class ActionInfo(
    val type: String,
    val title: String,
    val subtitle: String,
    val success: Boolean = true
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val localImagePath: String? = null,
    val actions: List<ActionInfo> = emptyList(),
    val isError: Boolean = false
)

data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Chat",
    val lastInteractionId: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class ReminderItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val timeLabel: String = "",
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class NoteItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class AssistantSettings(
    val modelId: String = GeminiModelOption.HELIUM.id,
    val personality: PersonalityMode = PersonalityMode.FRIENDLY,
    val speechLanguage: SpeechLanguage = SpeechLanguage.HINGLISH,
    val voiceReplyEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DARK
)

data class PendingImage(
    val localPath: String,
    val mimeType: String = "image/jpeg"
)

data class SiyaUiState(
    val sessions: List<ChatSession> = emptyList(),
    val activeSessionId: String? = null,
    val reminders: List<ReminderItem> = emptyList(),
    val notes: List<NoteItem> = emptyList(),
    val settings: AssistantSettings = AssistantSettings(),
    val hasApiKey: Boolean = false,
    val apiKeyMasked: String = "",
    val isSending: Boolean = false,
    val statusText: String? = null,
    val pendingImage: PendingImage? = null,
    val showVoiceOverlay: Boolean = false,
    val showHistorySheet: Boolean = false,
    val showHubSheet: Boolean = false,
    val showSettingsSheet: Boolean = false,
    val isTestingKey: Boolean = false,
    val keyTestResult: Pair<Boolean, String>? = null,
    val toastMessage: String? = null
) {
    val activeSession: ChatSession?
        get() = sessions.firstOrNull { it.id == activeSessionId } ?: sessions.firstOrNull()
}
