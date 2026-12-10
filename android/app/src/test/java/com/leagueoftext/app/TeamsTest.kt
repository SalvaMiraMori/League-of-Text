package com.leagueoftext.app

import com.leagueoftext.app.data.CompetitionRef
import com.leagueoftext.app.data.FirestoreParsers
import com.leagueoftext.app.data.Match
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.Region
import com.leagueoftext.app.data.Team
import com.leagueoftext.app.data.TeamParsers
import com.leagueoftext.app.data.TeamProfile
import com.leagueoftext.app.data.fallbackProfile
import com.leagueoftext.app.data.followedTeams
import com.leagueoftext.app.data.groupByRegion
import com.leagueoftext.app.data.parseHexColor
import com.leagueoftext.app.data.regionsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Pestanya Equips (punt 12): lectura de `Teams/{id}`, agrupació per regió i colors. */
class TeamsTest {

    private val genDoc = mapOf(
        "id" to "47558",
        "code" to "GEN",
        "name" to "Gen.G Esports",
        "image" to "http://cdn/gen.png",
        "color" to "#b69419",
        "colorSecondary" to "#3151b7",
        "region" to mapOf("id" to "lck", "name" to "LCK"),
        "record" to mapOf("matches" to 8L, "matchWins" to 6L, "games" to 25L, "wins" to 17L),
        "roster" to listOf(
            mapOf(
                "playerId" to "21335", "name" to "Kiin", "role" to "top", "games" to 20L, "wins" to 14L, "current" to true,
                "champions" to listOf(mapOf("champion" to "Olaf", "image" to "https://dd/Olaf.png", "games" to 4L)),
            ),
            mapOf("playerId" to "9", "name" to "Sub", "role" to "support", "games" to 1L, "wins" to 0L, "current" to false),
        ),
        "rosterCompetition" to mapOf("id" to "worlds-2026", "name" to "Worlds 2026"),
        "competitions" to listOf(mapOf("id" to "worlds-2026", "name" to "Worlds 2026"), mapOf("id" to "", "name" to "x")),
        "live" to true,
        "lastMatchTime" to "2026-11-14T19:00:00Z",
        "nextMatchTime" to null,
        "aliases" to listOf("100205573495116443", ""),
    )

    private fun profile(id: String, code: String, region: Region) =
        TeamProfile(team = Team(id, code, "$code Esports", ""), region = region)

    @Test
    fun parsesTeamDocument() {
        val profile = TeamParsers.profile("47558", genDoc)!!
        assertEquals("GEN", profile.team.code)
        assertEquals("https://cdn/gen.png", profile.team.image)
        assertEquals(Region.LCK, profile.region)
        assertEquals(6, profile.record.matchWins)
        assertEquals(2, profile.record.matchLosses)
        assertEquals(8, profile.record.losses)
        assertEquals(listOf("Kiin", "Sub"), profile.roster.map { it.name })
        assertEquals("TOP", profile.roster[0].roleLabel)
        assertTrue(profile.roster[0].current)
        assertFalse(profile.roster[1].current)
        assertEquals("Olaf", profile.roster[0].champions.single().champion)
        assertEquals(CompetitionRef("worlds-2026", "Worlds 2026"), profile.rosterCompetition)
        assertEquals(listOf("worlds-2026"), profile.competitions.map { it.id }) // sense els que no tenen id
        assertTrue(profile.live)
        assertEquals(Instant.parse("2026-11-14T19:00:00Z"), profile.lastMatchTime)
        assertNull(profile.nextMatchTime)
        assertEquals(0xFFB69419L, profile.colorArgb)
        assertEquals(0xFF3151B7L, profile.colorSecondaryArgb)
        assertEquals(listOf("47558", "100205573495116443"), profile.ids)
        assertTrue(profile.hasId("100205573495116443"))
        assertFalse(profile.hasId("356"))
    }

    @Test
    fun parsesMinimalDocumentWithDefaults() {
        val profile = TeamParsers.profile("1", mapOf("code" to "T1", "name" to "T1"))!!
        assertEquals("1", profile.id) // l'id del document si el camp no hi és
        assertEquals(Region.OTHER, profile.region)
        assertTrue(profile.roster.isEmpty())
        assertNull(profile.colorArgb)
        // Un equip «TBD» no és cap equip.
        assertNull(TeamParsers.profile("x", mapOf("code" to "TBD", "name" to "TBD")))
    }

    @Test
    fun unknownRegionIsOther() {
        assertEquals(Region.OTHER, Region.from("lta"))
        assertEquals(Region.OTHER, Region.from(null))
        assertEquals(Region.CBLOL, Region.from("cblol"))
    }

    @Test
    fun groupsTeamsByRegionInOrder() {
        val teams = listOf(
            profile("1", "T1", Region.LCK),
            profile("2", "G2", Region.LEC),
            profile("3", "GEN", Region.LCK),
            profile("4", "XYZ", Region.OTHER),
            profile("5", "BLG", Region.LPL),
        )
        val groups = groupByRegion(teams)
        assertEquals(listOf(Region.LCK, Region.LPL, Region.LEC, Region.OTHER), groups.map { it.region })
        assertEquals(listOf("GEN", "T1"), groups[0].teams.map { it.team.code }) // alfabètic
        assertEquals(listOf(Region.LCK, Region.LPL, Region.LEC, Region.OTHER), regionsOf(teams))

        val lec = groupByRegion(teams, Region.LEC)
        assertEquals(listOf("G2"), lec.single().teams.map { it.team.code })
        assertTrue(groupByRegion(teams, Region.CBLOL).isEmpty())
    }

    @Test
    fun parsesHexColors() {
        assertEquals(0xFFDA1E28L, parseHexColor("#da1e28"))
        assertEquals(0xFFDA1E28L, parseHexColor("DA1E28"))
        assertEquals(0x80DA1E28L, parseHexColor("#80da1e28"))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("red"))
        assertNull(parseHexColor(""))
        assertNull(parseHexColor(null))
    }

    @Test
    fun fallbackProfileUsesLatestMatch() {
        fun match(id: String, start: String, state: MatchState, code: String) = Match(
            id = id, state = state, startTime = Instant.parse(start), bestOf = 1, blockName = "", league = null,
            teams = listOf(Team("47558", code, "$code Esports", ""), Team("356", "BLG", "BLG", "")),
            score = emptyMap(), winnerId = null,
        )
        val matches = listOf(
            match("1", "2026-11-14T19:00:00Z", MatchState.COMPLETED, "GEN.G"),
            match("2", "2026-10-14T19:00:00Z", MatchState.COMPLETED, "GEN"),
        )
        val profile = fallbackProfile("47558", matches)!!
        assertEquals("GEN.G", profile.team.code)
        assertEquals(Region.OTHER, profile.region)
        assertFalse(profile.live)
        assertNull(fallbackProfile("nobody", matches))
        assertNull(fallbackProfile("47558", emptyList()))
    }

    @Test
    fun parsesHeadToHead() {
        val h2h = FirestoreParsers.headToHead(mapOf("matches" to 3L, "wins" to mapOf("47558" to 2L, "356" to 1L)))
        assertEquals(3, h2h.matches)
        assertEquals(2, h2h.wins(Team("47558", "GEN", "Gen.G", "")))
        assertEquals(1, h2h.wins(Team("356", "BLG", "BLG", "")))
        assertEquals(0, h2h.wins(Team("1", "T1", "T1", "")))
        assertEquals(0, FirestoreParsers.headToHead(emptyMap<String, Any>()).matches)
    }

    @Test
    fun followedTeamsUseProfileWithoutCompetition() {
        val gen = profile("47558", "GEN", Region.LCK)
        val teams = followedTeams(setOf("47558", "zzz"), emptyList(), listOf(gen))
        assertEquals(listOf("GEN", null), teams.map { it.team?.code })
        assertEquals(gen, teams[0].profile)
        assertNull(teams[0].competition)
        // Seguit amb l'id antic (àlies): troba la mateixa pàgina.
        val merged = gen.copy(aliases = listOf("old-gen"))
        assertEquals(merged, followedTeams(setOf("old-gen"), emptyList(), listOf(merged)).single().profile)
    }
}
