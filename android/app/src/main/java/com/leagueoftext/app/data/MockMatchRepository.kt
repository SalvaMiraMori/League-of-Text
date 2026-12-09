package com.leagueoftext.app.data

import android.os.SystemClock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Partits inventats per a les pestanyes **Pròxims** i **En directe** (captures, vídeos de
 * demostració, proves de la interfície sense backend). S'activa amb `leagueoftext.mockData=true`
 * a `gradle.properties` i només a les compilacions de debug.
 *
 * - Les hores són relatives al moment d'obrir l'app, de manera que sempre hi ha partits a punt
 *   de començar i partits en directe.
 * - Les partides en directe avancen: el rellotge corre i hi van apareixent esdeveniments nous
 *   (kills, dracs, torres, baró...), generats de manera determinista per a cada partida.
 * - **Resultats** i qualsevol partit que no sigui mock es llegeixen de [fallback] (Firestore), i
 *   d'aquelles dades reals s'agafen els logotips dels equips i les lligues amb el mateix codi.
 */
class MockMatchRepository(
    private val fallback: MatchSource?,
    scope: CoroutineScope,
) : MatchSource {

    private val openedAt = SystemClock.elapsedRealtime()
    private val now = Instant.now()

    private val upcoming: List<Match> = MockData.upcoming(now)
    private val liveMatches: List<MockLiveMatch> = MockData.live(now)
    private val liveById = liveMatches.associateBy { it.match.id }
    private val upcomingById = upcoming.associateBy { it.id }

    private val logos: Flow<Logos> =
        fallback?.completed?.map { Logos.from(it.data) }?.distinctUntilChanged() ?: flowOf(Logos())

    override val scheduled: StateFlow<Feed<List<Match>>> = logos
        .map { logo -> Feed(upcoming.map(logo::apply)) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), Feed(upcoming))

    override val live: StateFlow<Feed<List<Match>>> = logos
        .map { logo -> Feed(liveMatches.map { logo.apply(it.match) }) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), Feed(liveMatches.map { it.match }))

    override val completed: StateFlow<Feed<List<Match>>> =
        fallback?.completed ?: MutableStateFlow(Feed(emptyList()))

    override suspend fun refreshLists() {
        delay(REFRESH_DELAY_MS) // Perquè l'indicador d'estirar per refrescar es vegi.
        fallback?.refreshLists()
    }

    override suspend fun refreshMatch(matchId: String, gameId: String?) {
        if (isMock(matchId)) delay(REFRESH_DELAY_MS) else fallback?.refreshMatch(matchId, gameId)
    }

    override fun match(matchId: String): Flow<Match?> {
        val mock = liveById[matchId]?.match ?: upcomingById[matchId]
        return if (mock != null) logos.map { it.apply(mock) } else fallback?.match(matchId) ?: flowOf(null)
    }

    override fun games(matchId: String): Flow<List<Game>> {
        val live = liveById[matchId]
        return when {
            live != null -> ticking { elapsed -> live.games(elapsed) }
            matchId in upcomingById -> flowOf(emptyList())
            else -> fallback?.games(matchId) ?: flowOf(emptyList())
        }
    }

    override fun events(matchId: String, gameId: String): Flow<List<GameEvent>> {
        val live = liveById[matchId]
        return when {
            live != null -> ticking { elapsed -> live.events(gameId, elapsed) }.distinctUntilChanged()
            matchId in upcomingById -> flowOf(emptyList())
            else -> fallback?.events(matchId, gameId) ?: flowOf(emptyList())
        }
    }

    private fun isMock(matchId: String) = matchId in liveById || matchId in upcomingById

    /** Torna a calcular el valor cada segon amb els segons que fa que s'ha obert l'app. */
    private fun <T> ticking(value: (elapsedSeconds: Int) -> T): Flow<T> = flow {
        while (true) {
            emit(value(((SystemClock.elapsedRealtime() - openedAt) / 1000).toInt()))
            delay(1_000)
        }
    }

    /** Logotips d'equips (per codi) i de lligues trets de dades reals. */
    private data class Logos(
        val teams: Map<String, String> = emptyMap(),
        val leagues: Map<String, String> = emptyMap(),
    ) {
        fun apply(match: Match): Match = match.copy(
            teams = match.teams.map { team -> teams[team.code.uppercase()]?.let { team.copy(image = it) } ?: team },
            league = match.league?.let { league ->
                leagues[Leagues.canonicalKey(league)]?.let { league.copy(image = it) } ?: league
            },
        )

        companion object {
            fun from(matches: List<Match>) = Logos(
                teams = matches.flatMap { it.teams }
                    .filter { it.image.isNotBlank() && !it.isTbd }
                    .associate { it.code.uppercase() to it.image },
                leagues = matches.mapNotNull { it.league }
                    .filter { it.image.isNotBlank() }
                    .associate { Leagues.canonicalKey(it) to it.image },
            )
        }
    }

    private companion object {
        const val REFRESH_DELAY_MS = 700L
    }
}

/** Partit en directe: les partides acabades són fixes i la que es juga avança amb el temps. */
private class MockLiveMatch(val match: Match, private val games: List<MockGame>) {

    fun games(elapsed: Int): List<Game> = games.map { it.toGame(elapsed) }

    fun events(gameId: String, elapsed: Int): List<GameEvent> =
        games.firstOrNull { it.id == gameId }?.events(elapsed).orEmpty()
}

private class MockGame(
    val id: String,
    private val number: Int,
    private val blue: Team,
    private val red: Team,
    /** Guanyador si la partida ja s'ha acabat; `null` si s'està jugant. */
    private val winner: Team?,
    /** Durada de la partida acabada, o temps de joc en el moment d'obrir l'app. */
    private val seconds: Int,
    private val timeline: MockTimeline,
) {
    private val finished get() = winner != null

    private fun clock(elapsed: Int) = if (finished) seconds else seconds + elapsed

    fun toGame(elapsed: Int): Game {
        val t = clock(elapsed)
        val players = mockPlayers(t, timeline.statsAt(t))
        return Game(
            id = id,
            number = number,
            state = if (finished) GameState.COMPLETED else GameState.IN_PROGRESS,
            winnerId = winner?.id,
            blueTeam = blue.code,
            redTeam = red.code,
            blueTeamId = blue.id,
            redTeamId = red.id,
            playingSeconds = t,
            paused = false,
            stats = timeline.statsAt(t),
            draft = mockDraft(),
            players = players,
            goldTimeline = timeline.goldTimeline(t),
            map = mockMap(t, timeline.statsAt(t), players),
        )
    }

    /**
     * Minimapa inventat però coherent amb la cronologia: les estructures caigudes segons les torres
     * i els inhibidors de cada equip (per ordre: exterior, interior i de l'inhibidor de cada carril),
     * els monstres segons quan s'han matat (amb el compte enrere) i els jugadors anant i venint pel
     * seu carril. Les posicions són les de la Clau de la Invocadora (unitats del joc, com GRID).
     */
    private fun mockMap(seconds: Int, stats: GameStats, players: GamePlayers): GameMap {
        val events = timeline.events.filter { it.seconds <= seconds }
        fun lastAt(vararg types: String) = events.lastOrNull { it.type in types }?.seconds
        val structures = MOCK_STRUCTURES.map { (id, x, y) ->
            val side = if (id.startsWith("blue")) EventSide.BLUE else EventSide.RED
            // Les estructures d'un equip les tira l'altre: torres i inhibidors de l'estadística del rival.
            val enemy = if (side == EventSide.BLUE) stats.red else stats.blue
            val type = when {
                id.endsWith("nexus") -> StructureType.NEXUS
                "inhibitor" in id -> StructureType.INHIBITOR
                else -> StructureType.TOWER
            }
            val color = id.substringBefore('-')
            val destroyed = when (type) {
                StructureType.TOWER -> MOCK_TOWER_ORDER.indexOf(id.removePrefix("$color-")) in 0 until enemy.towers
                StructureType.INHIBITOR -> MOCK_INHIBITOR_ORDER.indexOf(id.removePrefix("$color-")) in 0 until enemy.inhibitors
                StructureType.NEXUS -> finished && winner?.id != (if (side == EventSide.BLUE) blue.id else red.id)
            }
            val maxHealth = when (type) {
                StructureType.NEXUS -> 5500
                StructureType.INHIBITOR -> 3300
                StructureType.TOWER -> if (id.endsWith("-1") && "base" !in id) 5000 else 3600
            }
            MapStructure(id, type, side, x, y, destroyed, if (destroyed) 0 else maxHealth, maxHealth)
        }

        fun respawn(killedAt: Int?, delay: Int) = killedAt?.let { (it + delay - seconds).coerceAtLeast(0) } ?: 0
        val grubsTaken = lastAt("voidgrubs") != null
        val heraldTaken = lastAt("herald") != null
        val baronRespawn = respawn(lastAt("baron"), 360)
        val soul = lastAt("soul") != null
        val dragonRespawn = respawn(lastAt("dragon", "soul", "soul_point", "elder"), if (soul) 360 else 300)
        val nextDrake = events.filter { it.type == "dragon" }.getOrNull(2)?.let { dragonKindFromText(it.text) } ?: "infernal"
        val monsters = buildList {
            (1..3).forEach { n -> add(MapMonster("voidGrub$n", 4600 + n * 150, 10000, alive = seconds >= 300 && !grubsTaken && seconds < 840)) }
            add(MapMonster("riftHerald", 4728, 9300, alive = seconds in 840 until 1200 && !heraldTaken))
            add(MapMonster("baron", 5007, 10471, alive = seconds >= 1200 && baronRespawn == 0, respawnIn = baronRespawn))
            add(MapMonster(if (soul) "elderDragon" else "${nextDrake}Drake", 9866, 4414,
                alive = seconds >= 300 && dragonRespawn == 0, respawnIn = dragonRespawn))
            val crabCycle = (seconds - 210) % 300
            add(MapMonster("riftScuttlerTop", 4400, 9600, alive = seconds >= 210 && crabCycle < 150,
                respawnIn = if (seconds >= 210 && crabCycle >= 150) 300 - crabCycle else 0))
            add(MapMonster("riftScuttlerBot", 10500, 5170, alive = seconds >= 210 && crabCycle >= 60,
                respawnIn = if (seconds >= 210 && crabCycle < 60) 60 - crabCycle else 0))
        }

        fun lanePlayers(list: List<PlayerStats>, side: EventSide, offset: Int) = list.mapIndexed { index, player ->
            val path = MOCK_PATHS[player.role] ?: MOCK_PATHS.getValue("mid")
            // Va i ve pel carril; el vermell, en mirall (el mapa és simètric respecte a la diagonal).
            val phase = kotlin.math.sin(seconds / 45.0 + index * 1.7 + offset)
            val f = 0.5 + 0.5 * phase
            var x = path.first.first + (path.second.first - path.first.first) * f
            var y = path.first.second + (path.second.second - path.first.second) * f
            if (side == EventSide.RED) {
                val mx = MOCK_MAP_SIZE - y
                y = MOCK_MAP_SIZE - x
                x = mx
            }
            MapPlayer(player.playerId, side, x.toInt(), y.toInt(), player.alive, player.respawnIn)
        }
        return GameMap(
            bounds = MapBounds.SUMMONERS_RIFT,
            structures = structures,
            monsters = monsters,
            players = lanePlayers(players.blue, EventSide.BLUE, 0) + lanePlayers(players.red, EventSide.RED, 5),
        )
    }

    /**
     * Jugadors inventats a partir del draft i de les estadístiques de l'equip en aquell moment:
     * les kills, les morts i l'or es reparteixen per posició (sempre igual, perquè no recular entre
     * lectures), i el nivell, els objectes i la visió creixen amb el temps.
     */
    private fun mockPlayers(seconds: Int, stats: GameStats): GamePlayers {
        val draft = mockDraft()
        fun team(t: Team, picks: List<DraftPick>, own: TeamStats, enemy: TeamStats, offset: Int) =
            picks.mapIndexed { index, pick ->
                val kills = (own.kills * KILL_SHARE[index]).toInt()
                val assists = (own.kills * ASSIST_SHARE[index]).toInt()
                val level = (1 + seconds / 110 - if (pick.role == "support") 2 else 0).coerceIn(1, 18)
                val items = MOCK_ITEMS.shuffled(Random(id.hashCode() + offset + index)).take((seconds / 330).coerceAtMost(6))
                val alive = finished || (seconds / 37 + index * 7 + offset) % 11 != 0
                val maxHealth = 600 + level * 105
                PlayerStats(
                    playerId = "$id-${offset + index}",
                    player = "${t.code} ${pick.roleLabel.lowercase().replaceFirstChar { it.uppercase() }}",
                    champion = pick.champion,
                    image = pick.image,
                    role = pick.role,
                    kills = kills,
                    deaths = (enemy.kills * DEATH_SHARE[index]).toInt(),
                    assists = assists,
                    level = level,
                    gold = (own.gold * GOLD_SHARE[index]).toInt(),
                    netWorth = (own.gold * GOLD_SHARE[index] * 0.93).toInt(),
                    items = items.map { (itemId, name) -> PlayerItem(name, "$DDRAGON/img/item/$itemId.png") } +
                        PlayerItem(if (pick.role == "support") "Oracle Lens" else "Farsight Alteration",
                            "$DDRAGON/img/item/${if (pick.role == "support") 3364 else 3363}.png"),
                    kda = (kills + assists).toDouble() / maxOf(1, (enemy.kills * DEATH_SHARE[index]).toInt()),
                    killParticipation = if (own.kills > 0) (kills + assists) * 100.0 / own.kills else 0.0,
                    visionScore = seconds / 60.0 * if (pick.role == "support") 2.6 else 1.2,
                    cs = (seconds / 60.0 * CS_PER_MINUTE[index]).toInt(),
                    alive = alive,
                    respawnIn = if (alive) 0 else 12 + level * 2,
                    health = if (alive) maxHealth * (40 + (seconds + index * 13) % 60) / 100 else 0,
                    maxHealth = maxHealth,
                    multikills = if (kills >= 4) mapOf(2 to kills / 4) + (if (kills >= 7) mapOf(3 to 1) else emptyMap()) else emptyMap(),
                )
            }
        return GamePlayers(
            blue = team(blue, draft.blue.picks, stats.blue, stats.red, 0),
            red = team(red, draft.red.picks, stats.red, stats.blue, 5),
        )
    }

    /** Draft inventat però estable per a cada partida (els jugadors no surten: el mock no en té). */
    private fun mockDraft(): Draft {
        val pool = MOCK_CHAMPIONS.shuffled(Random(id.hashCode())).take(4 * Draft.SLOTS)
        // Icones de Data Dragon: als campions del mock n'hi ha prou de treure espais i apòstrofs.
        fun icon(champion: String) =
            "https://ddragon.leagueoflegends.com/cdn/16.20.1/img/champion/${champion.filter { it.isLetter() }}.png"
        fun team(t: Team, offset: Int) = DraftTeam(
            teamId = t.id,
            bans = pool.subList(offset, offset + Draft.SLOTS).map { DraftBan(it, icon(it)) },
            picks = pool.subList(offset + 2 * Draft.SLOTS, offset + 3 * Draft.SLOTS)
                .zip(listOf("top", "jungle", "mid", "bot", "support")) { champion, role ->
                    DraftPick(champion, "", role, icon(champion))
                },
        )
        return Draft(patch = "16.20", complete = true, blue = team(blue, 0), red = team(red, Draft.SLOTS))
    }

    fun events(elapsed: Int): List<GameEvent> {
        val t = clock(elapsed)
        return timeline.events
            .filter { it.seconds <= t }
            .mapIndexed { index, event ->
                GameEvent(
                    id = "$id-$index",
                    order = index,
                    type = EventType.from(event.type, event.text),
                    text = event.text,
                    playingTime = formatClock(event.seconds),
                    side = event.side,
                    blueTeam = blue.code,
                    redTeam = red.code,
                    stats = event.stats,
                    players = mockPlayers(event.seconds, event.stats),
                    playingSeconds = event.seconds,
                    map = if (event.type in listOf("draft", "game_start")) null
                    else mockMap(event.seconds, event.stats, mockPlayers(event.seconds, event.stats)),
                )
            }
            .reversed()
    }
}

private const val DDRAGON = "https://ddragon.leagueoflegends.com/cdn/16.20.1"

/** Estructures de la Clau de la Invocadora amb els ids i les posicions de GRID (unitats del joc). */
private val MOCK_STRUCTURES: List<Triple<String, Int, Int>> = listOf(
    Triple("blue-turret-top-1", 981, 10441), Triple("blue-turret-top-2", 1512, 6699), Triple("blue-turret-top-3", 1169, 4287),
    Triple("blue-turret-mid-1", 5846, 6396), Triple("blue-turret-mid-2", 5048, 4812), Triple("blue-turret-mid-3", 3651, 3696),
    Triple("blue-turret-bot-1", 10504, 1029), Triple("blue-turret-bot-2", 6919, 1483), Triple("blue-turret-bot-3", 4281, 1253),
    Triple("blue-turret-base-1", 1748, 2270), Triple("blue-turret-base-2", 2177, 1807),
    Triple("blue-inhibitor-top", 1172, 3583), Triple("blue-inhibitor-mid", 3210, 3217), Triple("blue-inhibitor-bot", 3468, 1230),
    Triple("blue-nexus", 1572, 1678),
    Triple("red-turret-top-1", 4318, 13875), Triple("red-turret-top-2", 7943, 13411), Triple("red-turret-top-3", 10481, 13650),
    Triple("red-turret-mid-1", 8955, 8510), Triple("red-turret-mid-2", 9767, 10113), Triple("red-turret-mid-3", 11134, 11207),
    Triple("red-turret-bot-1", 13866, 4505), Triple("red-turret-bot-2", 13327, 8226), Triple("red-turret-bot-3", 13624, 10572),
    Triple("red-turret-base-1", 12611, 13084), Triple("red-turret-base-2", 13052, 12612),
    Triple("red-inhibitor-top", 11275, 13663), Triple("red-inhibitor-mid", 11593, 11669), Triple("red-inhibitor-bot", 13594, 11319),
    Triple("red-nexus", 13243, 13235),
)

/** Ordre en què cauen les torres de cada equip al mock (sense el prefix del color). */
private val MOCK_TOWER_ORDER = listOf(
    "turret-bot-1", "turret-top-1", "turret-mid-1", "turret-bot-2", "turret-top-2", "turret-mid-2",
    "turret-bot-3", "turret-top-3", "turret-mid-3", "turret-base-1", "turret-base-2",
)
private val MOCK_INHIBITOR_ORDER = listOf("inhibitor-bot", "inhibitor-top", "inhibitor-mid")

/** Recorregut de cada posició del costat blau (de, a); el vermell en fa el mirall. */
private val MOCK_PATHS: Map<String, Pair<Pair<Int, Int>, Pair<Int, Int>>> = mapOf(
    "top" to ((1300 to 5000) to (3500 to 13300)),
    "jungle" to ((3500 to 8000) to (8500 to 3000)),
    "mid" to ((3600 to 3600) to (7300 to 7300)),
    "bot" to ((5000 to 1300) to (13300 to 3500)),
    "support" to ((5400 to 1700) to (12900 to 3900)),
)
private const val MOCK_MAP_SIZE = 14800.0

/** Part de les kills, assistències, morts i or de l'equip per a cada posició (top → suport). */
private val KILL_SHARE = listOf(0.18, 0.2, 0.26, 0.32, 0.04)
private val ASSIST_SHARE = listOf(0.35, 0.6, 0.5, 0.4, 0.75)
private val DEATH_SHARE = listOf(0.2, 0.22, 0.18, 0.2, 0.2)
private val GOLD_SHARE = listOf(0.21, 0.19, 0.22, 0.25, 0.13)
private val CS_PER_MINUTE = listOf(8.1, 6.2, 8.6, 9.3, 1.4)

/** Objectes del mock: id de Data Dragon i nom. */
private val MOCK_ITEMS = listOf(
    3031 to "Infinity Edge", 3089 to "Rabadon's Deathcap", 3157 to "Zhonya's Hourglass", 3071 to "Black Cleaver",
    3026 to "Guardian Angel", 3111 to "Mercury's Treads", 3047 to "Plated Steelcaps", 3020 to "Sorcerer's Shoes",
    3006 to "Berserker's Greaves", 3065 to "Spirit Visage", 3075 to "Thornmail", 3143 to "Randuin's Omen",
    3036 to "Lord Dominik's Regards", 3094 to "Rapid Firecannon", 3135 to "Void Staff", 3190 to "Locket of the Iron Solari",
)

private val MOCK_CHAMPIONS = listOf(
    "Ahri", "Azir", "Corki", "Ezreal", "Gnar", "Jax", "Jayce", "K'Sante", "Kalista", "Lee Sin",
    "Leona", "Lulu", "Nami", "Nautilus", "Orianna", "Rakan", "Rell", "Renekton", "Rumble", "Sejuani",
    "Skarner", "Syndra", "Taliyah", "Varus", "Vi", "Viego", "Xayah", "Yone", "Zeri", "Ziggs",
)

private data class Counts(
    val kills: Int = 0,
    val towers: Int = 0,
    val inhibitors: Int = 0,
    val barons: Int = 0,
    /** Dracs per ordre, com `dragonTypes` del backend («ocean», «cloud»… i «elder»). */
    val dragonTypes: List<String> = emptyList(),
    val voidGrubs: Int = 0,
    val plates: Int = 0,
    /** Temps de joc en què s'acaben els buffs del baró i de l'Elder (0: cap). */
    val baronUntil: Int = 0,
    val elderUntil: Int = 0,
    /** Or final que genera el baró actual (es mostra creixent mentre dura el buff). */
    val baronPowerPlay: Int = 0,
) {
    fun toStats(seconds: Int) = TeamStats(
        kills = kills,
        gold = 2_500 + seconds * 31 + kills * 300 + towers * 550 + inhibitors * 250 + barons * 1_200 + dragonTypes.size * 150,
        towers = towers,
        inhibitors = inhibitors,
        barons = barons,
        dragons = dragonTypes.size,
        dragonTypes = dragonTypes,
        voidGrubs = voidGrubs,
        plates = plates,
        baronBuffUntil = baronUntil,
        elderBuffUntil = elderUntil,
        baronPowerPlay = powerPlayAt(seconds),
    )

    /** Or del baró a [seconds]: creix fins al valor final durant els 3 minuts del buff (`null` fora del buff). */
    private fun powerPlayAt(seconds: Int): Int? {
        if (seconds >= baronUntil) return null
        val elapsed = (seconds - (baronUntil - BARON_BUFF_S)).coerceIn(0, BARON_BUFF_S)
        return baronPowerPlay * elapsed / BARON_BUFF_S
    }
}

/** Durada del buff del baró (com `BUFF_DURATIONS_S` del backend). */
private const val BARON_BUFF_S = 180

private class MockEvent(
    val seconds: Int,
    val type: String,
    val text: String,
    val side: EventSide?,
    val blue: Counts,
    val red: Counts,
) {
    val stats: GameStats get() = GameStats(blue.toStats(seconds), red.toStats(seconds))
}

/**
 * Cronologia generada d'una partida, minut a minut, amb la mateixa llavor sempre (els
 * esdeveniments no canvien entre lectures). [blueEdge] (-1..1) inclina els combats i els
 * objectius cap a un costat. Els textos imiten els del backend (`backend/src/leagueoftext/game.py`).
 */
private class MockTimeline(
    blue: Team,
    red: Team,
    title: String,
    seed: Long,
    blueEdge: Double,
    /** Final de la partida (segons) i si guanya el blau; `null` si encara s'està jugant. */
    end: Pair<Int, Boolean>?,
    /**
     * Temps de joc en obrir l'app d'una partida en directe on, per provar els indicadors, el blau
     * acaba de matar el baró i el vermell l'Elder (`null`: cap). Es repeteix cada 6 minuts (el
     * temps de reaparició de tots dos), així que els buffs tornen a sortir si es deixa córrer.
     */
    buffsAt: Int? = null,
) {
    val events: List<MockEvent>

    init {
        val rnd = Random(seed)
        val out = mutableListOf<MockEvent>()
        var b = Counts()
        var r = Counts()
        val pBlue = 0.5 + blueEdge * 0.25 // objectius
        val pBlueKills = 0.5 + blueEdge * 0.15 // combats: més repartits
        val limit = end?.first ?: MAX_SECONDS
        val drakes = DRAGONS.shuffled(rnd)
        var firstBlood = false
        var firstTower = false
        var dragonsTaken = 0
        var nextDragon = 5 * 60
        var soulTaken = false
        var nextElder = Int.MAX_VALUE
        var nextBaron = 25 * 60
        // Minut de la primera parella forçada: el baró (segon 30) i l'Elder (segon 35) ja han
        // passat en obrir l'app, i com a molt fa un minut, perquè quedi gairebé tot el buff.
        val firstBuffMinute = buffsAt?.let { (it - 35) / 60 }
        fun forcedBuffs(minute: Int) =
            firstBuffMinute != null && minute >= firstBuffMinute && (minute - firstBuffMinute) % 6 == 0

        fun name(blueSide: Boolean) = if (blueSide) blue.name else red.name
        fun side(blueSide: Boolean) = if (blueSide) EventSide.BLUE else EventSide.RED
        fun emit(t: Int, type: String, text: String, blueSide: Boolean?) {
            if (t < limit) out += MockEvent(t, type, text, blueSide?.let(::side), b, r)
        }
        fun update(blueSide: Boolean, change: (Counts) -> Counts) {
            if (blueSide) b = change(b) else r = change(r)
        }
        // Valor final del baró quan se n'acaba el buff (com Game._end_baron_buffs del backend):
        // temps, equip i or. S'emeten en arribar al minut següent i al final es reordena per temps.
        val powerPlays = mutableListOf<Triple<Int, Boolean, Int>>()
        fun baron(t: Int, blueSide: Boolean) {
            val value = 800 + rnd.nextInt(4_200)
            update(blueSide) { it.copy(barons = it.barons + 1, baronUntil = t + BARON_BUFF_S, baronPowerPlay = value) }
            emit(t, "baron", "${name(blueSide)} killed Baron Nashor!", blueSide)
            powerPlays += Triple(t + BARON_BUFF_S, blueSide, value)
        }
        fun flushPowerPlays(until: Int, ended: Boolean = false) {
            powerPlays.filter { ended || it.first <= until }.forEach { (t, blueSide, value) ->
                val time = minOf(t, until)
                // Al final de la partida, al mateix temps que el final (emit() només accepta temps anteriors).
                if (ended || time < limit) out += MockEvent(time, "baron_power_play", "${name(blueSide)}'s Baron power play: +${"%,d".format(java.util.Locale.ROOT, value)} gold.", side(blueSide), b, r)
            }
            powerPlays.removeAll { ended || it.first <= until }
        }

        emit(0, "game_start", "${title}has just started!", null)
        for (minute in 2..limit / 60) {
            val t0 = minute * 60
            flushPowerPlays(t0)

            // Combats (primers 25 s del minut).
            if (minute >= 3 && rnd.nextDouble() < 0.45) {
                val t = t0 + rnd.nextInt(25)
                val blueSide = rnd.nextDouble() < pBlueKills
                val kills = listOf(1, 1, 1, 2, 2, 3).random(rnd)
                update(blueSide) { it.copy(kills = it.kills + kills) }
                when {
                    !firstBlood -> {
                        firstBlood = true
                        emit(t, "first_blood", "${name(blueSide)} drew first blood!", blueSide)
                    }
                    kills == 3 && rnd.nextBoolean() ->
                        emit(t, "multikill", "${name(blueSide)} got a triple kill!", blueSide)
                    kills == 1 -> emit(t, "kill", "${name(blueSide)} got a kill.", blueSide)
                    else -> emit(t, "kill", "${name(blueSide)} got $kills kills.", blueSide)
                }
            }

            // Larves del Buit (minut 6, en dues lectures), plaques (fins al minut 14) i herald (15:24,
            // després de les kills i abans dels dracs, perquè la cronologia quedi en ordre).
            if (minute == 6) {
                val blueSide = rnd.nextDouble() < pBlue
                val first = 1 + rnd.nextInt(3)
                update(blueSide) { it.copy(voidGrubs = first) }
                emit(t0 + 30, "voidgrubs", if (first == 1) "${name(blueSide)} killed a Voidgrub." else "${name(blueSide)} killed $first Voidgrubs.", blueSide)
                if (first < 3) {
                    update(!blueSide) { it.copy(voidGrubs = 3 - first) }
                    val rest = 3 - first
                    emit(t0 + 50, "voidgrubs", if (rest == 1) "${name(!blueSide)} killed a Voidgrub." else "${name(!blueSide)} killed $rest Voidgrubs.", !blueSide)
                }
            }
            if (minute in 5..13 && rnd.nextDouble() < 0.6) {
                update(rnd.nextDouble() < pBlue) { it.copy(plates = (it.plates + 1 + rnd.nextInt(2)).coerceAtMost(15)) }
            }
            if (minute == 15) {
                val blueSide = rnd.nextDouble() < pBlue
                emit(t0 + 24, "herald", "${name(blueSide)} killed the Rift Herald!", blueSide)
            }

            // Dracs i baró (del segon 25 al 45). En un minut amb buffs forçats, el baró del blau
            // i l'Elder del vermell substitueixen els objectius d'aquell minut. L'Elder només surt
            // quan algú té l'ànima (com al joc): en aquestes partides, el vermell fa tots els dracs
            // i té l'ànima abans del primer minut forçat (el quart drac cau al minut 23).
            val objectiveTime = t0 + 25 + rnd.nextInt(20)
            if (forcedBuffs(minute)) {
                baron(t0 + 30, true)
                if (soulTaken) {
                    update(false) { it.copy(elderUntil = t0 + 35 + 150, dragonTypes = it.dragonTypes + ELDER_DRAGON) }
                    emit(t0 + 35, "elder", "${name(false)} killed the Elder Dragon!", false)
                    nextElder = t0 + 6 * 60
                }
                nextBaron = t0 + 6 * 60
            } else if (!soulTaken && t0 >= nextDragon) {
                val blueSide = if (firstBuffMinute != null) false else rnd.nextDouble() < pBlue
                val drake = drakes[dragonsTaken.coerceAtMost(2)]
                dragonsTaken++
                nextDragon = t0 + 5 * 60 + 30
                update(blueSide) { it.copy(dragonTypes = it.dragonTypes + drake) }
                val article = if (drake.first() in "aeiou") "an" else "a"
                emit(objectiveTime, "dragon", "${name(blueSide)} killed $article $drake dragon.", blueSide)
                // Els tres primers dracs són d'elements diferents i, a partir del tercer, tots són
                // de l'element de l'ànima (com al joc).
                val elementals = (if (blueSide) b else r).dragonTypes.count { it != ELDER_DRAGON }
                if (elementals == SOUL_DRAGONS - 1) {
                    emit(objectiveTime, "soul_point", "${name(blueSide)} reached soul point ($drake soul).", blueSide)
                } else if (elementals == SOUL_DRAGONS) {
                    soulTaken = true
                    nextElder = t0 + 6 * 60
                    emit(objectiveTime, "soul", "${name(blueSide)} got the $drake soul!", blueSide)
                }
            } else if (t0 >= nextElder) {
                val blueSide = rnd.nextDouble() < pBlue
                nextElder = t0 + 6 * 60
                update(blueSide) { it.copy(elderUntil = objectiveTime + 150, dragonTypes = it.dragonTypes + ELDER_DRAGON) }
                emit(objectiveTime, "elder", "${name(blueSide)} killed the Elder Dragon!", blueSide)
            }
            if (t0 >= nextBaron && rnd.nextDouble() < 0.35) {
                val blueSide = rnd.nextDouble() < pBlue
                nextBaron = t0 + 6 * 60
                baron(objectiveTime + 5, blueSide)
            }

            // Torres i inhibidors (últims 15 s del minut).
            val structureTime = t0 + 45 + rnd.nextInt(15)
            if (minute >= 12 && rnd.nextDouble() < 0.25 + minute * 0.008) {
                val blueSide = rnd.nextDouble() < pBlue
                if ((if (blueSide) b else r).towers < 11) {
                    update(blueSide) { it.copy(towers = it.towers + 1) }
                    if (!firstTower) {
                        firstTower = true
                        emit(structureTime, "first_tower", "${name(blueSide)} destroyed the first tower!", blueSide)
                    } else {
                        emit(structureTime, "tower", "${name(blueSide)} destroyed a tower.", blueSide)
                    }
                }
            }
            if (minute >= 24 && rnd.nextDouble() < 0.18) {
                val blueSide = rnd.nextDouble() < pBlue
                val own = if (blueSide) b else r
                if (own.towers >= 5 && own.inhibitors < 3) {
                    update(blueSide) { it.copy(inhibitors = it.inhibitors + 1) }
                    emit(structureTime, "inhibitor", "${name(blueSide)} destroyed an inhibitor!", blueSide)
                }
            }
        }
        if (end != null) {
            val (seconds, blueWins) = end
            flushPowerPlays(seconds, ended = true) // abans del final, com al backend
            // El guanyador ha d'haver tirat el nexe: més torres que el rival i almenys un inhibidor.
            val loserTowers = (if (blueWins) r else b).towers
            update(blueWins) {
                it.copy(
                    towers = maxOf(it.towers + 1, loserTowers + 2, 7).coerceAtMost(11),
                    inhibitors = it.inhibitors.coerceAtLeast(1),
                )
            }
            out += MockEvent(seconds, "game_end", "${name(blueWins)} wins the game!", side(blueWins), b, r)
        }
        events = out.sortedBy { it.seconds }
    }

    /** Gràfic d'or com el desa el backend: un punt per minut fins a [seconds]. */
    fun goldTimeline(seconds: Int): List<GoldPoint> = (0..seconds / 60).map { minute ->
        val stats = statsAt(minute * 60)
        GoldPoint(minute * 60, stats.blue.gold, stats.red.gold)
    }

    fun statsAt(seconds: Int): GameStats {
        val last = events.lastOrNull { it.seconds <= seconds }
        return GameStats(
            (last?.blue ?: Counts()).toStats(seconds),
            (last?.red ?: Counts()).toStats(seconds),
        )
    }

    private companion object {
        const val MAX_SECONDS = 60 * 60
        val DRAGONS = listOf("infernal", "mountain", "ocean", "cloud", "hextech", "chemtech")
    }
}

private fun formatClock(seconds: Int): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.ROOT, "%02d:%02d", m, s)
}

private object MockData {

    private val LCK = League(id = "mock-lck", name = "LCK", slug = "lck", image = "")
    private val LEC = League(id = "mock-lec", name = "LEC", slug = "lec", image = "")
    private val LCS = League(id = "mock-lcs", name = "LCS", slug = "lcs", image = "")
    private val MSI = League(id = "mock-msi", name = "MSI", slug = "msi", image = "")
    private val FIRST_STAND = League(id = "mock-first-stand", name = "First Stand", slug = "first_stand", image = "")

    private fun team(code: String, name: String) =
        Team(id = "mock-${code.lowercase()}", code = code, name = name, image = "")

    private val T1 = team("T1", "T1")
    private val GEN = team("GEN", "Gen.G")
    private val HLE = team("HLE", "Hanwha Life Esports")
    private val KT = team("KT", "KT Rolster")
    private val DK = team("DK", "Dplus KIA")
    private val BFX = team("BFX", "BNK FEARX")
    private val G2 = team("G2", "G2 Esports")
    private val FNC = team("FNC", "Fnatic")
    private val KC = team("KC", "Karmine Corp")
    private val MKOI = team("MKOI", "Movistar KOI")
    private val TH = team("TH", "Team Heretics")
    private val FLY = team("FLY", "FlyQuest")
    private val TL = team("TL", "Team Liquid")
    private val C9 = team("C9", "Cloud9")
    private val BLG = team("BLG", "Bilibili Gaming")
    private val AL = team("AL", "Anyone's Legend")

    fun upcoming(now: Instant): List<Match> {
        val hour = now.truncatedTo(ChronoUnit.HOURS)
        fun match(id: String, league: League, block: String, bestOf: Int, a: Team, b: Team, inHours: Long) = Match(
            id = id,
            state = MatchState.SCHEDULED,
            startTime = hour.plus(inHours, ChronoUnit.HOURS),
            bestOf = bestOf,
            blockName = block,
            league = league,
            teams = listOf(a, b),
            score = emptyMap(),
            winnerId = null,
        )
        return listOf(
            match("mock-up-1", LCK, "Week 4", 3, HLE, KT, 2),
            match("mock-up-2", LCK, "Week 4", 3, DK, BFX, 4),
            match("mock-up-3", LEC, "Playoffs", 5, KC, MKOI, 22),
            match("mock-up-4", LCS, "Week 3", 3, C9, FLY, 27),
            match("mock-up-5", LCK, "Week 4", 3, T1, HLE, 46),
            match("mock-up-6", LEC, "Playoffs", 5, G2, TH, 48),
            match("mock-up-7", LCS, "Week 3", 3, TL, C9, 51),
            match("mock-up-8", MSI, "Bracket Stage", 5, BLG, AL, 96),
            match("mock-up-9", FIRST_STAND, "Final", 5, Team.TBD, Team.TBD, 144),
        )
    }

    /** Especificació d'una partida: costats, guanyador (si s'ha acabat), durada o temps actual i avantatge del blau. */
    private class Spec(
        val blue: Team,
        val red: Team,
        val winner: Team?,
        val seconds: Int,
        val blueEdge: Double,
        /** Partida en directe amb el blau amb el buff del baró i el vermell amb el de l'Elder (vegeu [MockTimeline]). */
        val buffs: Boolean = false,
    )

    private fun live(
        id: String,
        league: League,
        block: String,
        bestOf: Int,
        a: Team,
        b: Team,
        startedMinutesAgo: Long,
        now: Instant,
        specs: List<Spec>,
    ): MockLiveMatch {
        val games = specs.mapIndexed { index, spec ->
            val number = index + 1
            val gameNumber = if (bestOf > 1) "game $number " else ""
            MockGame(
                id = "$id-g$number",
                number = number,
                blue = spec.blue,
                red = spec.red,
                winner = spec.winner,
                seconds = spec.seconds,
                timeline = MockTimeline(
                    blue = spec.blue,
                    red = spec.red,
                    title = "${spec.blue.name} vs ${spec.red.name} $gameNumber",
                    seed = (id + number).hashCode().toLong(),
                    blueEdge = spec.blueEdge,
                    end = spec.winner?.let { spec.seconds to (it == spec.blue) },
                    buffsAt = spec.seconds.takeIf { spec.buffs && spec.winner == null },
                ),
            )
        }
        val score = specs.mapNotNull { it.winner }.groupingBy { it.id }.eachCount()
        val match = Match(
            id = id,
            state = MatchState.LIVE,
            startTime = now.minus(startedMinutesAgo, ChronoUnit.MINUTES),
            bestOf = bestOf,
            blockName = block,
            league = league,
            teams = listOf(a, b),
            score = mapOf(a.id to (score[a.id] ?: 0), b.id to (score[b.id] ?: 0)),
            winnerId = null,
        )
        return MockLiveMatch(match, games)
    }

    fun live(now: Instant): List<MockLiveMatch> = listOf(
        // T1 guanya la primera i la segona partida va igualada.
        live(
            "mock-live-1", LCK, "Week 4", 3, T1, GEN, startedMinutesAgo = 62, now = now,
            specs = listOf(
                Spec(T1, GEN, winner = T1, seconds = 31 * 60 + 42, blueEdge = 0.6),
                Spec(GEN, T1, winner = null, seconds = 18 * 60 + 27, blueEdge = 0.05),
            ),
        ),
        // Playoffs al millor de cinc: 2-1 i la quarta partida ja és tard.
        live(
            "mock-live-2", LEC, "Playoffs", 5, G2, FNC, startedMinutesAgo = 150, now = now,
            specs = listOf(
                Spec(G2, FNC, winner = G2, seconds = 28 * 60 + 5, blueEdge = 0.7),
                Spec(FNC, G2, winner = FNC, seconds = 35 * 60 + 51, blueEdge = 0.5),
                Spec(G2, FNC, winner = G2, seconds = 30 * 60 + 18, blueEdge = 0.55),
                // FNC (blau) acaba de fer el baró i G2 (vermell) l'Elder: es veuen els dos indicadors.
                Spec(FNC, G2, winner = null, seconds = 27 * 60 + 10, blueEdge = -0.3, buffs = true),
            ),
        ),
        // Acaba de començar: primera partida als primers minuts.
        live(
            "mock-live-3", LCS, "Week 3", 3, FLY, TL, startedMinutesAgo = 9, now = now,
            specs = listOf(
                Spec(FLY, TL, winner = null, seconds = 4 * 60 + 40, blueEdge = 0.2),
            ),
        ),
    )
}
