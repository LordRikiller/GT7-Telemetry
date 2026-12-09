package com.gt7telemetry.engineer

import com.gt7telemetry.settings.EngineerProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * The built-in race engineer's API client. Deliberately minimal to make
 * runaway cost impossible:
 *
 *  - exactly ONE request per button press — no agentic loop, no retries,
 *    no follow-up calls;
 *  - the response is hard-capped at [MAX_OUTPUT_TOKENS];
 *  - the briefing itself is bounded by Briefing's trace cap.
 *
 * Both requests ask for JSON matching a schema (Anthropic structured
 * outputs / Gemini responseSchema), so the app gets data it can render and
 * check, never free-form markdown. The key is the user's own, entered in
 * Settings and stored only on-device.
 */
object EngineerClient {

    // Thinking + visible output share max_tokens; a full telemetry briefing
    // has been seen to think past 4k, so leave real headroom. Worst case one
    // analysis is ~US$0.20 on Sonnet; typical runs stay well under.
    private const val MAX_OUTPUT_TOKENS = 16_000
    private const val TIMEOUT_MS = 180_000

    /** Models that accept Anthropic's server-side refusal fallback. */
    private val FALLBACK_MODELS = setOf(
        "claude-sonnet-5-5", "claude-opus-5-5", "claude-opus-5", "claude-fable-5-1", "claude-fable-5-2",
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** A JPEG to send for reading. */
    class Image(val jpeg: ByteArray)

    /**
     * One structured request. Blocking — call from Dispatchers.IO. Returns the
     * model's JSON text (validated against nothing yet — parse it) or a failure.
     */
    fun ask(
        provider: EngineerProvider,
        apiKey: String,
        model: String,
        system: String,
        user: String,
        schema: (strict: Boolean) -> JsonObject,
        images: List<Image> = emptyList(),
    ): Result<String> {
        val useModel = model.ifBlank { provider.defaultModel }
        return runCatching {
            when (provider) {
                EngineerProvider.ANTHROPIC -> askAnthropic(apiKey, useModel, system, user, schema(true), images)
                EngineerProvider.GEMINI -> askGemini(apiKey, useModel, system, user, toGeminiSchema(schema(false)), images)
            }
        }
    }

    private fun askAnthropic(
        apiKey: String, model: String, system: String, user: String, schema: JsonObject, images: List<Image>,
    ): String {
        val fallback = model in FALLBACK_MODELS
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", MAX_OUTPUT_TOKENS)
            put("system", system)
            putJsonObject("output_config") {
                putJsonObject("format") {
                    put("type", "json_schema")
                    put("schema", schema)
                }
            }
            // A policy refusal is re-served by another model inside the same
            // call — still one request from the app's side.
            if (fallback) put("fallbacks", "default")
            putJsonArray("messages") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        images.forEach { img ->
                            add(buildJsonObject {
                                put("type", "image")
                                putJsonObject("source") {
                                    put("type", "base64")
                                    put("media_type", "image/jpeg")
                                    put("data", Base64.getEncoder().encodeToString(img.jpeg))
                                }
                            })
                        }
                        add(buildJsonObject { put("type", "text"); put("text", user) })
                    }
                })
            }
        }.toString()

        val headers = mutableMapOf("x-api-key" to apiKey, "anthropic-version" to "2023-06-01")
        if (fallback) headers["anthropic-beta"] = "server-side-fallback-2026-07-01"
        val root = json.parseToJsonElement(post("https://api.anthropic.com/v1/messages", body, headers)).jsonObject
        root["error"]?.let { err ->
            error(err.jsonObject["message"]?.jsonPrimitive?.content ?: "Anthropic API error")
        }
        val stop = root["stop_reason"]?.jsonPrimitive?.content
        if (stop == "refusal") error("The model declined this request.")
        // Only text blocks carry the answer — thinking blocks are empty by default.
        val text = root["content"]!!.jsonArray
            .filter { it.jsonObject["type"]?.jsonPrimitive?.content == "text" }
            .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }
            .joinToString("")
            .trim()
        if (stop == "max_tokens") error("The answer ran past the length limit — press the button again.")
        if (text.isBlank()) error("The model returned an empty answer (stop_reason: ${stop ?: "unknown"}).")
        return text
    }

    private fun askGemini(
        apiKey: String, model: String, system: String, user: String, schema: JsonObject, images: List<Image>,
    ): String {
        val body = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") { add(buildJsonObject { put("text", system) }) }
            }
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        images.forEach { img ->
                            add(buildJsonObject {
                                putJsonObject("inline_data") {
                                    put("mime_type", "image/jpeg")
                                    put("data", Base64.getEncoder().encodeToString(img.jpeg))
                                }
                            })
                        }
                        add(buildJsonObject { put("text", user) })
                    }
                })
            }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", MAX_OUTPUT_TOKENS)
                put("responseMimeType", "application/json")
                put("responseSchema", schema)
            }
        }.toString()

        val root = json.parseToJsonElement(post(
            url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            body = body,
            headers = mapOf("x-goog-api-key" to apiKey),
        )).jsonObject
        root["error"]?.let { err ->
            error(err.jsonObject["message"]?.jsonPrimitive?.content ?: "Gemini API error")
        }
        val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: error("Gemini returned no answer.")
        val text = candidate["content"]?.jsonObject?.get("parts")?.jsonArray
            ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }
            ?.joinToString("")
            ?.trim()
            .orEmpty()
        if (text.isBlank()) {
            val finish = candidate["finishReason"]?.jsonPrimitive?.content
            error(when (finish) {
                "MAX_TOKENS" -> "The answer ran past the length limit — press the button again."
                else -> "The model returned an empty answer (finishReason: ${finish ?: "unknown"})."
            })
        }
        return text
    }

    /**
     * Gemini's responseSchema is an OpenAPI subset: upper-case type names and
     * no `additionalProperties` / `description` on enums is fine. Convert the
     * JSON Schema recursively.
     */
    private fun toGeminiSchema(e: JsonElement): JsonObject {
        val o = e.jsonObject
        return buildJsonObject {
            o.forEach { (k, v) ->
                when (k) {
                    "additionalProperties" -> {}
                    "type" -> put("type", JsonPrimitive(v.jsonPrimitive.content.uppercase()))
                    "properties" -> putJsonObject("properties") {
                        v.jsonObject.forEach { (pk, pv) -> put(pk, toGeminiSchema(pv)) }
                    }
                    "items" -> put("items", toGeminiSchema(v))
                    else -> put(k, v)
                }
            }
        }
    }

    private fun post(url: String, body: String, headers: Map<String, String>): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = TIMEOUT_MS
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            stream?.bufferedReader()?.use { it.readText() }
                ?: error("HTTP ${conn.responseCode} with empty body")
        } finally {
            conn.disconnect()
        }
    }
}
