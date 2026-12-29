package com.siya.assistant.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.siya.assistant.data.model.ActionInfo
import com.siya.assistant.data.model.AssistantSettings
import com.siya.assistant.data.model.ChatMessage
import com.siya.assistant.data.model.ChatSession
import com.siya.assistant.data.model.GeminiModelOption
import com.siya.assistant.data.model.MessageRole
import com.siya.assistant.data.model.NoteItem
import com.siya.assistant.data.model.PersonalityMode
import com.siya.assistant.data.model.ReminderItem
import com.siya.assistant.data.model.SpeechLanguage
import com.siya.assistant.data.model.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

class LocalStore(private val context: Context) {

    private val mutex = Mutex()
    private val sessionsFile get() = File(context.filesDir, "sessions.json")
    private val remindersFile get() = File(context.filesDir, "reminders.json")
    private val notesFile get() = File(context.filesDir, "notes.json")
    private val settingsFile get() = File(context.filesDir, "settings.json")
    private val imagesDir get() = File(context.filesDir, "images").apply { mkdirs() }

    suspend fun loadSessions(): List<ChatSession> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readJsonArray(sessionsFile) { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val msgsArr = obj.optJSONArray("messages") ?: JSONArray()
                        val msgs = buildList {
                            for (j in 0 until msgsArr.length()) {
                                val m = msgsArr.optJSONObject(j) ?: continue
                                val actionsArr = m.optJSONArray("actions") ?: JSONArray()
                                val actions = buildList {
                                    for (k in 0 until actionsArr.length()) {
                                        val a = actionsArr.optJSONObject(k) ?: continue
                                        add(
                                            ActionInfo(
                                                type = a.optString("type"),
                                                title = a.optString("title"),
                                                subtitle = a.optString("subtitle"),
                                                success = a.optBoolean("success", true)
                                            )
                                        )
                                    }
                                }
                                add(
                                    ChatMessage(
                                        id = m.optString("id", UUID.randomUUID().toString()),
                                        role = runCatching {
                                            MessageRole.valueOf(m.optString("role", "ASSISTANT"))
                                        }.getOrDefault(MessageRole.ASSISTANT),
                                        text = m.optString("text"),
                                        timestamp = m.optLong("timestamp", System.currentTimeMillis()),
                                        localImagePath = m.optString("localImagePath").takeIf { it.isNotBlank() },
                                        actions = actions,
                                        isError = m.optBoolean("isError", false)
                                    )
                                )
                            }
                        }
                        add(
                            ChatSession(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                title = obj.optString("title", "New Chat"),
                                lastInteractionId = obj.optString("lastInteractionId").takeIf { it.isNotBlank() },
                                messages = msgs,
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                                updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                            )
                        )
                    }
                }.sortedByDescending { it.updatedAt }
            }
        }
    }

    suspend fun saveSessions(sessions: List<ChatSession>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val arr = JSONArray()
            sessions.forEach { s ->
                val msgsArr = JSONArray()
                s.messages.forEach { m ->
                    val actionsArr = JSONArray()
                    m.actions.forEach { a ->
                        actionsArr.put(
                            JSONObject()
                                .put("type", a.type)
                                .put("title", a.title)
                                .put("subtitle", a.subtitle)
                                .put("success", a.success)
                        )
                    }
                    msgsArr.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("role", m.role.name)
                            .put("text", m.text)
                            .put("timestamp", m.timestamp)
                            .put("localImagePath", m.localImagePath ?: "")
                            .put("actions", actionsArr)
                            .put("isError", m.isError)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("title", s.title)
                        .put("lastInteractionId", s.lastInteractionId ?: "")
                        .put("messages", msgsArr)
                        .put("createdAt", s.createdAt)
                        .put("updatedAt", s.updatedAt)
                )
            }
            writeAtomic(sessionsFile, arr.toString())
        }
    }

    suspend fun loadReminders(): List<ReminderItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readJsonArray(remindersFile) { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        add(
                            ReminderItem(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                title = obj.optString("title"),
                                timeLabel = obj.optString("timeLabel"),
                                isDone = obj.optBoolean("isDone", false),
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }.sortedWith(compareBy<ReminderItem> { it.isDone }.thenByDescending { it.createdAt })
            }
        }
    }

    suspend fun saveReminders(reminders: List<ReminderItem>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val arr = JSONArray()
            reminders.forEach { r ->
                arr.put(
                    JSONObject()
                        .put("id", r.id)
                        .put("title", r.title)
                        .put("timeLabel", r.timeLabel)
                        .put("isDone", r.isDone)
                        .put("createdAt", r.createdAt)
                )
            }
            writeAtomic(remindersFile, arr.toString())
        }
    }

    suspend fun loadNotes(): List<NoteItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readJsonArray(notesFile) { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        add(
                            NoteItem(
                                id = obj.optString("id", UUID.randomUUID().toString()),
                                title = obj.optString("title"),
                                content = obj.optString("content"),
                                updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                            )
                        )
                    }
                }.sortedByDescending { it.updatedAt }
            }
        }
    }

    suspend fun saveNotes(notes: List<NoteItem>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val arr = JSONArray()
            notes.forEach { n ->
                arr.put(
                    JSONObject()
                        .put("id", n.id)
                        .put("title", n.title)
                        .put("content", n.content)
                        .put("updatedAt", n.updatedAt)
                )
            }
            writeAtomic(notesFile, arr.toString())
        }
    }

    suspend fun loadSettings(): AssistantSettings = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!settingsFile.exists()) return@withLock AssistantSettings()
            runCatching {
                val obj = JSONObject(settingsFile.readText())
                AssistantSettings(
                    modelId = obj.optString("modelId", GeminiModelOption.HELIUM.id)
                        .ifBlank { GeminiModelOption.HELIUM.id },
                    personality = runCatching {
                        PersonalityMode.valueOf(obj.optString("personality", PersonalityMode.FRIENDLY.name))
                    }.getOrDefault(PersonalityMode.FRIENDLY),
                    speechLanguage = runCatching {
                        SpeechLanguage.valueOf(obj.optString("speechLanguage", SpeechLanguage.HINGLISH.name))
                    }.getOrDefault(SpeechLanguage.HINGLISH),
                    voiceReplyEnabled = obj.optBoolean("voiceReplyEnabled", true),
                    themeMode = runCatching {
                        ThemeMode.valueOf(obj.optString("themeMode", ThemeMode.DARK.name))
                    }.getOrDefault(ThemeMode.DARK)
                )
            }.getOrDefault(AssistantSettings())
        }
    }

    suspend fun saveSettings(settings: AssistantSettings) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val obj = JSONObject()
                .put("modelId", settings.modelId)
                .put("personality", settings.personality.name)
                .put("speechLanguage", settings.speechLanguage.name)
                .put("voiceReplyEnabled", settings.voiceReplyEnabled)
                .put("themeMode", settings.themeMode.name)
            writeAtomic(settingsFile, obj.toString())
        }
    }

    suspend fun persistResizedImage(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@runCatching null

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
            val maxDim = max(boundsOpts.outWidth, boundsOpts.outHeight)
            var sampleSize = 1
            while (maxDim / sampleSize > 1600) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            var bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return@runCatching null

            val rotation = readRotationDegrees(uri)
            if (rotation != 0f) {
                val matrix = Matrix().apply { postRotate(rotation) }
                val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (rotated != bitmap) bitmap.recycle()
                bitmap = rotated
            }

            val longest = max(bitmap.width, bitmap.height)
            if (longest > 1280) {
                val scale = 1280f / longest
                val scaled = Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled != bitmap) bitmap.recycle()
                bitmap = scaled
            }

            val outFile = File(imagesDir, "img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            bitmap.recycle()
            outFile.absolutePath
        }.getOrNull()
    }

    suspend fun deleteImageFile(path: String?) = withContext(Dispatchers.IO) {
        if (!path.isNullOrBlank()) {
            runCatching { File(path).delete() }
        }
    }

    suspend fun clearAllImages() = withContext(Dispatchers.IO) {
        runCatching { imagesDir.listFiles()?.forEach { it.delete() } }
    }

    private fun readRotationDegrees(uri: Uri): Float {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
    }

    private fun <T> readJsonArray(file: File, mapper: (JSONArray) -> T): T {
        if (!file.exists()) return mapper(JSONArray())
        return runCatching { mapper(JSONArray(file.readText())) }.getOrElse { mapper(JSONArray()) }
    }

    private fun writeAtomic(target: File, content: String) {
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(content)
        if (!temp.renameTo(target)) {
            target.writeText(content)
            temp.delete()
        }
    }
}
