package com.zerowaste.music.domain.enrichment

import com.zerowaste.music.core.db.TrackDao
import com.zerowaste.music.core.db.TrackEntity
import com.zerowaste.music.domain.tier2.EmbeddingIndexManager
import com.zerowaste.music.domain.tier3.ApiKeyStore
import com.zerowaste.music.domain.tier3.GeminiTier3Client
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

fun interface EnrichmentTagClient {
    suspend fun fetchTags(tracks: List<TrackEntity>, apiKey: String): Map<Long, String>?
}

data class EnrichmentResult(
    val processedCount: Int,
    val taggedCount: Int,
    val enrichedWithAi: Boolean
)

class LibraryAutoEnricher(
    private val getUntaggedTracks: suspend (limit: Int) -> List<TrackEntity>,
    private val updateTags: suspend (id: Long, tags: String) -> Unit,
    private val apiKeyProvider: () -> String,
    private val indexEmbeddings: suspend () -> Int,
    private val tagClient: EnrichmentTagClient = GeminiEnrichmentClient(),
    private val tier3AvailableProvider: () -> Boolean = { apiKeyProvider().isNotBlank() },
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val onBatchEnriched: (count: Int, sampleTitles: List<String>) -> Unit = { _, _ -> }
) {
    constructor(
        trackDao: TrackDao,
        apiKeyStore: ApiKeyStore,
        embeddingIndexManager: EmbeddingIndexManager,
        notifier: AutoEnrichmentNotifier? = null,
        tagClient: EnrichmentTagClient = GeminiEnrichmentClient(),
        batchSize: Int = DEFAULT_BATCH_SIZE
    ) : this(
        getUntaggedTracks = { limit -> trackDao.getUntaggedTracks(limit) },
        updateTags = { id, tags -> trackDao.updateTags(id, tags) },
        apiKeyProvider = { apiKeyStore.getApiKey() },
        indexEmbeddings = { embeddingIndexManager.indexMissingEmbeddings() },
        tagClient = tagClient,
        tier3AvailableProvider = apiKeyStore::isTier3Available,
        batchSize = batchSize,
        onBatchEnriched = { count, sampleTitles ->
            notifier?.notifySynced(
                count = count,
                enrichedWithAi = true,
                sampleTitles = sampleTitles
            )
        }
    )

    suspend fun enrichUntaggedTracks(): EnrichmentResult {
        val safeBatchSize = batchSize.coerceIn(1, DEFAULT_BATCH_SIZE)
        val apiKey = apiKeyProvider().trim()
        if (!tier3AvailableProvider()) {
            runCatching { indexEmbeddings() }
            return EnrichmentResult(processedCount = 0, taggedCount = 0, enrichedWithAi = false)
        }

        val attemptedIds = HashSet<Long>()
        val taggedTitles = mutableListOf<String>()
        var processedCount = 0
        var taggedCount = 0
        var anyAiSuccess = false

        while (true) {
            val batch = getUntaggedTracks(safeBatchSize + attemptedIds.size)
                .filterNot { it.id in attemptedIds }
                .take(safeBatchSize)
            if (batch.isEmpty()) break

            batch.forEach { attemptedIds.add(it.id) }
            processedCount += batch.size
            val titlesById = batch.associate { it.id to it.title }

            val tagsById = try {
                tagClient.fetchTags(batch, apiKey)
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                null
            } ?: break

            anyAiSuccess = true
            for ((id, rawTags) in tagsById) {
                val cleaned = rawTags.trim().replace(Regex("\\s+"), " ")
                if (cleaned.isNotEmpty()) {
                    updateTags(id, cleaned)
                    taggedCount++
                    titlesById[id]?.let { taggedTitles.add(it) }
                }
            }
        }

        runCatching { indexEmbeddings() }

        val enrichedWithAi = anyAiSuccess && taggedCount > 0
        if (enrichedWithAi) {
            onBatchEnriched(taggedCount, taggedTitles)
        }

        return EnrichmentResult(
            processedCount = processedCount,
            taggedCount = taggedCount,
            enrichedWithAi = enrichedWithAi
        )
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 35
    }
}

class GeminiEnrichmentClient(
    private val tier3Client: GeminiTier3Client = GeminiTier3Client()
) : EnrichmentTagClient {
    override suspend fun fetchTags(tracks: List<TrackEntity>, apiKey: String): Map<Long, String>? {
        if (tracks.isEmpty()) return null
        val response = tier3Client.executeGenerateContent(buildRequestBody(tracks), apiKey)
        if (response.statusCode != 200) return null
        return EnrichmentResponseParser.parse(response.body, tracks.mapTo(HashSet()) { it.id })
    }

    internal fun buildRequestBody(tracks: List<TrackEntity>): String {
        val compactPayload = tracks.joinToString("\n") { track ->
            "${track.id}|${track.title}|${track.artist}"
        }
        val prompt = buildString {
            appendLine("Tag each music track below (format: id|title|artist) with 2 to 4 concise lowercase genre/mood keywords separated by spaces (e.g. \"rock classic-rock\", \"acoustic sad\", \"hip-hop\").")
            appendLine("Return ONLY valid JSON matching the schema. Keep every id exact.")
            appendLine()
            appendLine("Tracks:")
            append(compactPayload)
        }

        val itemSchema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("id", JSONObject().apply { put("type", "STRING") })
                    put("tags", JSONObject().apply { put("type", "STRING") })
                }
            )
            put("required", JSONArray().put("id").put("tags"))
        }

        val responseSchema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put(
                        "tracks",
                        JSONObject().apply {
                            put("type", "ARRAY")
                            put("items", itemSchema)
                        }
                    )
                }
            )
            put("required", JSONArray().put("tracks"))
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

}

object EnrichmentResponseParser {
    fun parse(rawJson: String, allowedIds: Set<Long>): Map<Long, String>? {
        if (rawJson.isBlank() || allowedIds.isEmpty()) return null
        return try {
            val root = JSONObject(rawJson)
            val payloadJson = extractPayloadJson(root) ?: return null
            val payload = JSONObject(stripCodeFences(payloadJson))
            val items = payload.optJSONArray("tracks") ?: return null
            val result = LinkedHashMap<Long, String>()
            for (i in 0 until items.length()) {
                val entry = items.optJSONObject(i) ?: continue
                val rawId = entry.opt("id") ?: continue
                val id = when (rawId) {
                    is Number -> rawId.toLong()
                    is String -> rawId.trim().toLongOrNull()
                    else -> rawId.toString().trim().toLongOrNull()
                } ?: continue
                if (id !in allowedIds) continue
                val tags = entry.optString("tags", "")
                    .trim()
                    .replace(Regex("\\s+"), " ")
                if (tags.isNotEmpty()) {
                    result[id] = tags
                }
            }
            result
        } catch (_: JSONException) {
            null
        }
    }

    private fun extractPayloadJson(root: JSONObject): String? {
        if (root.has("tracks")) {
            return root.toString()
        }
        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val firstCandidate = candidates.optJSONObject(0) ?: return null
        val content = firstCandidate.optJSONObject("content") ?: return null
        val parts = content.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val text = part.optString("text", "")
            if (text.isNotBlank()) return text
        }
        return null
    }

    private fun stripCodeFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        return trimmed
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }
}
