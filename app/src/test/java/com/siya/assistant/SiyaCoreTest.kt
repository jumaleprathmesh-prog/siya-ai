package com.siya.assistant

import com.siya.assistant.data.remote.GeminiInteractionsClient
import com.siya.assistant.voice.VoiceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SiyaCoreTest {

    @Test
    fun parseInteractionResponse_extractsTextFromModelOutputSteps() {
        val json = """
            {
              "id": "int_abc123",
              "status": "completed",
              "steps": [
                {
                  "type": "thought",
                  "signature": "sig_xyz",
                  "summary": [{"type": "text", "text": "Thinking..."}]
                },
                {
                  "type": "model_output",
                  "content": [
                    {"type": "text", "text": "Namaste! "},
                    {"type": "text", "text": "Main Siya hoon."}
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiInteractionsClient.parseInteractionResponse(json)
        assertEquals("int_abc123", parsed.id)
        assertEquals("completed", parsed.status)
        assertTrue(parsed.functionCalls.isEmpty())
        assertEquals("Namaste! \nMain Siya hoon.", parsed.outputText)
    }

    @Test
    fun parseInteractionResponse_extractsFunctionCallsWithArguments() {
        val json = """
            {
              "id": "int_fc_1",
              "status": "requires_action",
              "steps": [
                {
                  "type": "function_call",
                  "id": "call_99",
                  "name": "set_alarm",
                  "arguments": {"hour": 7, "minute": 30, "message": "Gym"}
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiInteractionsClient.parseInteractionResponse(json)
        assertEquals("int_fc_1", parsed.id)
        assertEquals("requires_action", parsed.status)
        assertEquals(1, parsed.functionCalls.size)
        val call = parsed.functionCalls.first()
        assertEquals("call_99", call.id)
        assertEquals("set_alarm", call.name)
        assertEquals(7, call.arguments["hour"])
        assertEquals(30, call.arguments["minute"])
        assertEquals("Gym", call.arguments["message"])
    }

    @Test
    fun stripMarkdownForSpeech_cleansMarkdownAndCodeBlocks() {
        val input = """
            ## Hello
            **Siya** ready hai! Ye `command` dekho:
            ```kotlin
            println("hi")
            ```
            - Item one
        """.trimIndent()

        val cleaned = VoiceManager.stripMarkdownForSpeech(input)
        assertTrue(cleaned.contains("Hello"))
        assertTrue(cleaned.contains("Siya ready hai!"))
        assertTrue(cleaned.contains("Code block screen par hai."))
        assertTrue(!cleaned.contains("**"))
        assertTrue(!cleaned.contains("```"))
        assertTrue(!cleaned.contains("`"))
    }
}
