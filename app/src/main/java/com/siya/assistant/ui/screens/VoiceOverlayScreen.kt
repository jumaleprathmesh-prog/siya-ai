package com.siya.assistant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.siya.assistant.data.model.MessageRole
import com.siya.assistant.data.model.SpeechLanguage
import com.siya.assistant.ui.components.OrbState
import com.siya.assistant.ui.components.SiyaOrb
import com.siya.assistant.ui.theme.SiyaCyan
import com.siya.assistant.ui.theme.SiyaPink
import com.siya.assistant.ui.theme.SiyaViolet

@Composable
fun VoiceOverlayScreen(
    isListening: Boolean,
    isThinking: Boolean,
    isSpeaking: Boolean,
    rmsLevel: Float,
    partialTranscript: String,
    lastAssistantReply: String,
    selectedLanguage: SpeechLanguage,
    onLanguageChange: (SpeechLanguage) -> Unit,
    onToggleMic: () -> Unit,
    onStopSpeaking: () -> Unit,
    onClose: () -> Unit
) {
    val orbState = when {
        isListening -> OrbState.LISTENING
        isThinking -> OrbState.THINKING
        isSpeaking -> OrbState.SPEAKING
        else -> OrbState.IDLE
    }

    val stateLabel = when (orbState) {
        OrbState.LISTENING -> "Sun rahi hoon..."
        OrbState.THINKING -> "Soch rahi hoon..."
        OrbState.SPEAKING -> "Siya bol rahi hai..."
        OrbState.IDLE -> "Mic dabao aur bolo"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A0D18), Color(0xFF14102A), Color(0xFF090C14))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Siya Voice",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close voice mode",
                    tint = Color.White
                )
            }
        }

        // Center Orb & Transcript
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            SiyaOrb(
                size = 240.dp,
                orbState = orbState,
                rmsLevel = rmsLevel,
                modifier = Modifier.clickable {
                    if (isSpeaking) onStopSpeaking() else onToggleMic()
                }
            )
            Spacer(Modifier.height(24.dp))
            Text(
                text = stateLabel,
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White
            )
            Spacer(Modifier.height(14.dp))

            val caption = when {
                isListening && partialTranscript.isNotBlank() -> partialTranscript
                isThinking && partialTranscript.isNotBlank() -> "“$partialTranscript”"
                lastAssistantReply.isNotBlank() -> lastAssistantReply
                else -> "Hinglish, Hindi ya English — apni language mein freely baat karo."
            }

            Text(
                text = caption,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isListening) SiyaCyan else Color(0xFFCBD5E1),
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(92.dp)
            )
        }

        // Bottom Language Switcher & Mic Controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 28.dp, start = 20.dp, end = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SpeechLanguage.entries.forEach { lang ->
                    val selected = lang == selectedLanguage
                    Surface(
                        onClick = { onLanguageChange(lang) },
                        shape = RoundedCornerShape(18.dp),
                        color = if (selected) SiyaViolet.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (selected) SiyaViolet else Color.White.copy(alpha = 0.14f)
                        )
                    ) {
                        Text(
                            text = lang.shortLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) Color.White else Color(0xFF94A3B8),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Big Mic / Stop Orb Button
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                if (isListening) listOf(SiyaPink, Color(0xFFE11D48))
                                else if (isSpeaking) listOf(Color(0xFF334155), Color(0xFF475569))
                                else listOf(SiyaViolet, SiyaCyan)
                            )
                        )
                        .clickable {
                            if (isSpeaking) onStopSpeaking() else onToggleMic()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isListening || isSpeaking) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isListening) "Stop listening" else "Start listening",
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }
    }
}
