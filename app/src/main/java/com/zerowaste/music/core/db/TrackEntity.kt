package com.zerowaste.music.core.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tracks",
    indices = [Index(value = ["mediaStoreId"], unique = true)]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaStoreId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val contentUri: String,
    val normalizedTitle: String,
    val normalizedArtist: String,
    val aliasKeywords: String = "",
    val embeddingBlob: ByteArray? = null,
    val updatedAt: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TrackEntity) return false
        return id == other.id && mediaStoreId == other.mediaStoreId && title == other.title &&
            artist == other.artist && album == other.album && durationMs == other.durationMs &&
            contentUri == other.contentUri && normalizedTitle == other.normalizedTitle &&
            normalizedArtist == other.normalizedArtist && aliasKeywords == other.aliasKeywords &&
            (embeddingBlob?.contentEquals(other.embeddingBlob) ?: (other.embeddingBlob == null)) &&
            updatedAt == other.updatedAt
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + mediaStoreId.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + artist.hashCode()
        result = 31 * result + album.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + contentUri.hashCode()
        result = 31 * result + normalizedTitle.hashCode()
        result = 31 * result + normalizedArtist.hashCode()
        result = 31 * result + aliasKeywords.hashCode()
        result = 31 * result + (embeddingBlob?.contentHashCode() ?: 0)
        result = 31 * result + updatedAt.hashCode()
        return result
    }
}
