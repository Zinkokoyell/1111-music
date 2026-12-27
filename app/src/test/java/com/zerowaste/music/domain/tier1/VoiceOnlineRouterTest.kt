package com.zerowaste.music.domain.tier1

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceOnlineRouterTest {

    @Test
    fun explicitEnglishKeywordOnline_overridesLocalMatchAndStripsKeyword() {
        val decision = VoiceOnlineRouter.route(
            rawTranscript = "play YouTube   LoFi Beats",
            hasConfidentLocalMatch = true,
            isNetworkAvailable = true,
        )
        assertEquals(VoiceRouteDecision.PlayOnline("play LoFi Beats"), decision)
    }

    @Test
    fun explicitStreamAndOnlineKeywords_routeOnline() {
        assertEquals(
            VoiceRouteDecision.PlayOnline("jazz"),
            VoiceOnlineRouter.route("online jazz", hasConfidentLocalMatch = true, isNetworkAvailable = true),
        )
        assertEquals(
            VoiceRouteDecision.PlayOnline("jazz"),
            VoiceOnlineRouter.route("jazz stream", hasConfidentLocalMatch = false, isNetworkAvailable = true),
        )
    }

    @Test
    fun explicitBurmeseKeyword_routesOnlineWhenConnected() {
        val decision = VoiceOnlineRouter.route(
            rawTranscript = "အွန်လိုင်း ချစ်သူ",
            hasConfidentLocalMatch = true,
            isNetworkAvailable = true,
        )
        assertEquals(VoiceRouteDecision.PlayOnline("ချစ်သူ"), decision)
    }

    @Test
    fun explicitKeywordOffline_returnsNoMatchOfflineWithCleanQuery() {
        val decision = VoiceOnlineRouter.route(
            rawTranscript = "online Myanmar Song",
            hasConfidentLocalMatch = true,
            isNetworkAvailable = false,
        )
        assertEquals(VoiceRouteDecision.NoMatchOffline("Myanmar Song"), decision)
    }

    @Test
    fun keywordOnly_fallsBackToLocalFirst() {
        assertEquals(
            VoiceRouteDecision.PlayLocal,
            VoiceOnlineRouter.route("online", hasConfidentLocalMatch = true, isNetworkAvailable = true),
        )
    }

    @Test
    fun spacedEnglishSttKeyword_routesOnlineAndStripsKeyword() {
        val decision = VoiceOnlineRouter.route(
            rawTranscript = "play baby on line",
            hasConfidentLocalMatch = true,
            isNetworkAvailable = true,
        )
        assertEquals(VoiceRouteDecision.PlayOnline("play baby"), decision)
    }

    @Test
    fun spacedBurmeseSttKeyword_routesOnlineAndStripsKeyword() {
        val decision = VoiceOnlineRouter.route(
            rawTranscript = "baby အွန် လိုင်း ဖွင့်",
            hasConfidentLocalMatch = true,
            isNetworkAvailable = true,
        )
        assertEquals(VoiceRouteDecision.PlayOnline("baby ဖွင့်"), decision)
    }

    @Test
    fun wordBoundary_doesNotMatchSubstringsInsideWords() {
        assertEquals(
            VoiceRouteDecision.PlayLocal,
            VoiceOnlineRouter.route("streamline upstream", hasConfidentLocalMatch = true, isNetworkAvailable = true),
        )
    }

    @Test
    fun noKeywordWithLocalMatch_returnsPlayLocal() {
        val decision = VoiceOnlineRouter.route(
            rawTranscript = "My Favorite Song",
            hasConfidentLocalMatch = true,
            isNetworkAvailable = true,
        )
        assertEquals(VoiceRouteDecision.PlayLocal, decision)
    }

    @Test
    fun noKeywordAndNoLocalMatch_routesOnlineOrOfflineFallback() {
        assertEquals(
            VoiceRouteDecision.PlayOnline("Rare Track"),
            VoiceOnlineRouter.route("  Rare Track  ", hasConfidentLocalMatch = false, isNetworkAvailable = true),
        )
        assertEquals(
            VoiceRouteDecision.NoMatchOffline("Rare Track"),
            VoiceOnlineRouter.route("  Rare Track  ", hasConfidentLocalMatch = false, isNetworkAvailable = false),
        )
    }
}
