package com.leagueoftext.app

import com.leagueoftext.app.data.BracketSection
import com.leagueoftext.app.data.CompetitionParsers
import com.leagueoftext.app.data.CompetitionState
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.PhaseFormat
import com.leagueoftext.app.data.PhaseState
import com.leagueoftext.app.data.StandingStatus
import com.leagueoftext.app.data.SubscriptionRepository
import com.leagueoftext.app.data.TeamMetric
import com.leagueoftext.app.data.TeamSort
import com.leagueoftext.app.data.Match
import com.leagueoftext.app.data.Team
import com.leagueoftext.app.data.followedTeams
import com.leagueoftext.app.data.isFollowedMatch
import com.leagueoftext.app.data.teamRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CompetitionsTest {

    private fun team(id: String, code: String = id.uppercase()) = mapOf("id" to id, "code" to code, "name" to code, "image" to "")

    private val competitionDoc = mapOf(
        "id" to "worlds-2026",
        "name" to "Worlds 2026",
        "league" to mapOf("name" to "Worlds", "slug" to "worlds", "image" to "http://x/worlds.png"),
        "startTime" to "2026-10-15T18:00:00Z",
        "endTime" to "2026-11-14T19:00:00Z",
        "state" to "ongoing",
        "live" to true,
        "liveMatches" to 1L,
        "matches" to 46L,
        "completedMatches" to 40L,
        "currentPhaseId" to "831633",
        "teams" to listOf(team("a"), team("b")),
        "phases" to listOf(
            mapOf(
                "id" to "831633", "name" to "Swiss", "format" to "swiss", "state" to "live",
                "matches" to 33L, "completedMatches" to 30L,
                "standings" to listOf(
                    team("a") + mapOf("rank" to 1L, "matchWins" to 3L, "matchLosses" to 0L, "gameWins" to 3L, "gameLosses" to 0L, "status" to "qualified"),
                    team("b") + mapOf("rank" to 2L, "matchWins" to 0L, "matchLosses" to 3L, "gameWins" to 1L, "gameLosses" to 6L, "status" to "eliminated"),
                ),
                "rounds" to emptyList<Any>(),
            ),
            mapOf(
                "id" to "831635", "name" to "Knockouts", "format" to "bracket", "state" to "upcoming",
                "rounds" to listOf(
                    mapOf(
                        "name" to "final",
                        "matches" to listOf(
                            mapOf(
                                "matchId" to "3012986", "state" to "scheduled", "bestOf" to 5L,
                                "teams" to listOf(team("a") + mapOf("wins" to 0L), mapOf("id" to "", "code" to "TBD", "name" to "TBD")),
                            ),
                        ),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun parsesCompetitionPhasesAndStandings() {
        val competition = CompetitionParsers.competition("worlds-2026", competitionDoc)
        assertEquals("Worlds 2026", competition.name)
        assertEquals("https://x/worlds.png", competition.league?.image)
        assertEquals(CompetitionState.ONGOING, competition.state)
        assertTrue(competition.isActive)
        assertEquals("Swiss", competition.currentPhase?.name)

        val swiss = competition.phases[0]
        assertEquals(PhaseFormat.SWISS, swiss.format)
        assertEquals(PhaseState.LIVE, swiss.state)
        assertEquals(listOf("3-0", "0-3"), swiss.standings.map { it.record })
        assertEquals(StandingStatus.QUALIFIED, swiss.standings[0].status)
        assertEquals(-5, swiss.standings[1].gameDiff)

        val final = competition.phases[1].rounds.single().matches.single()
        assertEquals(PhaseFormat.BRACKET, competition.phases[1].format)
        assertEquals(MatchState.SCHEDULED, final.state)
        assertEquals("A", final.top.team.code)
        assertTrue(final.bottom.team.isTbd)
    }

    @Test
    fun parsesDoubleEliminationRounds() {
        val phase = CompetitionParsers.phase(
            mapOf(
                "id" to "831631", "name" to "Play-Ins", "format" to "double_elimination", "state" to "completed",
                "rounds" to listOf(
                    mapOf("name" to "upper_1", "section" to "upper", "column" to 1L, "matches" to emptyList<Any>()),
                    mapOf("name" to "lower_1", "section" to "lower", "column" to 1L, "matches" to emptyList<Any>()),
                    mapOf("name" to "final", "section" to "final", "column" to 3L, "matches" to emptyList<Any>()),
                ),
            ),
        )
        assertEquals(PhaseFormat.DOUBLE_ELIMINATION, phase.format)
        assertTrue(phase.format.isBracket)
        assertEquals(listOf(BracketSection.UPPER, BracketSection.LOWER, BracketSection.FINAL), phase.rounds.map { it.section })
        assertEquals(listOf(1, 1, 3), phase.rounds.map { it.column })
        val swiss = CompetitionParsers.phase(
            mapOf("format" to "swiss", "rounds" to listOf(mapOf("name" to "1-0", "section" to "swiss", "column" to 2L))),
        ).rounds.single()
        assertEquals(BracketSection.SWISS, swiss.section)
        assertEquals("1-0" to 2, swiss.name to swiss.column)
        // Un format desconegut (app antiga, backend nou o al revés) es mostra com a taula.
        assertEquals(PhaseFormat.GROUPS, CompetitionParsers.phase(mapOf("format" to "nou")).format)
    }

    @Test
    fun currentPhaseFallsBackToTheLastOne() {
        val competition = CompetitionParsers.competition("x", competitionDoc + mapOf("currentPhaseId" to "missing"))
        assertEquals("Knockouts", competition.currentPhase?.name)
        assertNull(competition.phase("missing"))
    }

    private fun stats(id: String, games: Int, winRate: Double, deaths: Double, firstBlood: Map<String, Any>? = null) =
        CompetitionParsers.teamStats(
            team(id) + mapOf("games" to games.toLong(), "wins" to (games * winRate).toLong(), "winRate" to winRate, "deathsPerGame" to deaths) +
                (firstBlood?.let { mapOf("firstBlood" to it) } ?: emptyMap()),
        )

    @Test
    fun teamTableIsAlphabeticalByDefaultAndSortsByColumn() {
        val stats = listOf(stats("b", 6, 0.83, 8.0), stats("a", 4, 0.5, 12.0), stats("d", 2, 0.5, 15.0))
        val teams = listOf("d", "c", "b", "a").map { CompetitionParsers.team(team(it)) }
        val rows = teamRows(teams, stats)
        fun codes(sort: TeamSort) = sort.apply(rows).map { it.team.code }

        // Per defecte, alfabètic, també l'equip que encara no ha jugat (C).
        assertEquals(listOf("A", "B", "C", "D"), codes(TeamSort()))
        // Victòries: de més a menys (empat d'A i D per ordre alfabètic); C, sense partides, al final.
        val byWinRate = TeamSort().toggle(TeamMetric.WIN_RATE)
        assertEquals(listOf("B", "A", "D", "C"), codes(byWinRate))
        // Tornant a tocar la mateixa columna, al revés (C continua al final).
        assertEquals(listOf("A", "D", "B", "C"), codes(byWinRate.toggle(TeamMetric.WIN_RATE)))
        // Les morts: en triar-les, de menys a més.
        assertEquals(listOf("B", "A", "D", "C"), codes(TeamSort().toggle(TeamMetric.DEATHS)))
        // «Equip» torna a l'ordre alfabètic.
        assertNull(byWinRate.toggle(null).metric)
    }

    @Test
    fun firstRatesAreOptional() {
        val known = stats("a", 4, 0.5, 10.0, mapOf("count" to 3L, "games" to 4L, "rate" to 0.75))
        assertTrue(known.firstBlood.known)
        assertEquals(0.75, TeamMetric.FIRST_BLOOD.value(known), 1e-9)
        assertFalse(stats("b", 4, 0.5, 10.0).firstBlood.known)
        // Percentatge de barons: 2 dels 3 de les seves partides.
        val barons = CompetitionParsers.teamStats(team("c") + mapOf("games" to 3L, "baronShare" to mapOf("count" to 2L, "total" to 3L, "rate" to 0.667)))
        assertEquals(0.667, TeamMetric.BARON_SHARE.value(barons), 1e-9)
        assertFalse(TeamMetric.BARON_SHARE.firsts)
        assertFalse(stats("d", 4, 0.5, 10.0).baronShare.known)
    }

    @Test
    fun followedTeamsOpenInTheMostRelevantCompetition() {
        val old = CompetitionParsers.competition("worlds-2025", competitionDoc + mapOf("id" to "worlds-2025", "state" to "completed", "live" to false, "endTime" to "2025-11-09T00:00:00Z"))
        val current = CompetitionParsers.competition("worlds-2026", competitionDoc)
        val teams = followedTeams(setOf("a", "zzz"), listOf(old, current))
        assertEquals(listOf("A", null), teams.map { it.team?.code })
        // La que té partits en directe abans que una d'acabada.
        assertEquals("worlds-2026", teams[0].competition?.id)
        // Un equip que no surt a cap competició: al final, sense competició.
        assertNull(teams[1].competition)
    }

    @Test
    fun followingShowsMatchesOfFollowedTeamsAndCompetitions() {
        fun match(id: String, competition: String, vararg teams: String) = Match(
            id = id, state = MatchState.SCHEDULED, startTime = Instant.EPOCH, bestOf = 1, blockName = "", league = null,
            teams = teams.map { CompetitionParsers.team(team(it)) }, score = emptyMap(), winnerId = null, competitionId = competition,
        )
        val direct = match("1", "lck-2027", "t1", "gen")
        val byTeam = match("2", "lec-2027", "g2", "fnc")
        val byCompetition = match("3", "worlds-2026", "blg", "tes")
        val other = match("4", "lcs-2027", "c9", "tl")
        val tbd = Match("5", MatchState.SCHEDULED, Instant.EPOCH, 1, "", null, listOf(Team.TBD, Team.TBD), emptyMap(), null)
        val shown = listOf(direct, byTeam, byCompetition, other, tbd)
            .filter { isFollowedMatch(it, matchIds = setOf("1"), teamIds = setOf("g2", ""), competitionIds = setOf("worlds-2026", "")) }
        assertEquals(listOf("1", "2", "3"), shown.map { it.id })
    }

    @Test
    fun topicNamesMatchTheBackend() {
        assertEquals("team-47351", SubscriptionRepository.teamTopic("47351"))
        assertEquals("competition-worlds-2026", SubscriptionRepository.competitionTopic("worlds-2026"))
        assertEquals("competition-a_b", SubscriptionRepository.competitionTopic("a b"))
    }
}
