package com.zerowaste.music.core.db

import android.database.sqlite.SQLiteException
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.zerowaste.music.core.text.TextNormalizer
import com.zerowaste.music.domain.tier1.TrackSearchRecord
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE mediaStoreId = :mediaStoreId")
    suspend fun getByMediaStoreId(mediaStoreId: Long): TrackEntity?

    @Query("SELECT id, mediaStoreId FROM tracks")
    suspend fun getTrackIdentities(): List<TrackIdentity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrack(track: TrackEntity): Long

    @Query(
        """
        UPDATE tracks
        SET title = :title,
            artist = :artist,
            album = :album,
            durationMs = :durationMs,
            contentUri = :contentUri,
            normalizedTitle = :normalizedTitle,
            normalizedArtist = :normalizedArtist,
            updatedAt = :updatedAt
        WHERE mediaStoreId = :mediaStoreId
        """
    )
    suspend fun updateScannedMetadata(
        mediaStoreId: Long,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        contentUri: String,
        normalizedTitle: String,
        normalizedArtist: String,
        updatedAt: Long
    ): Int

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun getById(id: Long): TrackEntity?

    @Query(
        """
        SELECT tracks.id, tracks.title, tracks.artist, tracks.normalizedTitle,
               tracks.normalizedArtist, tracks.aliasKeywords
        FROM tracks INNER JOIN tracks_fts ON tracks.rowid = tracks_fts.rowid
        WHERE tracks_fts MATCH :ftsQuery
        ORDER BY tracks.title COLLATE NOCASE
        """
    )
    suspend fun searchFtsRecords(ftsQuery: String): List<TrackSearchRecord>

    suspend fun safeSearchFts(rawQuery: String): List<TrackSearchRecord> {
        val safeQuery = sanitizeFtsQuery(rawQuery)
        if (safeQuery.isBlank()) return emptyList()
        return try {
            searchFtsRecords(safeQuery)
        } catch (_: SQLiteException) {
            emptyList()
        }
    }

    @Query(
        """
        SELECT id, title, artist, normalizedTitle, normalizedArtist, aliasKeywords
        FROM tracks
        ORDER BY title COLLATE NOCASE
        """
    )
    suspend fun getAllSearchRecords(): List<TrackSearchRecord>

    @Query("SELECT COUNT(*) FROM tracks")
    fun observeTrackCount(): Flow<Int>

    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE ASC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT id, title, artist, durationMs, contentUri
        FROM tracks
        ORDER BY title COLLATE NOCASE ASC
        """
    )
    fun observeTrackRows(): Flow<List<TrackRowUi>>

    @Query("SELECT * FROM tracks")
    suspend fun getAllForEmbedding(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE embeddingBlob IS NULL")
    suspend fun getTracksMissingEmbedding(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE embeddingBlob IS NOT NULL")
    suspend fun getIndexedTracks(): List<TrackEntity>

    @Query("UPDATE tracks SET embeddingBlob = :embeddingBlob WHERE id = :id")
    suspend fun updateEmbedding(id: Long, embeddingBlob: ByteArray): Int

    @Query("UPDATE tracks SET aliasKeywords = :aliasKeywords WHERE id = :id")
    suspend fun updateAliasKeywords(id: Long, aliasKeywords: String): Int

    suspend fun removeAlias(id: Long, aliasToRemove: String): Boolean {
        val normalizedAlias = TextNormalizer.normalize(aliasToRemove)
        if (normalizedAlias.isBlank()) return false
        val track = getById(id) ?: return false
        val aliases = track.aliasKeywords
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val remainingAliases = aliases.filterNot {
            TextNormalizer.normalize(it).equals(normalizedAlias, ignoreCase = true)
        }
        if (remainingAliases.size == aliases.size) return false
        return updateAliasKeywords(id, remainingAliases.joinToString(", ")) > 0
    }

    @Query("UPDATE tracks SET aliasKeywords = ''")
    suspend fun clearAllLearnedAliases(): Int

    @Query("SELECT * FROM tracks WHERE TRIM(aliasKeywords) = '' ORDER BY id ASC LIMIT :limit")
    suspend fun getUntaggedTracks(limit: Int = 35): List<TrackEntity>

    @Query("UPDATE tracks SET aliasKeywords = :tags, embeddingBlob = NULL WHERE id = :id")
    suspend fun updateTags(id: Long, tags: String): Int

    suspend fun appendAlias(id: Long, newAlias: String): Boolean {
        val normalized = TextNormalizer.normalize(newAlias)
        if (normalized.isBlank()) return false
        val track = getById(id) ?: return false
        val existing = track.aliasKeywords
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (existing.any { it.equals(normalized, ignoreCase = true) }) {
            return false
        }
        val merged = (existing + normalized).joinToString(", ")
        if (merged.length > MAX_ALIAS_LENGTH && track.aliasKeywords.length >= MAX_ALIAS_LENGTH) {
            return false
        }
        val capped = if (merged.length <= MAX_ALIAS_LENGTH) {
            merged
        } else {
            merged.take(MAX_ALIAS_LENGTH).trimEnd(',', ' ')
        }
        return updateAliasKeywords(id, capped) > 0
    }

    companion object {
        private const val MAX_ALIAS_LENGTH = 300

        fun sanitizeFtsQuery(rawQuery: String): String =
            rawQuery
                .replace(Regex("""[-*"():]"""), " ")
                .split(Regex("\\s+"))
                .filter { token ->
                    token.isNotBlank() &&
                        token.uppercase() !in setOf("AND", "OR", "NOT", "NEAR")
                }
                .joinToString(" ")
    }
}

data class TrackIdentity(
    val id: Long,
    val mediaStoreId: Long
)
