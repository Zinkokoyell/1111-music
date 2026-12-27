package com.zerowaste.music.domain.tier3

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AliasLearningCoordinatorTest {
    @Test
    fun aliasIsNotCommittedAtFiveSeconds() = runBlocking {
        val committedAliases = mutableListOf<Pair<Long, String>>()
        val coordinator = coordinator(committedAliases, mutableListOf())
        coordinator.stagePendingAlias(11L, "golden hour")

        coordinator.onPositionTick(11L, 5_000L, 180_000L)

        assertEquals(emptyList<Pair<Long, String>>(), committedAliases)
    }

    @Test
    fun aliasIsCommittedAtTenSeconds() = runBlocking {
        val committedAliases = mutableListOf<Pair<Long, String>>()
        val coordinator = coordinator(committedAliases, mutableListOf())
        coordinator.stagePendingAlias(11L, "golden hour")

        coordinator.onPositionTick(11L, 10_000L, 180_000L)

        assertEquals(listOf(11L to "golden hour"), committedAliases)
    }

    @Test
    fun fastSkipAtThreeSecondsEvictsPendingAlias() = runBlocking {
        val committedAliases = mutableListOf<Pair<Long, String>>()
        val removedAliases = mutableListOf<Pair<Long, String>>()
        val coordinator = coordinator(committedAliases, removedAliases)
        coordinator.stagePendingAlias(11L, "golden hour")

        coordinator.onFastSkip(11L, 3_000L)
        coordinator.onPositionTick(11L, 10_000L, 180_000L)

        assertEquals(emptyList<Pair<Long, String>>(), committedAliases)
        assertEquals(listOf(11L to "golden hour"), removedAliases)
    }

    private fun coordinator(
        committedAliases: MutableList<Pair<Long, String>>,
        removedAliases: MutableList<Pair<Long, String>>
    ) = AliasLearningCoordinator(
        appendAlias = { trackId, alias ->
            committedAliases += trackId to alias
            true
        },
        removeAlias = { trackId, alias ->
            removedAliases += trackId to alias
            true
        }
    )
}
