package com.zerowaste.music.domain.tier3

import com.zerowaste.music.domain.tier2.Tier2Result
import com.zerowaste.music.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

interface Tier3RouterClient {
    suspend fun route(
        rawQuery: String,
        tier2Result: Tier2Result,
        apiKey: String
    ): Tier3ClientResult
}

class GeminiTier3Client(
    private val proxyUrl: String = BuildConfig.TIER3_PROXY_URL,
    private val proxyToken: String = BuildConfig.TIER3_PROXY_TOKEN
) : Tier3RouterClient {
    data class GenerateContentResponse(
        val statusCode: Int?,
        val body: String,
        val error: String? = null
    )

    suspend fun executeGenerateContent(requestBody: String, personalKey: String): GenerateContentResponse =
        withContext(Dispatchers.IO) {
            val target = selectRequestTarget(personalKey.trim(), proxyUrl, proxyToken)
                ?: return@withContext GenerateContentResponse(null, "", "Tier 3 unavailable")
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(target.url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    doInput = true
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty(target.headerName, target.headerValue)
                }
                OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { writer ->
                    writer.write(requestBody)
                }
                val status = connection.responseCode
                val stream = if (status == HttpURLConnection.HTTP_OK) connection.inputStream else connection.errorStream
                val body = stream?.let { input ->
                    BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { it.readText() }
                }.orEmpty()
                GenerateContentResponse(status, body)
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                GenerateContentResponse(null, "", exception.javaClass.simpleName +
                    (exception.message?.let { ": $it" } ?: ""))
            } finally {
                connection?.disconnect()
            }
        }

    override suspend fun route(
        rawQuery: String,
        tier2Result: Tier2Result,
        apiKey: String
    ): Tier3ClientResult = withContext(Dispatchers.IO) {
        val startedNs = System.nanoTime()
        val personalKey = apiKey.trim()
        val target = selectRequestTarget(personalKey, proxyUrl, proxyToken)
        if (target == null) {
            return@withContext Tier3ClientResult.Failure("Tier 3 unavailable: no personal key or proxy configured", 0L)
        }
        if (tier2Result.candidates.isEmpty() || tier2Result.compactPipePayload.isBlank()) {
            return@withContext Tier3ClientResult.Failure("No candidate tracks", 0L)
        }

        val response = executeGenerateContent(buildRequestBody(rawQuery, tier2Result.compactPipePayload), personalKey)
        val latencyMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(0L)
        val statusCode = response.statusCode
        if (statusCode == null) {
            return@withContext Tier3ClientResult.Failure(response.error ?: "Tier 3 request failed", latencyMs)
        }
        if (statusCode != HttpURLConnection.HTTP_OK) {
            val snippet = response.body.trim().take(ERROR_SNIPPET_MAX_CHARS)
            return@withContext Tier3ClientResult.Failure(
                if (snippet.isNotEmpty()) "Gemini HTTP $statusCode: $snippet" else "Gemini HTTP $statusCode",
                latencyMs
            )
        }
        val allowedIds = tier2Result.candidates.mapTo(HashSet()) { it.track.id }
        val parsed = GeminiResponseParser.parse(response.body, allowedIds)
            ?: return@withContext Tier3ClientResult.Failure("Failed to parse Gemini JSON response", latencyMs)
        Tier3ClientResult.Success(response = parsed, latencyMs = latencyMs)
    }

    internal fun buildRequestBody(rawQuery: String, compactPipePayload: String): String {
        val prompt = buildString {
            appendLine("You are a music library router. Choose ONLY from the candidate tracks below (format: id|title|artist).")
            appendLine("Rules:")
            appendLine("- Never invent or modify any song_id; every id in song_ids MUST exactly match an id from the list.")
            appendLine("- If the user wants a specific song/track, set mode=\"single\" and return exactly 1 id in song_ids.")
            appendLine("- If the user asks for a mood, vibe, activity, or playlist/mix, set mode=\"playlist\" and return 8 to 15 varied ids in song_ids (or all matching candidates if fewer than 8).")
            appendLine("- Select 8-15 tracks matching the mood/genre with high variety; DO NOT just pick the first few candidates; explore the entire candidate list to create an exciting, diverse mix.")
            appendLine("- Keep tts_reply short, natural, and in the same language as the user query when possible.")
            appendLine()
            appendLine("User query: $rawQuery")
            appendLine("Candidates:")
            append(compactPipePayload)
        }

        val responseSchema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put(
                        "mode",
                        JSONObject().apply {
                            put("type", "STRING")
                            put("enum", JSONArray().put("single").put("playlist"))
                        }
                    )
                    put(
                        "song_ids",
                        JSONObject().apply {
                            put("type", "ARRAY")
                            put("items", JSONObject().apply { put("type", "STRING") })
                        }
                    )
                    put(
                        "tts_reply",
                        JSONObject().apply {
                            put("type", "STRING")
                        }
                    )
                }
            )
            put("required", JSONArray().put("mode").put("song_ids").put("tts_reply"))
        }

        val generationConfig = JSONObject().apply {
            put("thinkingConfig", JSONObject().put("thinkingLevel", "MINIMAL"))
            put("responseMimeType", "application/json")
            put("responseSchema", responseSchema)
        }

        val userContent = JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        }

        return JSONObject().apply {
            put("contents", JSONArray().put(userContent))
            put("generationConfig", generationConfig)
        }.toString()
    }

    internal data class RequestTarget(val url: String, val headerName: String, val headerValue: String)

    internal fun selectRequestTarget(personalKey: String, proxyUrl: String, proxyToken: String): RequestTarget? =
        if (personalKey.isNotBlank()) {
            RequestTarget(ENDPOINT_URL, "x-goog-api-key", personalKey.trim())
        } else if (proxyUrl.isNotBlank()) {
            RequestTarget(proxyUrl.trim(), "x-app-token", proxyToken)
        } else null

    companion object {
        const val ENDPOINT_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"
        const val CONNECT_TIMEOUT_MS = 6000
        const val READ_TIMEOUT_MS = 10000
        private const val ERROR_SNIPPET_MAX_CHARS = 500
    }
}
