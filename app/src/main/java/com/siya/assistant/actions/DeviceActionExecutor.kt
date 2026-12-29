package com.siya.assistant.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.siya.assistant.data.model.ActionInfo
import com.siya.assistant.data.remote.AssistantTurnResult
import com.siya.assistant.data.remote.FunctionCallItem
import com.siya.assistant.data.remote.ToolExecutionOutcome
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

class DeviceActionExecutor(
    private val context: Context,
    private val onAddReminder: suspend (title: String, timeLabel: String) -> Unit,
    private val onAddNote: suspend (title: String, content: String) -> Unit
) {

    suspend fun execute(call: FunctionCallItem): ToolExecutionOutcome {
        val args = call.arguments
        return when (call.name) {
            "set_alarm" -> {
                val hour = (args["hour"] as? Number)?.toInt()?.coerceIn(0, 23) ?: 7
                val minute = (args["minute"] as? Number)?.toInt()?.coerceIn(0, 59) ?: 0
                val message = (args["message"] as? String).orEmpty().ifBlank { "Siya Alarm" }
                setAlarm(hour, minute, message)
            }

            "set_timer" -> {
                val seconds = (args["seconds"] as? Number)?.toInt()?.coerceAtLeast(1) ?: 60
                val message = (args["message"] as? String).orEmpty().ifBlank { "Siya Timer" }
                setTimer(seconds, message)
            }

            "create_reminder" -> {
                val title = (args["title"] as? String).orEmpty().trim()
                val timeLabel = (args["time_label"] as? String).orEmpty().trim()
                if (title.isBlank()) {
                    outcome(false, "reminder", "Reminder failed", "Title khaali tha")
                } else {
                    onAddReminder(title, timeLabel)
                    val subtitle = if (timeLabel.isNotBlank()) "$title • $timeLabel" else title
                    outcome(true, "reminder", "Reminder saved", subtitle)
                }
            }

            "save_note" -> {
                val title = (args["title"] as? String).orEmpty().ifBlank { "Quick Note" }
                val content = (args["content"] as? String).orEmpty().trim()
                if (content.isBlank()) {
                    outcome(false, "note", "Note failed", "Content khaali tha")
                } else {
                    onAddNote(title, content)
                    outcome(true, "note", "Note saved", title)
                }
            }

            "open_app_or_site" -> {
                val target = (args["target"] as? String).orEmpty().trim()
                openAppOrSite(target)
            }

            "search_web" -> {
                val query = (args["query"] as? String).orEmpty().trim()
                val platform = (args["platform"] as? String).orEmpty().lowercase(Locale.ROOT)
                searchWeb(query, platform)
            }

            "prepare_whatsapp_message" -> {
                val message = (args["message"] as? String).orEmpty().trim()
                val phone = (args["phone_number"] as? String).orEmpty()
                prepareWhatsApp(message, phone)
            }

            "dial_phone_call" -> {
                val phone = (args["phone_number"] as? String).orEmpty()
                openDialer(phone)
            }

            else -> outcome(false, call.name, "Unknown action", call.name)
        }
    }

    /**
     * Lightweight offline / demo-mode handler so users can try alarms, reminders, notes,
     * YouTube/Google search, and app launches before entering a Gemini API key.
     */
    suspend fun handleDemoCommand(userText: String, hasImage: Boolean): AssistantTurnResult {
        if (hasImage) {
            return com.siya.assistant.data.remote.AssistantTurnResult(
                text = "Photo mil gaya! Real photo analysis (Gemini Vision) ke liye Settings mein apna free **Gemini API Key** daalein (aistudio.google.com/apikey), phir main is image ko detail mein samjha sakungi.",
                interactionId = null,
                actions = emptyList()
            )
        }

        val lower = userText.lowercase(Locale.ROOT).trim()

        // 1. Alarm
        val alarmMatch = ALARM_REGEX.find(lower)
        if (alarmMatch != null && (lower.contains("alarm") || lower.contains("utha") || lower.contains("jago"))) {
            var hour = alarmMatch.groupValues[1].toIntOrNull() ?: 7
            val minute = alarmMatch.groupValues[2].toIntOrNull() ?: 0
            val amPm = alarmMatch.groupValues[3]
            if ((amPm.contains("pm") || lower.contains("shaam") || lower.contains("raat")) && hour in 1..11) {
                hour += 12
            } else if ((amPm.contains("am") || lower.contains("subah")) && hour == 12) {
                hour = 0
            }
            val res = setAlarm(hour, minute, "Siya Alarm")
            val formatted = String.format(Locale.US, "%02d:%02d", hour, minute)
            return com.siya.assistant.data.remote.AssistantTurnResult(
                text = "Done! Maine **$formatted** baje ka alarm Clock app mein set karne ke liye khol diya hai.",
                interactionId = null,
                actions = listOf(res.actionInfo)
            )
        }

        // 2. Reminder
        if (lower.startsWith("reminder") || lower.contains("remind me") || lower.contains("yaad dila")) {
            val cleanTitle = userText
                .replace(Regex("^(reminder|remind me to|remind me|yaad dilana|yaad dila dena)[:\\s-]*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*(ka reminder lagao|reminder save karo|reminder lagao)\\s*$", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { userText.trim() }
            onAddReminder(cleanTitle, "Demo mode")
            return com.siya.assistant.data.remote.AssistantTurnResult(
                text = "Reminder save kar diya: **$cleanTitle**. Top bar ke Notes & Reminders icon mein dekh sakte ho!",
                interactionId = null,
                actions = listOf(ActionInfo("reminder", "Reminder saved", cleanTitle, true))
            )
        }

        // 3. Note
        if (lower.startsWith("note") || lower.contains("note save") || lower.contains("likh lo")) {
            val cleanContent = userText
                .replace(Regex("^(note|note save karo|note likho|likh lo)[:\\s-]*", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { userText.trim() }
            onAddNote("Quick Note", cleanContent)
            return com.siya.assistant.data.remote.AssistantTurnResult(
                text = "Note save kar liya! **$cleanContent**",
                interactionId = null,
                actions = listOf(ActionInfo("note", "Note saved", "Quick Note", true))
            )
        }

        // 4. YouTube search / open
        if (lower.contains("youtube")) {
            val query = userText
                .replace(Regex("(open|kholo|search|par|pe|on|youtube|chalao|play)", RegexOption.IGNORE_CASE), "")
                .trim()
            val res = if (query.length >= 2) searchWeb(query, "youtube") else openAppOrSite("youtube")
            return com.siya.assistant.data.remote.AssistantTurnResult(
                text = if (query.length >= 2) "YouTube par **$query** search kar rahi hoon!" else "YouTube open kar rahi hoon!",
                interactionId = null,
                actions = listOf(res.actionInfo)
            )
        }

        // 5. WhatsApp draft
        if (lower.contains("whatsapp")) {
            val draft = userText
                .replace(Regex("^(whatsapp|send whatsapp|message on whatsapp)[:\\s-]*", RegexOption.IGNORE_CASE), "")
                .trim()
            val res = prepareWhatsApp(draft.ifBlank { "Hi!" }, "")
            return com.siya.assistant.data.remote.AssistantTurnResult(
                text = "WhatsApp draft ready kar diya hai — bas contact choose karke send dabana!",
                interactionId = null,
                actions = listOf(res.actionInfo)
            )
        }

        // 6. Common apps
        for (app in listOf("maps", "spotify", "instagram", "gmail", "camera", "settings", "chrome")) {
            if (lower.contains(app) && (lower.contains("open") || lower.contains("kholo") || lower == app)) {
                val res = openAppOrSite(app)
                return com.siya.assistant.data.remote.AssistantTurnResult(
                    text = "${app.replaceFirstChar { it.uppercase() }} open kar rahi hoon!",
                    interactionId = null,
                    actions = listOf(res.actionInfo)
                )
            }
        }

        // 7. Google search
        if (lower.startsWith("search ") || lower.startsWith("google ")) {
            val query = userText.substringAfter(" ").trim()
            val res = searchWeb(query, "google")
            return com.siya.assistant.data.remote.AssistantTurnResult(
                text = "Google par **$query** search kar rahi hoon!",
                interactionId = null,
                actions = listOf(res.actionInfo)
            )
        }

        return com.siya.assistant.data.remote.AssistantTurnResult(
            text = "Namaste! Main **Siya** hoon — abhi main **Demo Mode** mein chal rahi hoon.\n\n" +
                "Full smart AI chat aur photo analysis ke liye top-right **Settings (⚙)** mein apna **Gemini API Key** add karein.\n\n" +
                "Abhi bhi aap ye commands try kar sakte ho:\n" +
                "- `Alarm 7:00 am lagao`\n" +
                "- `Reminder paani peena hai`\n" +
                "- `Note kal gym jaana hai`\n" +
                "- `YouTube lofi music`\n" +
                "- `Open Maps` / `Open Settings`",
            interactionId = null,
            actions = emptyList()
        )
    }

    private fun setAlarm(hour: Int, minute: Int, message: String): ToolExecutionOutcome {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, message)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val formatted = String.format(Locale.US, "%02d:%02d", hour, minute)
        return launchIntent(intent, "alarm", "Alarm $formatted", message)
    }

    private fun setTimer(seconds: Int, message: String): ToolExecutionOutcome {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, message)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val label = if (seconds >= 60) "${seconds / 60}m ${seconds % 60}s" else "${seconds}s"
        return launchIntent(intent, "timer", "Timer $label", message)
    }

    private fun openAppOrSite(rawTarget: String): ToolExecutionOutcome {
        val key = rawTarget.lowercase(Locale.ROOT).trim()
        val intent = when {
            key == "camera" -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            key == "settings" -> Intent(Settings.ACTION_SETTINGS)
            key == "calculator" -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)
            key.startsWith("http://") || key.startsWith("https://") ->
                Intent(Intent.ACTION_VIEW, Uri.parse(rawTarget))
            APP_PACKAGES.containsKey(key) -> {
                val pkg = APP_PACKAGES.getValue(key)
                context.packageManager.getLaunchIntentForPackage(pkg)
                    ?: APP_FALLBACK_URLS[key]?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)) }
            }
            key.contains(".") && !key.contains(" ") ->
                Intent(Intent.ACTION_VIEW, Uri.parse("https://$rawTarget"))
            else -> null
        } ?: return outcome(false, "open_app", "App nahi mila", rawTarget)

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return launchIntent(intent, "open_app", "Opened $rawTarget", "Launched")
    }

    private fun searchWeb(query: String, platform: String): ToolExecutionOutcome {
        if (query.isBlank()) return outcome(false, "search", "Search failed", "Query khaali thi")
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = if (platform == "youtube") {
            "https://www.youtube.com/results?search_query=$encoded"
        } else {
            "https://www.google.com/search?q=$encoded"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val title = if (platform == "youtube") "YouTube Search" else "Google Search"
        return launchIntent(intent, "search", title, query)
    }

    private fun prepareWhatsApp(message: String, rawPhone: String): ToolExecutionOutcome {
        val digits = rawPhone.filter { it.isDigit() }
        val encoded = URLEncoder.encode(message, "UTF-8")
        val url = if (digits.isNotBlank()) {
            "https://wa.me/$digits?text=$encoded"
        } else {
            "https://api.whatsapp.com/send?text=$encoded"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val subtitle = message.take(50) + if (message.length > 50) "…" else ""
        return launchIntent(intent, "whatsapp", "WhatsApp draft ready", subtitle)
    }

    private fun openDialer(rawPhone: String): ToolExecutionOutcome {
        val cleaned = rawPhone.filter { it.isDigit() || it == '+' }
        if (cleaned.isBlank()) return outcome(false, "call", "Call failed", "Valid number nahi mila")
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchIntent(intent, "call", "Dialer opened", cleaned)
    }

    private fun launchIntent(
        intent: Intent,
        type: String,
        title: String,
        subtitle: String
    ): ToolExecutionOutcome {
        return try {
            context.startActivity(intent)
            outcome(true, type, title, subtitle)
        } catch (_: ActivityNotFoundException) {
            outcome(false, type, "$title failed", "Compatible app installed nahi hai")
        } catch (e: SecurityException) {
            outcome(false, type, "$title blocked", e.localizedMessage ?: "Permission required")
        }
    }

    private fun outcome(success: Boolean, type: String, title: String, subtitle: String): ToolExecutionOutcome {
        val payload = JSONObject()
            .put("status", if (success) "ok" else "error")
            .put("title", title)
            .put("message", subtitle)
            .toString()
        return ToolExecutionOutcome(
            actionInfo = ActionInfo(type = type, title = title, subtitle = subtitle, success = success),
            payloadJson = payload
        )
    }

    companion object {
        private val ALARM_REGEX = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?")

        private val APP_PACKAGES = mapOf(
            "youtube" to "com.google.android.youtube",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps",
            "whatsapp" to "com.whatsapp",
            "spotify" to "com.spotify.music",
            "instagram" to "com.instagram.android",
            "gmail" to "com.google.android.gm",
            "chrome" to "com.android.chrome"
        )

        private val APP_FALLBACK_URLS = mapOf(
            "youtube" to "https://www.youtube.com",
            "maps" to "https://maps.google.com",
            "google maps" to "https://maps.google.com",
            "instagram" to "https://www.instagram.com",
            "spotify" to "https://open.spotify.com",
            "gmail" to "https://mail.google.com"
        )
    }
}
