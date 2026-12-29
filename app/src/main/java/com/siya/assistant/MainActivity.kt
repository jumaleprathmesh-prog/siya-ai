package com.siya.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.siya.assistant.data.model.MessageRole
import com.siya.assistant.ui.SiyaViewModel
import com.siya.assistant.ui.screens.ChatScreen
import com.siya.assistant.ui.screens.HistorySheet
import com.siya.assistant.ui.screens.HubSheet
import com.siya.assistant.ui.screens.SettingsSheet
import com.siya.assistant.ui.screens.VoiceOverlayScreen
import com.siya.assistant.ui.theme.SiyaTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: SiyaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val context = LocalContext.current
            val state by viewModel.uiState.collectAsState()
            val isListening by viewModel.isListening.collectAsState()
            val isSpeaking by viewModel.isSpeaking.collectAsState()
            val partialTranscript by viewModel.partialTranscript.collectAsState()
            val rmsLevel by viewModel.rmsLevel.collectAsState()

            var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
            var startVoiceAfterPermission by remember { mutableStateOf(false) }

            val audioPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    if (startVoiceAfterPermission) {
                        viewModel.toggleVoiceOverlay(true)
                    }
                    viewModel.startListeningNow()
                } else {
                    viewModel.showToast("Voice mode ke liye microphone permission allow karein.")
                }
                startVoiceAfterPermission = false
            }

            val cameraLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.TakePicture()
            ) { saved ->
                if (saved) {
                    pendingCameraUri?.let { viewModel.attachImageFromUri(it) }
                }
            }

            val cameraPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    val uri = createCaptureUri(context)
                    pendingCameraUri = uri
                    cameraLauncher.launch(uri)
                } else {
                    viewModel.showToast("Photo lene ke liye camera permission allow karein.")
                }
            }

            val galleryLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.PickVisualMedia()
            ) { uri ->
                if (uri != null) {
                    viewModel.attachImageFromUri(uri)
                }
            }

            fun requestMicAndListen(openOverlay: Boolean) {
                val hasPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPermission) {
                    if (openOverlay) viewModel.toggleVoiceOverlay(true)
                    viewModel.startListeningNow()
                } else {
                    startVoiceAfterPermission = openOverlay
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }

            LaunchedEffect(state.toastMessage) {
                state.toastMessage?.let { msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    viewModel.clearToast()
                }
            }

            SiyaTheme(themeMode = state.settings.themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ChatScreen(
                        state = state,
                        isListening = isListening,
                        isSpeaking = isSpeaking,
                        onSendMessage = { viewModel.sendMessage(it) },
                        onPickImage = {
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onCaptureCamera = {
                            val hasCam = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasCam) {
                                val uri = createCaptureUri(context)
                                pendingCameraUri = uri
                                cameraLauncher.launch(uri)
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        onClearPendingImage = { viewModel.clearPendingImage() },
                        onOpenVoiceOverlay = { requestMicAndListen(openOverlay = true) },
                        onQuickMicToggle = {
                            if (isListening) viewModel.stopListeningNow()
                            else requestMicAndListen(openOverlay = false)
                        },
                        onSpeakMessage = { viewModel.speakMessage(it) },
                        onStopSpeaking = { viewModel.stopSpeaking() },
                        onOpenHistory = { viewModel.setShowHistorySheet(true) },
                        onOpenHub = { viewModel.setShowHubSheet(true) },
                        onNewChat = { viewModel.startNewChat() },
                        onOpenSettings = { viewModel.setShowSettingsSheet(true) },
                        onCopiedToast = { viewModel.showToast("Copied!") }
                    )

                    AnimatedVisibility(
                        visible = state.showVoiceOverlay,
                        enter = fadeIn() + slideInVertically { it / 4 },
                        exit = fadeOut() + slideOutVertically { it / 4 }
                    ) {
                        val lastReply = state.activeSession?.messages
                            ?.lastOrNull { it.role == MessageRole.ASSISTANT }
                            ?.text
                            .orEmpty()
                        VoiceOverlayScreen(
                            isListening = isListening,
                            isThinking = state.isSending,
                            isSpeaking = isSpeaking,
                            rmsLevel = rmsLevel,
                            partialTranscript = partialTranscript,
                            lastAssistantReply = lastReply,
                            selectedLanguage = state.settings.speechLanguage,
                            onLanguageChange = { viewModel.updateSpeechLanguage(it) },
                            onToggleMic = {
                                if (isListening) viewModel.stopListeningNow()
                                else requestMicAndListen(openOverlay = true)
                            },
                            onStopSpeaking = { viewModel.stopSpeaking() },
                            onClose = { viewModel.toggleVoiceOverlay(false) }
                        )
                    }

                    if (state.showHistorySheet) {
                        HistorySheet(
                            sessions = state.sessions,
                            activeSessionId = state.activeSessionId,
                            onSelectSession = { viewModel.selectSession(it) },
                            onDeleteSession = { viewModel.deleteSession(it) },
                            onNewChat = { viewModel.startNewChat() },
                            onDismiss = { viewModel.setShowHistorySheet(false) }
                        )
                    }

                    if (state.showHubSheet) {
                        HubSheet(
                            reminders = state.reminders,
                            notes = state.notes,
                            onAddReminder = { title, time -> viewModel.addReminder(title, time) },
                            onToggleReminder = { viewModel.toggleReminder(it) },
                            onDeleteReminder = { viewModel.deleteReminder(it) },
                            onAddNote = { title, content -> viewModel.addNote(title, content) },
                            onDeleteNote = { viewModel.deleteNote(it) },
                            onDismiss = { viewModel.setShowHubSheet(false) }
                        )
                    }

                    if (state.showSettingsSheet) {
                        SettingsSheet(
                            settings = state.settings,
                            hasApiKey = state.hasApiKey,
                            apiKeyMasked = state.apiKeyMasked,
                            isTestingKey = state.isTestingKey,
                            keyTestResult = state.keyTestResult,
                            onSaveApiKey = { viewModel.saveApiKey(it) },
                            onClearApiKey = { viewModel.clearApiKey() },
                            onTestApiKey = { viewModel.testApiKey(it) },
                            onSelectModel = { viewModel.updateModel(it) },
                            onSelectPersonality = { viewModel.updatePersonality(it) },
                            onSelectLanguage = { viewModel.updateSpeechLanguage(it) },
                            onToggleVoiceReply = { viewModel.updateVoiceReplyEnabled(it) },
                            onSelectTheme = { viewModel.updateThemeMode(it) },
                            onClearAllHistory = { viewModel.clearAllHistory() },
                            onDismiss = { viewModel.setShowSettingsSheet(false) }
                        )
                    }
                }
            }
        }
    }

    private fun createCaptureUri(context: android.content.Context): Uri {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}
