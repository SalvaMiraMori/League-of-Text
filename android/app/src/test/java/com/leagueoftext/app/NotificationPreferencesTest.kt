package com.leagueoftext.app

import com.leagueoftext.app.data.NotificationCategory
import com.leagueoftext.app.data.NotificationLevel
import com.leagueoftext.app.data.shouldNotify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPreferencesTest {

    /** Tots els `type` que envia el backend (`game.py` i `messaging.send`). */
    private val backendTypes = listOf(
        "match", "game_start", "game_end", "draft", "kill", "first_blood", "multikill",
        "tower", "first_tower", "inhibitor", "baron", "baron_power_play", "elder",
        "dragon", "soul_point", "soul", "voidgrubs", "herald", "pause", "unpause",
    )

    @Test
    fun everyBackendTypeHasOneCategory() {
        backendTypes.forEach { type ->
            assertEquals(type, 1, NotificationCategory.entries.count { type in it.types })
        }
        assertNull(NotificationCategory.of("something_new"))
        assertNull(NotificationCategory.of(null))
    }

    @Test
    fun resultsOnly() {
        val enabled = NotificationLevel.RESULTS.categories!!
        assertTrue(shouldNotify("match", enabled))
        assertTrue(shouldNotify("game_start", enabled))
        assertTrue(shouldNotify("game_end", enabled))
        assertFalse(shouldNotify("draft", enabled))
        assertFalse(shouldNotify("kill", enabled))
        assertFalse(shouldNotify("baron", enabled))
    }

    @Test
    fun keyMomentsSkipNoisyTypes() {
        val enabled = NotificationLevel.MAJOR.categories!!
        listOf("match", "game_end", "draft", "first_blood", "multikill", "baron", "elder", "soul").forEach {
            assertTrue(it, shouldNotify(it, enabled))
        }
        listOf("kill", "tower", "inhibitor", "voidgrubs", "herald", "pause").forEach {
            assertFalse(it, shouldNotify(it, enabled))
        }
    }

    @Test
    fun unknownTypesOnlyWithEverything() {
        assertTrue(shouldNotify("something_new", NotificationLevel.ALL.categories!!))
        assertTrue(shouldNotify(null, NotificationLevel.ALL.categories!!))
        assertFalse(shouldNotify("something_new", NotificationLevel.MAJOR.categories!!))
        assertFalse(shouldNotify("something_new", NotificationCategory.ALL - NotificationCategory.PAUSES))
    }

    @Test
    fun levelFromCategories() {
        assertEquals(NotificationLevel.ALL, NotificationLevel.of(NotificationCategory.ALL))
        assertEquals(NotificationLevel.RESULTS, NotificationLevel.of(setOf(NotificationCategory.RESULTS)))
        assertEquals(NotificationLevel.MAJOR, NotificationLevel.of(NotificationLevel.MAJOR.categories!!))
        assertEquals(NotificationLevel.CUSTOM, NotificationLevel.of(NotificationLevel.MAJOR.categories!! + NotificationCategory.STRUCTURES))
        assertEquals(NotificationLevel.CUSTOM, NotificationLevel.of(emptySet()))
        assertEquals(NotificationLevel.ALL, NotificationLevel.DEFAULT)
    }
}
