package com.zerowaste.music.core.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class UserCollectionsTest {

    @Test
    fun trackKeyFormatting() {
        assertEquals("local:42", TrackKeys.local(42L))
        assertEquals("yt:abc_123", TrackKeys.youtube("abc_123"))
        assertEquals("local", TrackKeys.sourceTypeOf("local:7"))
        assertEquals("yt", TrackKeys.sourceTypeOf("yt:xyz"))
        assertEquals("", TrackKeys.sourceTypeOf("malformed"))
    }

    @Test
    fun migrationCreatesAllTablesAndIndex() {
        val sql = UserCollectionsMigration.SQL
        assertEquals(5, sql.size)
        assertTrue(sql[0].contains("CREATE TABLE IF NOT EXISTS `unified_favorites`"))
        assertTrue(sql[0].contains("PRIMARY KEY(`trackKey`)"))
        assertTrue(sql[1].contains("CREATE TABLE IF NOT EXISTS `playlists`"))
        assertTrue(sql[1].contains("AUTOINCREMENT"))
        assertTrue(sql[2].contains("CREATE TABLE IF NOT EXISTS `playlist_items`"))
        assertTrue(sql[2].contains("ON DELETE CASCADE"))
        assertTrue(sql[3].contains("CREATE INDEX IF NOT EXISTS `index_playlist_items_playlistId`"))
        assertTrue(sql[4].contains("CREATE TABLE IF NOT EXISTS `downloaded_tracks`"))
        assertTrue(sql.none { it.contains("DROP TABLE", ignoreCase = true) })
        assertNotNull(MusicDatabase.MIGRATION_1_2)
    }

    @Test
    fun entityContracts() {
        val fav = UnifiedFavoriteEntity(
            "yt:v1", "yt", "T", "A", "Al", null, "v1", 1000L, 10L
        )
        assertEquals("yt:v1", fav.trackKey)
        assertEquals(0L, PlaylistEntity(name = "Mix", createdAt = 1L, updatedAt = 2L).id)
        val item = PlaylistItemEntity(
            playlistId = 3L, trackKey = "local:1", sourceType = "local",
            title = "T", artist = "A", album = "Al", artworkUrl = null,
            uriOrVideoId = "1", durationMs = 5L, position = 0, addedAt = 1L
        )
        assertEquals(0L, item.id)
        val dl = DownloadedTrackEntity(
            videoId = "v1", trackKey = "yt:v1", title = "T", artist = "A",
            album = "Al", localAudioPath = "/a", localCoverPath = null,
            durationMs = 1L, fileSizeBytes = 2L, downloadedAt = 3L
        )
        assertEquals("v1", dl.videoId)
    }

    @Test
    fun entityFieldsMatchSchema() {
        assertEquals(
            listOf("trackKey", "sourceType", "title", "artist", "album", "artworkUrl", "uriOrVideoId", "durationMs", "addedAt"),
            UnifiedFavoriteEntity::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") }
        )
        assertEquals(
            listOf("id", "name", "createdAt", "updatedAt"),
            PlaylistEntity::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") }
        )
        assertEquals(
            listOf(
                "id", "playlistId", "trackKey", "sourceType", "title", "artist", "album",
                "artworkUrl", "uriOrVideoId", "durationMs", "position", "addedAt"
            ),
            PlaylistItemEntity::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") }
        )
        assertEquals(
            listOf(
                "videoId", "trackKey", "title", "artist", "album", "localAudioPath",
                "localCoverPath", "durationMs", "fileSizeBytes", "downloadedAt"
            ),
            DownloadedTrackEntity::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") }
        )
    }

    @Test
    fun daoContractDeclaresFlowsAndQueries() {
        assertTrue(Modifier.isAbstract(UserCollectionsDao::class.java.modifiers))
        val methods = UserCollectionsDao::class.java.declaredMethods.associateBy { it.name }
        fun returnType(name: String) = methods.getValue(name).returnType
        assertTrue(Flow::class.java.isAssignableFrom(returnType("observeFavorites")))
        assertTrue(Flow::class.java.isAssignableFrom(returnType("observeIsFavorite")))
        assertTrue(Flow::class.java.isAssignableFrom(returnType("observePlaylists")))
        assertTrue(Flow::class.java.isAssignableFrom(returnType("observePlaylistItems")))
        assertTrue(Flow::class.java.isAssignableFrom(returnType("observeAllDownloaded")))
        assertEquals(listOf(String::class.java), methods.getValue("getDownloadedByVideoId").parameterTypes.take(1))
        assertEquals(listOf(String::class.java), methods.getValue("isFavorite").parameterTypes.filterNot { it.simpleName == "Continuation" })
        assertEquals(listOf(Long::class.javaPrimitiveType), methods.getValue("observePlaylistItems").parameterTypes.toList())
        assertTrue(methods.keys.containsAll(listOf("upsertFavorite", "deleteFavorite", "insertPlaylist", "insertPlaylistItem", "upsertDownloaded")))
    }
}
