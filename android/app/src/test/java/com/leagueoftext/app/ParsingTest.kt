package com.leagueoftext.app

import com.leagueoftext.app.data.DraftBan
import com.leagueoftext.app.data.DraftPick
import com.leagueoftext.app.data.EventType
import com.leagueoftext.app.data.FirestoreParsers
import com.leagueoftext.app.data.GameMap
import com.leagueoftext.app.data.MapBounds
import com.leagueoftext.app.data.MapMonster
import com.leagueoftext.app.data.StructureType
import com.leagueoftext.app.data.ddragonVersion
import com.leagueoftext.app.data.structureLane
import com.leagueoftext.app.data.GameEvent
import com.leagueoftext.app.data.GameStats
import com.leagueoftext.app.data.EventSide
import com.leagueoftext.app.data.GoldMarker
import com.leagueoftext.app.data.GoldPoint
import com.leagueoftext.app.data.goldCurve
import com.leagueoftext.app.data.goldDiffAt
import com.leagueoftext.app.data.goldDiffLabel
import com.leagueoftext.app.data.goldMarkers
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.LineupSlot
import com.leagueoftext.app.data.PlayerItem
import com.leagueoftext.app.data.PlayerStats
import com.leagueoftext.app.data.TeamStats
import com.leagueoftext.app.data.lineup
import com.leagueoftext.app.data.dragonKindFromText
import com.leagueoftext.app.data.powerPlayLabel
import com.leagueoftext.app.ui.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun playersAreParsedByPosition() {
        // Com arriba de Firestore: els números poden ser Long o Double i les claus de mapa, text.
        val players = FirestoreParsers.players(
            mapOf(
                "blue" to listOf(
                    mapOf(
                        "player" to "Kiin", "champion" to "Olaf", "image" to "https://x/Olaf.png", "role" to "top",
                        "kills" to 2L, "deaths" to 1L, "assists" to 13L, "level" to 18L, "gold" to 14620L,
                        "netWorth" to 14000L, "kda" to 15.0, "killParticipation" to 78.9, "visionScore" to 42.6,
                        "cs" to 245L,
                        "alive" to false, "health" to 0L, "maxHealth" to 4120L,
                        "items" to listOf(mapOf("name" to "Stridebreaker", "image" to "https://x/6631.png"), mapOf("name" to "Steel Sigil")),
                        "multikills" to mapOf("2" to 2L, "3" to 0L),
                    ),
                ),
                "red" to listOf(mapOf("player" to "Bin", "champion" to "K'Sante")),
            ),
        )!!
        val kiin = players.blue.single()
        assertEquals("TOP", kiin.roleLabel)
        assertEquals("2/1/13", kiin.kdaLabel)
        assertEquals(18, kiin.level)
        assertEquals(245, kiin.cs)
        assertEquals(false, kiin.alive)
        assertEquals(listOf(PlayerItem("Stridebreaker", "https://x/6631.png"), PlayerItem("Steel Sigil")), kiin.items)
        assertEquals(mapOf(2 to 2), kiin.multikills)
        // Valors per defecte si falten camps.
        val bin = players.red.single()
        assertEquals(1, bin.level)
        assertEquals(true, bin.alive)
        assertEquals(listOf(kiin to bin), players.matchups)
        assertNull(FirestoreParsers.players(mapOf("blue" to emptyList<Any>())))
    }

    @Test
    fun lineupJoinsDraftAndPlayers() {
        val picks = listOf(DraftPick("Olaf", "Kiin", "top", "o.png"), DraftPick("Lee Sin", "", "", "l.png"))
        // Draft en curs i sense jugadors: els picks i buits fins a 5.
        val drafting = lineup(picks, emptyList(), slots = 5)
        assertEquals(LineupSlot("Olaf", "o.png", "top", "Kiin"), drafting[0])
        assertEquals(LineupSlot.EMPTY, drafting[4])
        // El joc encara no ha carregat (jugadors sense campió): es manté el draft.
        assertEquals(drafting, lineup(picks, listOf(PlayerStats("Kiin", ""), PlayerStats("Canyon", "")), slots = 5))
        // Amb els jugadors carregats, les seves dades i estadístiques.
        val kiin = PlayerStats("Kiin", "Olaf", "o.png", "top", kills = 2)
        val loaded = lineup(picks, listOf(kiin), slots = 5)
        assertEquals(kiin, loaded[0].stats)
        assertEquals("TOP", loaded[0].roleLabel)
        // Notificacions: només jugadors, sense buits.
        assertEquals(1, lineup(emptyList(), listOf(kiin)).size)
    }

    @Test
    fun draftAndGameStartHaveNoSummary() {
        val stats = GameStats(TeamStats(), TeamStats())
        fun event(type: EventType, time: String, withStats: Boolean = true) =
            GameEvent("1", 1, type, "", time, null, "GEN", "BLG", if (withStats) stats else null)
        assertFalse(event(EventType.DRAFT, "00:00").hasSummary)
        assertFalse(event(EventType.GAME_START, "00:00").hasSummary)
        // Inici tardà: «… is already in progress (25:00).» porta les estadístiques d'aquell moment.
        assertTrue(event(EventType.GAME_START, "25:00").hasSummary)
        assertTrue(event(EventType.KILL, "07:00").hasSummary)
        assertFalse(event(EventType.KILL, "07:00", withStats = false).hasSummary)
    }

    // ------------------------------------------------------------------ gràfic d'or

    private fun stats(blueGold: Int, redGold: Int) = GameStats(TeamStats(gold = blueGold), TeamStats(gold = redGold))

    private val timeline = listOf(
        GoldPoint(0, 2500, 2500),
        GoldPoint(60, 2700, 2600),
        GoldPoint(120, 3200, 3400),
        GoldPoint(180, 4000, 4300),
    )

    @Test
    fun goldCurveEndsWithTheCurrentGold() {
        // Notificació a 02:15: els punts fins aquell moment i l'or de la notificació.
        val curve = goldCurve(timeline, 135, stats(3300, 3600))
        assertEquals(listOf(0, 60, 120, 135), curve.map { it.seconds })
        assertEquals(-300, curve.last().diff)
        // Si l'últim punt és del mateix segon, se substitueix.
        assertEquals(listOf(0, 60), goldCurve(timeline, 60, stats(2800, 2600)).map { it.seconds })
        assertEquals(200, goldCurve(timeline, 60, stats(2800, 2600)).last().diff)
    }

    @Test
    fun goldCurveWithoutTimelineHasASinglePoint() {
        // Partits importats o notificacions antigues: no hi ha prou punts per dibuixar el gràfic.
        assertEquals(1, goldCurve(emptyList(), 1500, stats(40000, 38000)).size)
        assertEquals(timeline, goldCurve(timeline, 180, null))
    }

    @Test
    fun goldDiffIsInterpolatedBetweenPoints() {
        // Diferències: 0, +100, -200, -300.
        assertEquals(0, goldDiffAt(timeline, 0))
        assertEquals(50, goldDiffAt(timeline, 30))
        assertEquals(-50, goldDiffAt(timeline, 90))
        assertEquals(-300, goldDiffAt(timeline, 500))
        assertNull(goldDiffAt(emptyList(), 60))
    }

    @Test
    fun goldDiffLabels() {
        assertEquals("850", goldDiffLabel(-850))
        assertEquals("2.3k", goldDiffLabel(2340))
        assertEquals("3k", goldDiffLabel(2960))
        assertEquals("9.9k", goldDiffLabel(9949))
        assertEquals("10k", goldDiffLabel(9950))
        assertEquals("12k", goldDiffLabel(12400))
    }

    @Test
    fun goldMarkersComeFromObjectivesUntilTheNotification() {
        fun event(order: Int, seconds: Int, type: EventType, side: EventSide?) = GameEvent(
            id = "$order", order = order, type = type, text = "", playingTime = Formatters.clock(seconds),
            side = side, blueTeam = "T1", redTeam = "GEN", stats = null, playingSeconds = seconds,
        )
        val events = listOf(
            event(5, 900, EventType.BARON, EventSide.RED),
            event(4, 600, EventType.TOWER, EventSide.RED),
            event(3, 600, EventType.FIRST_TOWER, EventSide.BLUE),
            event(2, 400, EventType.KILL, EventSide.BLUE),
            event(1, 300, EventType.DRAGON, EventSide.BLUE),
            event(0, 0, EventType.GAME_START, null),
        )
        assertEquals(
            listOf(
                GoldMarker(300, EventSide.BLUE, EventType.DRAGON),
                GoldMarker(400, EventSide.BLUE, EventType.KILL),
                GoldMarker(600, EventSide.BLUE, EventType.TOWER),
            ),
            goldMarkers(events, until = events[2]),
        )
        // Tot menys l'inici de la partida (no té costat).
        assertEquals(5, goldMarkers(events).size)
    }

    @Test
    fun parsesTheGoldTimeline() {
        val parsed = FirestoreParsers.goldTimeline(
            listOf(mapOf("seconds" to 60L, "blue" to 2700L, "red" to 2600L), mapOf("seconds" to 0L, "blue" to 2500L, "red" to 2500L), "x"),
        )
        assertEquals(listOf(GoldPoint(0, 2500, 2500), GoldPoint(60, 2700, 2600)), parsed)
        assertTrue(FirestoreParsers.goldTimeline(null).isEmpty())
    }

    @Test
    fun secondaryObjectivesAndBuffsAreParsed() {
        val grid = FirestoreParsers.teamStats(
            mapOf("kills" to 5L, "voidGrubs" to 3L, "plates" to 4L, "baronBuffUntil" to 1680L, "elderBuffUntil" to 2150L),
        )
        assertEquals(3, grid.voidGrubs)
        assertEquals(4, grid.plates)
        assertEquals(180, grid.baronBuffLeft(1500))
        assertEquals(0, grid.baronBuffLeft(1680))
        assertEquals(30, grid.elderBuffLeft(2120))
        // Sense GRID (o plaques desconegudes): no es mostren les files ni hi ha buff.
        val legacy = FirestoreParsers.teamStats(mapOf("kills" to 5L))
        assertNull(legacy.voidGrubs)
        assertNull(legacy.plates)
        assertEquals(0, legacy.baronBuffLeft(0))
        assertFalse(GameStats(legacy, legacy).hasPlates)
        assertTrue(GameStats(grid, legacy).hasVoidGrubs)
        assertEquals(EventType.VOIDGRUBS, EventType.from("voidgrubs", "GEN killed 2 Voidgrubs."))
        assertEquals(EventType.HERALD, EventType.from("herald", "GEN killed the Rift Herald!"))
    }

    @Test
    fun baronPowerPlay() {
        val grid = FirestoreParsers.teamStats(mapOf("baronBuffUntil" to 1680L, "baronPowerPlay" to 1874L))
        assertEquals(1874, grid.baronPowerPlay)
        assertNull(FirestoreParsers.teamStats(mapOf("baronBuffUntil" to 1680L)).baronPowerPlay)
        assertEquals("+1.9k", powerPlayLabel(1874))
        assertEquals("+370", powerPlayLabel(370))
        assertEquals("\u2212370", powerPlayLabel(-370))
        val text = "GEN's Baron power play: +2,400 gold."
        assertEquals(EventType.BARON_POWER_PLAY, EventType.from("baron_power_play", text))
        assertEquals(EventType.BARON_POWER_PLAY, EventType.from(null, text))
        assertEquals(EventType.BARON, EventType.from(null, "GEN killed Baron Nashor!"))
    }

    @Test
    fun dragonTypes() {
        val blue = FirestoreParsers.teamStats(mapOf("dragons" to 4L, "dragonTypes" to listOf("ocean", "Infernal", "cloud", "elder")))
        assertEquals(listOf("ocean", "infernal", "cloud", "elder"), blue.dragonTypes)
        assertEquals(listOf("ocean", "infernal", "cloud"), blue.elementalDragons)
        assertTrue(GameStats(blue, blue).hasDragonTypes)
        // Ànima: el quart drac elemental (l'Elder no compta).
        assertNull(blue.soulType)
        assertEquals("cloud", blue.copy(dragonTypes = listOf("ocean", "infernal", "cloud", "elder", "cloud")).soulType)
        // Notificacions antigues sense dragonTypes: només el número.
        val legacy = FirestoreParsers.teamStats(mapOf("dragons" to 2L))
        assertNull(legacy.dragonTypes)
        assertFalse(GameStats(legacy, legacy).hasDragonTypes)
    }

    @Test
    fun soulPointEventsAndDragonKindFromText() {
        assertEquals(EventType.SOUL_POINT, EventType.from("soul_point", "GEN reached soul point (cloud soul)."))
        assertEquals(EventType.SOUL_POINT, EventType.from(null, "GEN reached soul point (cloud soul)."))
        assertEquals(EventType.SOUL, EventType.from(null, "GEN got the cloud soul!"))
        assertEquals("ocean", dragonKindFromText("GEN killed an ocean dragon."))
        assertEquals("infernal", dragonKindFromText("GEN killed a Infernal dragon."))
        assertEquals("cloud", dragonKindFromText("GEN got the cloud soul!"))
        assertEquals("hextech", dragonKindFromText("GEN reached soul point (hextech soul)."))
        assertNull(dragonKindFromText("GEN killed the Elder Dragon!"))
    }

    @Test
    fun gameMapIsParsedWithDefaultsAndPlayerIds() {
        val map = FirestoreParsers.gameMap(
            mapOf(
                "bounds" to mapOf("minX" to 0, "minY" to -300, "maxX" to 15000, "maxY" to 14700),
                "structures" to listOf(
                    mapOf("id" to "red-inhibitor-mid", "type" to "inhibitor", "side" to "red", "x" to 11593, "y" to 11669,
                        "destroyed" to true, "health" to 0, "maxHealth" to 3300, "respawnIn" to 280),
                    mapOf("id" to "blue-nexus", "type" to "nexus", "side" to "blue", "x" to 1572, "y" to 1678,
                        "destroyed" to false, "health" to 5500, "maxHealth" to 5500),
                ),
                "monsters" to listOf(mapOf("id" to "baron", "x" to 5007, "y" to 10471, "alive" to false, "respawnIn" to 299)),
                "players" to listOf(
                    mapOf("playerId" to "21335", "side" to "blue", "x" to 12477, "y" to 13082, "alive" to false, "respawnIn" to 61),
                    mapOf("playerId" to "x", "side" to "?", "x" to 1, "y" to 1),  // sense costat: s'ignora
                ),
            ),
        )!!
        assertEquals(MapBounds(0f, -300f, 15000f, 14700f), map.bounds)
        assertEquals(StructureType.INHIBITOR, map.structures[0].type)
        assertEquals(EventSide.RED, map.structures[0].side)
        assertTrue(map.structures[0].destroyed)
        assertEquals(280, map.structures[0].respawnIn)
        assertEquals(StructureType.NEXUS, map.structures[1].type)
        assertEquals(299, map.monsters.single().respawnIn)
        assertEquals(1, map.players.size)
        assertEquals("21335", map.players[0].playerId)
        assertFalse(map.players[0].alive)
        assertEquals(61, map.players[0].respawnIn)

        // Sense límits (o impossibles), els de la Clau de la Invocadora; sense res, cap mapa.
        val noBounds = FirestoreParsers.gameMap(mapOf("monsters" to listOf(mapOf("id" to "baron", "x" to 1, "y" to 1))))!!
        assertEquals(MapBounds.SUMMONERS_RIFT, noBounds.bounds)
        assertNull(FirestoreParsers.gameMap(mapOf("structures" to emptyList<Any>())))

        val players = FirestoreParsers.players(
            mapOf("blue" to listOf(mapOf("playerId" to "21335", "player" to "Kiin", "champion" to "Aurora",
                "alive" to false, "respawnIn" to 61))),
        )!!
        assertEquals("21335", players.blue.single().playerId)
        assertEquals(61, players.blue.single().respawnIn)
    }

    @Test
    fun mapFractionPutsTheBlueBaseBottomLeft() {
        val bounds = MapBounds.SUMMONERS_RIFT
        val (bx, by) = bounds.fraction(1572, 1678)  // nexe blau
        assertEquals(0.105f, bx, 0.01f)
        assertEquals(0.868f, by, 0.01f)
        val (rx, ry) = bounds.fraction(13243, 13235)  // nexe vermell
        assertEquals(0.883f, rx, 0.01f)
        assertEquals(0.098f, ry, 0.01f)
        assertEquals(Pair(0f, 1f), bounds.fraction(-500, -900))  // fora del mapa: a la vora
    }

    private fun monsters(vararg list: MapMonster) = GameMap(MapBounds.SUMMONERS_RIFT, emptyList(), list.toList(), emptyList())

    @Test
    fun visibleMonstersShowOnePerPit() {
        // Principi de partida: larves al fossat del baró i el drac viu.
        val early = monsters(
            MapMonster("voidGrub1", 4750, 10000, alive = true),
            MapMonster("voidGrub2", 4900, 10000, alive = true),
            MapMonster("riftHerald", 4728, 9300, alive = false),
            MapMonster("baron", 5007, 10471, alive = false),
            MapMonster("oceanDrake", 9866, 4414, alive = true),
            MapMonster("cloudDrake", 9866, 4414, alive = false),
            MapMonster("riftScuttlerTop", 4400, 9600, alive = true),
            MapMonster("riftScuttlerBot", 10500, 5170, alive = false),
            MapMonster("thornboundAtakhan", 0, 0, alive = false),
        )
        assertEquals(listOf("voidGrub1", "oceanDrake", "riftScuttlerTop"), early.visibleMonsters().map { it.id })
        assertEquals(2, early.voidGrubsAlive)
        assertEquals("ocean", early.visibleMonsters()[1].dragonType)

        // Més tard: baró i drac morts; surten amb el compte enrere (el pròxim drac, el que té el rellotge en marxa).
        val late = monsters(
            MapMonster("baron", 5007, 10471, alive = false, respawnIn = 243),
            MapMonster("riftHerald", 4728, 9300, alive = false),
            MapMonster("mountainDrake", 9866, 4414, alive = false),
            MapMonster("elderDragon", 9866, 4414, alive = false, respawnIn = 177),
        )
        assertEquals(listOf("baron" to 243, "elderDragon" to 177), late.visibleMonsters().map { it.id to it.respawnIn })

        // Cap monstre viu ni que hagi de tornar: res.
        assertTrue(monsters(MapMonster("riftHerald", 1, 1, alive = false)).visibleMonsters().isEmpty())
    }

    @Test
    fun structureLaneAndDataDragonVersion() {
        assertEquals("top", structureLane("blue-turret-top-1"))
        assertEquals("mid", structureLane("red-inhibitor-mid"))
        assertNull(structureLane("blue-turret-base-1"))
        assertNull(structureLane("red-nexus"))
        assertEquals("16.20.1", ddragonVersion("https://ddragon.leagueoflegends.com/cdn/16.20.1/img/champion/Ahri.png"))
        assertNull(ddragonVersion(""))
    }
}
