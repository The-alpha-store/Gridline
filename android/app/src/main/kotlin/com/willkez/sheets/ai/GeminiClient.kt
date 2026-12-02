package com.willkez.sheets.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** One piece of a streamed answer. [finish] is set on the last piece, always as "STOP", "MAX_TOKENS" or "SAFETY". */
data class Chunk(val text: String, val finish: String? = null)

class AiException(val code: Int, message: String) : IOException(message)

/** Google Gemini (`streamGenerateContent`, key in the `x-goog-api-key` header). */
class GeminiClient(private val apiKey: String, private val model: String) : SseClient("Gemini") {
    override val url get() = "https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse"
    override fun headers() = mapOf("x-goog-api-key" to apiKey)

    override fun body(system: String, user: String, json: Boolean, maxOutputTokens: Int, temperature: Double): String = JSONObject().apply {
        put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
        put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
        put(
            "generationConfig",
            JSONObject().put("temperature", temperature).put("maxOutputTokens", maxOutputTokens).apply {
                if (json) put("responseMimeType", "application/json")
            },
        )
    }.toString()

    override fun parse(obj: JSONObject): Chunk? {
        obj.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotEmpty() }?.let {
            throw AiException(400, "The request was blocked ($it). Try rephrasing.")
        }
        val cand = obj.optJSONArray("candidates")?.optJSONObject(0) ?: return null
        val parts = cand.optJSONObject("content")?.optJSONArray("parts")
        val text = buildString {
            for (i in 0 until (parts?.length() ?: 0)) {
                val p = parts!!.getJSONObject(i)
                if (!p.optBoolean("thought", false)) append(p.optString("text"))
            }
        }
        return Chunk(text, normalise(cand.optString("finishReason")))
    }
}

