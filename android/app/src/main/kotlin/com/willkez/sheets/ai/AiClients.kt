package com.willkez.sheets.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Anything that can stream an answer. Every provider below looks like this to the assistant. */
interface AiClient {
    fun stream(system: String, user: String, json: Boolean, maxOutputTokens: Int = 8192, temperature: Double = 0.4): Flow<Chunk>
}

/** The three wire formats in use. Most providers speak the OpenAI one. */
enum class Api { Gemini, OpenAi, Anthropic }

/** A company the assistant can talk to. Model names are suggestions only: any name the provider accepts can be typed. */
data class Provider(
    val id: String,
    val label: String,
    val api: Api,
    val baseUrl: String,
    val models: List<String>,
    val keyUrl: String,
    /** The user supplies the address (a self-hosted or other OpenAI-compatible server). */
    val custom: Boolean = false,
    /** Whether the server understands `response_format: json_object`. */
    val jsonMode: Boolean = true,
    /** Some models (OpenAI's newer ones) only accept the default temperature. */
    val sendTemperature: Boolean = true,
    /** OpenAI's newer models want `max_completion_tokens`; most others still use `max_tokens`. */
    val tokenField: String = "max_tokens",
)

object Providers {
    val all = listOf(
        Provider(
            "gemini", "Google Gemini", Api.Gemini, "https://generativelanguage.googleapis.com/v1beta",
            listOf("gemini-3.8-flash", "gemini-4-hydrogen", "gemini-3.6-flash", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite"),
            "https://aistudio.google.com/apikey",
        ),
        Provider(
            "openai", "ChatGPT (OpenAI)", Api.OpenAi, "https://api.openai.com/v1",
            listOf("gpt-4.1-mini", "gpt-4.1", "gpt-4o-mini", "gpt-4o"),
            "https://platform.openai.com/api-keys", sendTemperature = false, tokenField = "max_completion_tokens",
        ),
        Provider(
            "anthropic", "Claude (Anthropic)", Api.Anthropic, "https://api.anthropic.com/v1",
            listOf("claude-sonnet-5-5", "claude-haiku-5-5", "claude-opus-5-5"),
            "https://console.anthropic.com/settings/keys", jsonMode = false,
        ),
        Provider(
            "deepseek", "DeepSeek", Api.OpenAi, "https://api.deepseek.com",
            listOf("deepseek-chat", "deepseek-reasoner"),
            "https://platform.deepseek.com/api_keys",
        ),
        Provider(
            "groq", "Groq", Api.OpenAi, "https://api.groq.com/openai/v1",
            listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant"),
            "https://console.groq.com/keys",
        ),
        Provider(
            "mistral", "Mistral", Api.OpenAi, "https://api.mistral.ai/v1",
            listOf("mistral-large-latest", "mistral-small-latest"),
            "https://console.mistral.ai/api-keys",
        ),
        Provider(
            "openrouter", "OpenRouter (many models)", Api.OpenAi, "https://openrouter.ai/api/v1",
            listOf("openai/gpt-4o-mini", "deepseek/deepseek-chat", "google/gemini-2.5-flash", "meta-llama/llama-3.3-70b-instruct"),
            "https://openrouter.ai/keys",
        ),
        Provider(
            "custom", "Other (OpenAI-compatible)", Api.OpenAi, "",
            emptyList(), "", custom = true, jsonMode = false,
        ),
    )

    fun byId(id: String): Provider = all.firstOrNull { it.id == id } ?: all.first()
}

/** The provider, key, model and (for "Other") address in use. */
data class AiConfig(val provider: Provider, val key: String, val model: String, val baseUrl: String) {
    /** Ready to send: a key (the "Other" kind may run without one) and, for "Other", an address. */
    val ready: Boolean
        get() = if (provider.custom) baseUrl.isNotBlank() && model.isNotBlank() else key.isNotBlank()

    /** An obvious mistake in the settings, spotted before any request is sent. Null when nothing looks wrong. */
    fun problem(): String? {
        if (provider.custom) {
            if (!baseUrl.startsWith("https://", true)) return "The address must start with https:// (plain http is blocked on Android)."
            if (model.isBlank()) return "Add the model name."
            return if (key.any { it.isWhitespace() }) "The key contains a space or line break. Paste it again." else null
        }
        if (key.isBlank()) return "Paste your ${provider.label} API key."
        if (key.any { it.isWhitespace() }) return "The key contains a space or line break. Paste it again."
        if (model.isBlank()) return "Choose or type a model."
        val prefix = when (provider.id) { "gemini" -> "AIza"; "anthropic" -> "sk-ant-"; "openai" -> "sk-"; else -> "" }
        if (prefix.isNotEmpty() && !key.startsWith(prefix)) return "That does not look like a ${provider.label.substringBefore(" (")} key (they start with $prefix). Copy it again from ${provider.keyUrl.removePrefix("https://")}."
        return null
    }

    fun client(): AiClient = when (provider.api) {
        Api.Gemini -> GeminiClient(key, model)
        Api.OpenAi -> OpenAiClient(provider, key, model, if (provider.custom) baseUrl else provider.baseUrl)
        Api.Anthropic -> AnthropicClient(key, model, provider.baseUrl)
    }
}

/**
 * The shared transport: one POST, a stream of server-sent `data:` lines, and the rules that every provider needs.
 *
 * Cancelling the collecting coroutine closes the connection at once, which is how Stop ends a generation. A rate limit
 * (429) or a server hiccup (5xx) before the first token is retried with growing delays; once text has arrived a failure
 * is reported instead, so the caller can keep what was written and offer "Continue".
 */
abstract class SseClient(private val name: String) : AiClient {

    protected abstract val url: String
    protected abstract fun headers(): Map<String, String>
    protected abstract fun body(system: String, user: String, json: Boolean, maxOutputTokens: Int, temperature: Double): String

    /** One decoded `data:` object: the text it carries and, on the last one, why the model stopped. Null skips it. */
    protected abstract fun parse(obj: JSONObject): Chunk?

    override fun stream(system: String, user: String, json: Boolean, maxOutputTokens: Int, temperature: Double): Flow<Chunk> = flow {
        var attempt = 0
        var delivered = false
        while (true) {
            try {
                request(body(system, user, json, maxOutputTokens, temperature)) { chunk -> delivered = true; emit(chunk) }
                return@flow
            } catch (e: AiException) {
                val retryable = (e.code == 429 || e.code in 500..599) && !delivered
                if (!retryable || attempt >= MAX_RETRIES) throw e
            } catch (e: IOException) {
                if (delivered || attempt >= MAX_RETRIES) throw e
            }
            delay(BASE_DELAY_MS shl attempt)
            attempt++
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun request(body: String, emit: suspend (Chunk) -> Unit) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            headers().forEach { (k, v) -> setRequestProperty(k, v) }
        }
        // A blocked read cannot be interrupted, so closing the socket is how a cancelled collector stops waiting.
        coroutineScope {
            val watcher = launch { try { awaitCancellation() } finally { runCatching { conn.disconnect() } } }
            try {
                conn.outputStream.use { it.write(body.toByteArray()) }
                val code = conn.responseCode
                if (code != 200) {
                    val err = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty()
                    throw AiException(code, friendly(code, err))
                }
                var finished = false
                conn.inputStream.bufferedReader().use { r ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = r.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload.isEmpty()) continue
                        if (payload == "[DONE]") { finished = true; continue }
                        val obj = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                        val chunk = parse(obj) ?: continue
                        if (chunk.finish != null) finished = true
                        if (chunk.text.isNotEmpty() || chunk.finish != null) emit(chunk)
                    }
                }
                if (!finished) throw IOException("The connection closed before the answer finished.")
            } finally {
                watcher.cancel()
                runCatching { conn.disconnect() }
            }
        }
    }

    /** A plain message for an HTTP error. Providers wrap their message differently, so a few shapes are tried. */
    protected open fun friendly(code: Int, body: String): String {
        val msg = runCatching {
            val o = JSONObject(body)
            o.optJSONObject("error")?.optString("message").orEmpty().ifEmpty { o.optString("message") }
        }.getOrDefault("")
        return when (code) {
            400 -> if (msg.contains("API key", true)) "$name did not accept the API key. Check it in AI settings." else msg.ifEmpty { "$name rejected the request." }
            401 -> "$name did not accept the API key. Check it in AI settings."
            403 -> "$name refused the request: the key may lack access to this model, or the region is not supported."
            413 -> "The document is too long for this model. Select a smaller part."
            402 -> "This account has no credit left."
            404 -> "$name does not know that model name. Change it in AI settings."
            429 -> "Rate limit reached. Wait a moment and try again."
            in 500..599 -> "$name is busy right now. Try again shortly."
            else -> msg.ifEmpty { "Request failed ($code)." }
        }
    }

    protected fun normalise(reason: String?): String? = when (reason?.lowercase()) {
        null, "", "null" -> null
        "stop", "end_turn", "stop_sequence", "finish_reason_unspecified" -> "STOP"
        "length", "max_tokens", "max_output_tokens" -> "MAX_TOKENS"
        "content_filter", "safety", "recitation", "refusal", "blocklist", "prohibited_content" -> "SAFETY"
        else -> reason?.uppercase()
    }

    private companion object {
        const val MAX_RETRIES = 3
        const val BASE_DELAY_MS = 1000L
    }
}

/** ChatGPT and every provider that copies its `chat/completions` format (DeepSeek, Groq, Mistral, OpenRouter, self-hosted). */
class OpenAiClient(private val provider: Provider, private val apiKey: String, private val model: String, base: String) : SseClient(provider.label) {
    override val url = base.trim().trimEnd('/') + "/chat/completions"
    override fun headers() = if (apiKey.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $apiKey")

    override fun body(system: String, user: String, json: Boolean, maxOutputTokens: Int, temperature: Double): String = JSONObject().apply {
        put("model", model)
        put("stream", true)
        put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
        put(provider.tokenField, maxOutputTokens)
        if (provider.sendTemperature) put("temperature", temperature)
        if (json && provider.jsonMode) put("response_format", JSONObject().put("type", "json_object"))
    }.toString()

    override fun parse(obj: JSONObject): Chunk? {
        obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotEmpty() }?.let { throw AiException(400, it) }
        val choice = obj.optJSONArray("choices")?.optJSONObject(0) ?: return null
        // Reasoning models also stream `reasoning_content`; only the answer itself goes on the page.
        val text = choice.optJSONObject("delta")?.optString("content").orEmpty().let { if (it == "null") "" else it }
        return Chunk(text, normalise(choice.optString("finish_reason")))
    }
}

/** Claude (`messages`, key in the `x-api-key` header). */
class AnthropicClient(private val apiKey: String, private val model: String, base: String) : SseClient("Claude") {
    override val url = base.trim().trimEnd('/') + "/messages"
    override fun headers() = mapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01")

    override fun body(system: String, user: String, json: Boolean, maxOutputTokens: Int, temperature: Double): String = JSONObject().apply {
        put("model", model)
        put("stream", true)
        put("max_tokens", maxOutputTokens)
        put("temperature", temperature)
        // Claude has no JSON switch: the system prompt already asks for JSON only, and the reader tolerates a fence.
        put("system", system)
        put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
    }.toString()

    override fun parse(obj: JSONObject): Chunk? = when (obj.optString("type")) {
        "content_block_delta" -> Chunk(obj.optJSONObject("delta")?.optString("text").orEmpty())
        "message_delta" -> normalise(obj.optJSONObject("delta")?.optString("stop_reason"))?.let { Chunk("", it) }
        "error" -> throw AiException(400, obj.optJSONObject("error")?.optString("message").orEmpty().ifEmpty { "Claude reported an error." })
        else -> null
    }
}
