package com.zerowaste.music.data.scanner

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MediaContentObserver(
    private val scope: CoroutineScope,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val onDebouncedChange: suspend () -> Unit
) : ContentObserver(Handler(Looper.getMainLooper())) {

    private var debounceJob: Job? = null

    override fun onChange(selfChange: Boolean) {
        onChange(selfChange, null)
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(debounceMs)
            onDebouncedChange()
        }
    }

    fun register(contentResolver: ContentResolver) {
        contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            true,
            this
        )
    }

    fun unregister(contentResolver: ContentResolver) {
        debounceJob?.cancel()
        debounceJob = null
        contentResolver.unregisterContentObserver(this)
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 2000L
    }
}
