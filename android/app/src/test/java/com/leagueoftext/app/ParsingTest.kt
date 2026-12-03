package com.leagueoftext.app

import com.leagueoftext.app.data.DraftBan
import com.leagueoftext.app.data.DraftPick
import com.leagueoftext.app.data.EventType
import com.leagueoftext.app.data.FirestoreParsers
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.ui.Formatters
import org.junit.Assert.assertEquals
import org.junit.Test

class ParsingTest {

    @Test
    fun clockToSeconds() {
        assertEquals(754, FirestoreParsers.clockToSeconds("12:34"))
        assertEquals(3754, FirestoreParsers.clockToSeconds("1:02:34"))
        assertEquals(0, FirestoreParsers.clockToSeconds("00:00"))
    }

    @Test
    fun formatsClock() {
        assertEquals("12:34", Formatters.clock(754))
        assertEquals("1:02:34", Formatters.clock(3754))
    }

    @Test
    fun legacyNotificationsGetATypeFromTheirText() {
        assertEquals(EventType.MULTIKILL, EventType.from(null, "Faker got a double kill."))
        assertEquals(EventType.FIRST_TOWER, EventType.from(null, "T1 destroyed the first tower!"))
        assertEquals(EventType.UNPAUSE, EventType.from(null, "The game has been unpaused!"))
        assertEquals(EventType.BARON, EventType.from("baron", "anything"))
    }

    @Test
    fun draftIsParsedFromTheGameDocument() {
        val draft = FirestoreParsers.draft(
            mapOf(
                "patch" to "16.20",
                "complete" to false,
                "blue" to mapOf(
                    "teamId" to "47558",
                    "bans" to listOf(mapOf("champion" to "Nocturne", "image" to "https://x/Nocturne.png"), "Orianna"),
                    "picks" to listOf(
                        mapOf("champion" to "Lee Sin", "image" to "https://x/LeeSin.png", "player" to "Canyon", "role" to "jungle"),
                    ),
                ),
                "red" to mapOf("teamId" to "356", "bans" to listOf("Qiyana"), "picks" to emptyList<Any>()),
            ),
        )!!
        assertEquals("16.20", draft.patch)
        assertEquals(false, draft.complete)
        // Bans nous (amb icona) i antics (només el nom).
        assertEquals(listOf(DraftBan("Nocturne", "https://x/Nocturne.png"), DraftBan("Orianna")), draft.blue.bans)
        assertEquals(DraftPick("Lee Sin", "Canyon", "jungle", "https://x/LeeSin.png"), draft.blue.picks.single())
        assertEquals("JGL", draft.blue.picks.single().roleLabel)
        assertEquals("", DraftPick("Ahri", "").roleLabel)
        assertEquals(emptyList<DraftPick>(), draft.red.picks)
        assertEquals(null, FirestoreParsers.draft(mapOf("patch" to "16.20")))
        assertEquals(EventType.DRAFT, EventType.from("draft", "Draft complete! (patch 16.20)"))
    }

    @Test
    fun unknownStateDefaultsToScheduled() {
        assertEquals(MatchState.LIVE, MatchState.from("live"))
        assertEquals(MatchState.SCHEDULED, MatchState.from("whatever"))
    }

    @Test
    fun legacyGoldWithKSuffixIsParsed() {
        assertEquals(48600, FirestoreParsers.parseGold("48.6k"))
        assertEquals(59200, FirestoreParsers.parseGold(" 59.2K "))
        assertEquals(48600, FirestoreParsers.parseGold("48.6"))
        assertEquals(48600, FirestoreParsers.parseGold("48600"))
        assertEquals(0, FirestoreParsers.parseGold(null))
        assertEquals(0, FirestoreParsers.parseGold("abc"))
    }

    @Test
    fun goldBarMatchesEachTeamsGold() {
        assertEquals(48600f / (48600 + 59200), com.leagueoftext.app.ui.match.blueGoldFraction(48600, 59200), 0.0001f)
        assertEquals(0.5f, com.leagueoftext.app.ui.match.blueGoldFraction(0, 0), 0f)
    }

    @Test
    fun initials() {
        assertEquals("BG", Formatters.initials("Bilibili Gaming"))
        assertEquals("?", Formatters.initials(""))
    }
}
