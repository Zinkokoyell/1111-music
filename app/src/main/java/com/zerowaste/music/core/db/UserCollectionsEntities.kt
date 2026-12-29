package com.zerowaste.music.core.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "unified_favorites")
data class UnifiedFavoriteEntity(
    @PrimaryKey val trackKey: String,
    val sourceType: String,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String?,
    val uriOrVideoId: String,
    val durationMs: Long,
    val addedAt: Long
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "playlist_items",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["playlistId"])]
)
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val trackKey: String,
    val sourceType: String,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String?,
    val uriOrVideoId: String,
    val durationMs: Long,
    val position: Int,
    val addedAt: Long
)

@Entity(tableName = "downloaded_tracks")
data class DownloadedTrackEntity(
    @PrimaryKey val videoId: String,
    val trackKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val localAudioPath: String,
    val localCoverPath: String?,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val downloadedAt: Long
)

object TrackKeys {
    const val SOURCE_LOCAL = "local"
    const val SOURCE_YOUTUBE = "yt"

    fun local(trackId: Long): String = "$SOURCE_LOCAL:$trackId"
    fun youtube(videoId: String): String = "$SOURCE_YOUTUBE:$videoId"

    fun sourceTypeOf(trackKey: String): String =
        trackKey.substringBefore(':', missingDelimiterValue = "")
}
