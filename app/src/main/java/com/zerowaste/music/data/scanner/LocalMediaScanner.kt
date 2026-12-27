package com.zerowaste.music.data.scanner

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalMediaScanner(context: Context) {
    private val contentResolver = context.applicationContext.contentResolver

    suspend fun scanDeviceAudio(): List<ScannedTrack> = withContext(Dispatchers.IO) {
        val pathColumns = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DATA)
        } else {
            arrayOf(MediaStore.Audio.Media.DATA)
        }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE
        ) + pathColumns
        val selection =
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf("15000")
        val cursor = contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        ) ?: throw IllegalStateException("MediaStore audio query returned no cursor")

        cursor.use { result ->
            val idColumn = result.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameColumn = result.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
            val titleColumn = result.getColumnIndex(MediaStore.Audio.Media.TITLE)
            val artistColumn = result.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val albumColumn = result.getColumnIndex(MediaStore.Audio.Media.ALBUM)
            val durationColumn = result.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val mimeColumn = result.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val relativePathColumn = result.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            val dataPathColumn = result.getColumnIndex(MediaStore.Audio.Media.DATA)
            buildList {
                while (result.moveToNext()) {
                    val displayName = result.stringOrNull(nameColumn)
                    if (MediaMetadataSanitizer.isVoiceRecording(
                            displayName,
                            result.stringOrNull(relativePathColumn)
                                ?: result.stringOrNull(dataPathColumn)
                        )
                    ) {
                        continue
                    }
                    if (!MediaMetadataSanitizer.isSupportedAudio(
                            displayName,
                            result.stringOrNull(mimeColumn)
                        )
                    ) {
                        continue
                    }

                    val mediaStoreId = result.getLong(idColumn)
                    val metadata = MediaMetadataSanitizer.sanitize(
                        title = result.stringOrNull(titleColumn),
                        artist = result.stringOrNull(artistColumn),
                        album = result.stringOrNull(albumColumn),
                        displayName = displayName
                    )
                    add(
                        ScannedTrack(
                            mediaStoreId = mediaStoreId,
                            title = metadata.title,
                            artist = metadata.artist,
                            album = metadata.album,
                            durationMs = result.getLong(durationColumn),
                            contentUri = ContentUris.withAppendedId(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                mediaStoreId
                            ).toString(),
                            normalizedTitle = metadata.normalizedTitle,
                            normalizedArtist = metadata.normalizedArtist
                        )
                    )
                }
            }
        }
    }

    private fun android.database.Cursor.stringOrNull(columnIndex: Int): String? =
        if (columnIndex >= 0 && !isNull(columnIndex)) getString(columnIndex) else null
}
