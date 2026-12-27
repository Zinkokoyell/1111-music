package com.zerowaste.music.data.scanner

import androidx.room.withTransaction
import com.zerowaste.music.core.db.MusicDatabase
import com.zerowaste.music.core.db.TrackEntity

data class ScanSummary(
    val totalScanned: Int,
    val inserted: Int,
    val updated: Int,
    val deleted: Int,
    val insertedTitles: List<String> = emptyList()
)

class TrackSyncRepository(
    private val database: MusicDatabase,
    private val scanner: LocalMediaScanner
) {
    suspend fun syncDeviceLibrary(): ScanSummary {
        val scannedTracks = scanner.scanDeviceAudio()
        val scannedIds = scannedTracks.mapTo(HashSet()) { it.mediaStoreId }
        val timestamp = System.currentTimeMillis()

        return database.withTransaction {
            val dao = database.trackDao()
            val existing = dao.getTrackIdentities()
            val existingMediaStoreIds = existing.mapTo(HashSet()) { it.mediaStoreId }
            var inserted = 0
            var updated = 0
            val insertedTitles = mutableListOf<String>()

            scannedTracks.forEach { track ->
                if (track.mediaStoreId in existingMediaStoreIds) {
                    dao.updateScannedMetadata(
                        mediaStoreId = track.mediaStoreId,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        durationMs = track.durationMs,
                        contentUri = track.contentUri,
                        normalizedTitle = track.normalizedTitle,
                        normalizedArtist = track.normalizedArtist,
                        updatedAt = timestamp
                    )
                    updated++
                } else {
                    val rowId = dao.insertTrack(
                        TrackEntity(
                            mediaStoreId = track.mediaStoreId,
                            title = track.title,
                            artist = track.artist,
                            album = track.album,
                            durationMs = track.durationMs,
                            contentUri = track.contentUri,
                            normalizedTitle = track.normalizedTitle,
                            normalizedArtist = track.normalizedArtist,
                            updatedAt = timestamp
                        )
                    )
                    if (rowId != -1L) {
                        inserted++
                        insertedTitles.add(track.title)
                    } else {
                        updated++
                    }
                }
            }

            val staleIds = existing
                .asSequence()
                .filterNot { it.mediaStoreId in scannedIds }
                .map { it.id }
                .toList()
            var deleted = 0
            staleIds.chunked(500).forEach { ids ->
                deleted += dao.deleteByIds(ids)
            }

            ScanSummary(
                totalScanned = scannedTracks.size,
                inserted = inserted,
                updated = updated,
                deleted = deleted,
                insertedTitles = insertedTitles
            )
        }
    }
}
