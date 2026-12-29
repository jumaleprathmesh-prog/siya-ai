package com.siya.assistant.data.remote

import android.util.Base64
import com.siya.assistant.data.model.ActionInfo
import com.siya.assistant.data.model.PersonalityMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class FunctionCallItem(
    val id: String,
    val name: String,
    val arguments: Map<String, Any?>
)

data class ParsedInteraction(
    val id: String?,
    val status: String?,
    val outputText: String,
    val functionCalls: List<FunctionCallItem>
)

data class AssistantTurnResult(
    val text: String,
    val interactionId: String?,
    val actions: List<ActionInfo>
)

data class ToolExecutionOutcome(
    val actionInfo: ActionInfo,
    val payloadJson: String
)

class GeminiApiException(val code: Int, override val message: String) : IOException(message)

class GeminiInteractionsClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {

    suspend fun sendMessage(
        apiKey: String,
        modelId: String,
        personality: PersonalityMode,
        userText: String,
        localImagePath: String?,
        previousInteractionId: String?,
        executeTool: suspend (FunctionCallItem) -> ToolExecutionOutcome
    ): AssistantTurnResult = withContext(Dispatchers.IO) {
        val systemInstruction = buildSystemInstruction(personality)
        val tools = buildDeviceActionTools()

        val initialInput = JSONArray().apply {
            if (userText.isNotBlank()) {
                put(JSONObject().put("type", "text").put("text", userText))
            } else if (!localImagePath.isNullOrBlank()) {
                put(JSONObject().put("type", "text").put("text", "Is photo ko detail mein samjhao."))
            }
            if (!localImagePath.isNullOrBlank()) {
                val imgFile = File(localImagePath)
                if (imgFile.exists()) {
                    val b64 = Base64.encodeToString(imgFile.readBytes(), Base64.NO_WRAP)
                    put(
                        JSONObject()
                            .put("type", "image")
                            .put("mime_type", "image/jpeg")
                            .put("data", b64)
                    )
                }
            }
        }

        val collectedActions = mutableListOf<ActionInfo>()
        var currentPreviousId = previousInteractionId
        var currentInput: Any = initialInput
        var lastParsed: ParsedInteraction
        var retriedWithoutPrevId = false

        var round = 0
        while (true) {
            lastParsed = try {
                createInteraction(
                    apiKey = apiKey,
                    modelId = modelId,
                    input = currentInput,
                    systemInstruction = systemInstruction,
                    tools = tools,
                    previousInteractionId = currentPreviousId
                )
            } catch (e: GeminiApiException) {
                // Recover gracefully if server-side interaction state expired.
                if (!retriedWithoutPrevId && currentPreviousId != null && (e.code == 400 || e.code == 404) && round == 0) {
                    retriedWithoutPrevId = true
                    currentPreviousId = null
                    continue
                }
                throw e
            }

            if (lastParsed.functionCalls.isEmpty() || round >= MAX_TOOL_ROUNDS) {
                break
            }

            val toolResults = JSONArray()
            for (call in lastParsed.functionCalls) {
                val outcome = executeTool(call)
                collectedActions.add(outcome.actionInfo)
                toolResults.put(
                    JSONObject()
                        .put("type", "function_result")
                        .put("name", call.name)
                        .put("call_id", call.id)
                        .put(
                            "result",
                            JSONArray().put(
                                JSONObject()
                                    .put("type", "text")
                                    .put("text", outcome.payloadJson)
                            )
                        )
                )
            }

            currentInput = toolResults
            currentPreviousId = lastParsed.id
            round++
        }

        val finalReply = lastParsed.outputText.ifBlank {
            if (collectedActions.isNotEmpty()) {
                collectedActions.joinToString("\n") { "✓ ${it.title}: ${it.subtitle}" }
            } else {
                "Maaf kijiye, mujhe abhi sahi jawab nahi mila. Ek baar phir try karein!"
            }
        }

        AssistantTurnResult(
            text = finalReply,
            interactionId = lastParsed.id,
            actions = collectedActions
        )
    }

    suspend fun testConnection(apiKey: String, modelId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val parsed = createInteraction(
                apiKey = apiKey.trim(),
                modelId = modelId,
                input = "Say 'Siya ready!' in two words.",
                systemInstruction = "Respond in at most 5 words.",
                tools = null,
                previousInteractionId = null
            )
            parsed.outputText.ifBlank { "Connected to $modelId" }
        }
    }

    private fun createInteraction(
        apiKey: String,
        modelId: String,
        input: Any,
        systemInstruction: String,
        tools: JSONArray?,
        previousInteractionId: String?
    ): ParsedInteraction {
        val bodyJson = JSONObject()
            .put("model", modelId)
            .put("input", input)
            .put("system_instruction", systemInstruction)

        if (tools != null && tools.length() > 0) {
            bodyJson.put("tools", tools)
        }
        if (!previousInteractionId.isNullOrBlank()) {
            bodyJson.put("previous_interaction_id", previousInteractionId)
        }

        val request = Request.Builder()
            .url(INTERACTIONS_ENDPOINT)
            .addHeader("Content-Type", "application/json")
            .addHeader("x-goog-api-key", apiKey.trim())
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw GeminiApiException(response.code, friendlyHttpError(response.code, raw))
            }
            return parseInteractionResponse(raw)
        }
    }

    companion object {
        const val INTERACTIONS_ENDPOINT = "https://generativelanguage.googleapis.com/v1/interactions"
        private const val MAX_TOOL_ROUNDS = 3
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun buildSystemInstruction(personality: PersonalityMode): String {
            val tone = when (personality) {
                PersonalityMode.FRIENDLY ->
                    "You are Siya, a warm, smart, friendly female AI personal assistant on Android. " +
                        "Match the user's language seamlessly: reply in natural Hinglish when the user writes/speaks Hinglish, " +
                        "Hindi (Devanagari) when they use Hindi, and English when they use English. Keep replies concise, helpful, and pleasant for voice playback."
                PersonalityMode.PROFESSIONAL ->
                    "You are Siya, a crisp, reliable, executive AI assistant on Android. " +
                        "Respond concisely with structured clarity in the user's language (English, Hindi, or Hinglish)."
                PersonalityMode.CASUAL ->
                    "You are Siya, a cheerful, caring Hinglish dost and smart Android assistant. " +
                        "Talk casually and warmly like a helpful best friend, keeping replies short and natural."
            }
            return "$tone\n" +
                "You can execute real Android actions using your provided tools: set alarms, start timers, save reminders, save notes, " +
                "open apps/websites, search Google or YouTube, draft WhatsApp messages, and open the phone dialer. " +
                "Only call a tool when the user actually asks for that action. After a tool executes, confirm clearly in one or two friendly sentences. " +
                "For WhatsApp messages and phone calls, reassure the user that you prepared the draft/dialer so they can confirm before sending/calling."
        }

        fun buildDeviceActionTools(): JSONArray = JSONArray().apply {
            put(
                functionTool(
                    name = "set_alarm",
                    description = "Sets an alarm on the Android Clock app.",
                    properties = JSONObject()
                        .put("hour", JSONObject().put("type", "integer").put("description", "Hour in 24-hour format (0-23)."))
                        .put("minute", JSONObject().put("type", "integer").put("description", "Minute (0-59)."))
                        .put("message", JSONObject().put("type", "string").put("description", "Short label for the alarm.")),
                    required = listOf("hour", "minute")
                )
            )
            put(
                functionTool(
                    name = "set_timer",
                    description = "Starts a countdown timer on the Android Clock app.",
                    properties = JSONObject()
                        .put("seconds", JSONObject().put("type", "integer").put("description", "Timer duration in seconds."))
                        .put("message", JSONObject().put("type", "string").put("description", "Short label for the timer.")),
                    required = listOf("seconds")
                )
            )
            put(
                functionTool(
                    name = "create_reminder",
                    description = "Saves a reminder inside Siya AI's Reminders list.",
                    properties = JSONObject()
                        .put("title", JSONObject().put("type", "string").put("description", "What to remind the user about."))
                        .put("time_label", JSONObject().put("type", "string").put("description", "Optional human-readable time such as 'Today 6 PM' or 'Kal subah 8 baje'.")),
                    required = listOf("title")
                )
            )
            put(
                functionTool(
                    name = "save_note",
                    description = "Saves a quick note inside Siya AI's Notes list.",
                    properties = JSONObject()
                        .put("title", JSONObject().put("type", "string").put("description", "Short title for the note."))
                        .put("content", JSONObject().put("type", "string").put("description", "Body text of the note.")),
                    required = listOf("title", "content")
                )
            )
            put(
                functionTool(
                    name = "open_app_or_site",
                    description = "Opens a common Android app (youtube, maps, whatsapp, spotify, instagram, gmail, chrome, camera, settings, calculator) or an HTTPS website URL.",
                    properties = JSONObject()
                        .put("target", JSONObject().put("type", "string").put("description", "App name or https URL to open.")),
                    required = listOf("target")
                )
            )
            put(
                functionTool(
                    name = "search_web",
                    description = "Opens a Google search or YouTube search for the given query.",
                    properties = JSONObject()
                        .put("query", JSONObject().put("type", "string").put("description", "Search query."))
                        .put("platform", JSONObject().put("type", "string").put("enum", JSONArray().put("google").put("youtube")).put("description", "Search platform.")),
                    required = listOf("query")
                )
            )
            put(
                functionTool(
                    name = "prepare_whatsapp_message",
                    description = "Opens WhatsApp with a pre-filled draft message so the user can review and tap send.",
                    properties = JSONObject()
                        .put("message", JSONObject().put("type", "string").put("description", "Message text to pre-fill."))
                        .put("phone_number", JSONObject().put("type", "string").put("description", "Optional phone number with country code, digits only.")),
                    required = listOf("message")
                )
            )
            put(
                functionTool(
                    name = "dial_phone_call",
                    description = "Opens the Android phone dialer with a number ready so the user can confirm and call.",
                    properties = JSONObject()
                        .put("phone_number", JSONObject().put("type", "string").put("description", "Phone number to dial.")),
                    required = listOf("phone_number")
                )
            )
        }

        private fun functionTool(
            name: String,
            description: String,
            properties: JSONObject,
            required: List<String>
        ): JSONObject = JSONObject()
            .put("type", "function")
            .put("name", name)
            .put("description", description)
            .put(
                "parameters",
                JSONObject()
                    .put("type", "object")
                    .put("properties", properties)
                    .put("required", JSONArray().apply { required.forEach { put(it) } })
            )

        fun parseInteractionResponse(rawJson: String): ParsedInteraction {
            val root = JSONObject(rawJson)
            val id = root.optString("id").takeIf { it.isNotBlank() }
            val status = root.optString("status").takeIf { it.isNotBlank() }
            val steps = root.optJSONArray("steps") ?: JSONArray()

            val functionCalls = mutableListOf<FunctionCallItem>()
            val trailingTextParts = mutableListOf<String>()

            for (i in 0 until steps.length()) {
                val step = steps.optJSONObject(i) ?: continue
                when (step.optString("type")) {
                    "function_call" -> {
                        val callId = step.optString("id")
                        val name = step.optString("name")
                        val argsObj = step.optJSONObject("arguments") ?: JSONObject()
                        val argsMap = jsonObjectToMap(argsObj)
                        if (name.isNotBlank()) {
                            functionCalls.add(FunctionCallItem(callId, name, argsMap))
                        }
                    }

                    "model_output" -> {
                        val content = step.optJSONArray("content") ?: JSONArray()
                        val stepTexts = mutableListOf<String>()
                        for (j in 0 until content.length()) {
                            val item = content.optJSONObject(j) ?: continue
                            if (item.optString("type") == "text") {
                                val text = item.optString("text")
                                if (text.isNotEmpty()) stepTexts.add(text)
                            }
                        }
                        if (stepTexts.isNotEmpty()) {
                            trailingTextParts.clear()
                            trailingTextParts.addAll(stepTexts)
                        }
                    }
                }
            }

            return ParsedInteraction(
                id = id,
                status = status,
                outputText = trailingTextParts.joinToString("\n").trim(),
                functionCalls = functionCalls
            )
        }

        private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
            val map = linkedMapOf<String, Any?>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.opt(key)
                map[key] = when (value) {
                    JSONObject.NULL -> null
                    is JSONObject -> jsonObjectToMap(value)
                    is JSONArray -> buildList {
                        for (i in 0 until value.length()) add(value.opt(i))
                    }
                    else -> value
                }
            }
            return map
        }

        private fun friendlyHttpError(code: Int, rawBody: String): String {
            val serverMessage = runCatching {
                JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
            }.getOrDefault("")

            return when (code) {
                400 -> if (serverMessage.isNotBlank()) "Request error: $serverMessage" else "Invalid request (400)."
                401, 403 -> "API key invalid ya permission denied ($code). Settings mein apna Gemini API key check karein."
                404 -> if (serverMessage.isNotBlank()) "Model/resource not found: $serverMessage" else "Model ya endpoint nahi mila (404)."
                429 -> "Rate limit hit hua (429). Thodi der baad try karein ya quota check karein."
                in 500..599 -> "Gemini server busy hai ($code). Thoda wait karke retry karein."
                else -> if (serverMessage.isNotBlank()) serverMessage else "API error ($code)."
            }
        }
    }
}
