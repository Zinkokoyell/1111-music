package com.zerowaste.music.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UserCollectionsDao {
    @Query("SELECT * FROM unified_favorites ORDER BY addedAt DESC")
    fun observeFavorites(): Flow<List<UnifiedFavoriteEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM unified_favorites WHERE trackKey = :trackKey)")
    fun observeIsFavorite(trackKey: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM unified_favorites WHERE trackKey = :trackKey)")
    suspend fun isFavorite(trackKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(favorite: UnifiedFavoriteEntity)

    @Query("DELETE FROM unified_favorites WHERE trackKey = :trackKey")
    suspend fun deleteFavorite(trackKey: String): Int

    @Query("SELECT * FROM playlists ORDER BY updatedAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId")
    suspend fun getPlaylist(playlistId: Long): PlaylistEntity?

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Update
    suspend fun updatePlaylist(playlist: PlaylistEntity): Int

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long): Int

    @Query("SELECT * FROM playlist_items WHERE playlistId = :playlistId ORDER BY position ASC, id ASC")
    fun observePlaylistItems(playlistId: Long): Flow<List<PlaylistItemEntity>>

    @Insert
    suspend fun insertPlaylistItem(item: PlaylistItemEntity): Long

    @Query("DELETE FROM playlist_items WHERE id = :itemId")
    suspend fun deletePlaylistItem(itemId: Long): Int

    @Query("SELECT * FROM downloaded_tracks WHERE videoId = :videoId")
    suspend fun getDownloadedByVideoId(videoId: String): DownloadedTrackEntity?

    @Query("SELECT * FROM downloaded_tracks WHERE videoId = :videoId")
    fun observeDownloadedByVideoId(videoId: String): Flow<DownloadedTrackEntity?>

    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    fun observeAllDownloaded(): Flow<List<DownloadedTrackEntity>>

    @Query("SELECT * FROM downloaded_tracks ORDER BY downloadedAt DESC")
    suspend fun getAllDownloaded(): List<DownloadedTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownloaded(track: DownloadedTrackEntity)

    @Query("DELETE FROM downloaded_tracks WHERE videoId = :videoId")
    suspend fun deleteDownloaded(videoId: String): Int
}
