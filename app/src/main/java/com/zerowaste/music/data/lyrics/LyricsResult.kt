package com.zerowaste.music.data.lyrics

sealed interface LyricsResult {
    data object Loading : LyricsResult
    data class Synced(val lines: List<LrcLine>) : LyricsResult
    data class Plain(val text: String) : LyricsResult
    data object NotFound : LyricsResult
}
