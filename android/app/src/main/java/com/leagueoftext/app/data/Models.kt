package com.leagueoftext.app.data

import java.time.Instant

enum class MatchState(val firestoreValue: String) {
    SCHEDULED("scheduled"),
    LIVE("live"),
    COMPLETED("completed");

    companion object {
        fun from(value: String?): MatchState =
            entries.firstOrNull { it.firestoreValue == value } ?: SCHEDULED
    }
}

data class League(
    val id: String,
    val name: String,
    val slug: String,
    val image: String,
) {
    /** Clau per agrupar i filtrar (alguns partits antics no tenen id de lliga). */
    val key: String get() = slug.ifBlank { name }
}

data class Team(
    val id: String,
    val code: String,
    val name: String,
    val image: String,
) {
    val isTbd: Boolean get() = id.isBlank() || code.equals("TBD", ignoreCase = true)

    companion object {
        val TBD = Team(id = "", code = "TBD", name = "TBD", image = "")
    }
}

data class Match(
    val id: String,
    val state: MatchState,
    val startTime: Instant,
    val bestOf: Int,
    val blockName: String,
    val league: League?,
    val teams: List<Team>,
    val score: Map<String, Int>,
    val winnerId: String?,
    /** Competició i fase del partit (pestanya Competicions); buits als partits antics. */
    val competitionId: String = "",
    val phaseId: String = "",
    /** Cara a cara dels dos equips abans d'aquest partit (només als partits pròxims; el calcula el backend). */
    val headToHead: HeadToHead? = null,
) {
    val team1: Team get() = teams.getOrElse(0) { Team.TBD }
    val team2: Team get() = teams.getOrElse(1) { Team.TBD }
    val hasScore: Boolean get() = score.values.any { it > 0 } || state != MatchState.SCHEDULED
    fun wins(team: Team): Int = score[team.id] ?: 0
    val title: String get() = "${team1.code} vs ${team2.code}"
}

/**
 * Enfrontaments anteriors entre els dos equips d'un partit: [matches] partits acabats i les victòries
 * de cadascun ([wins], per id d'equip tal com surt al partit). També compta els partits antics on
 * algun dels dos tenia un altre id.
 */
data class HeadToHead(val matches: Int, val wins: Map<String, Int>) {
    fun wins(team: Team): Int = wins[team.id] ?: 0
}

enum class GameState { UNSTARTED, IN_PROGRESS, COMPLETED;

    companion object {
        fun from(value: String?): GameState = when (value) {
            "inProgress" -> IN_PROGRESS
            "completed", "finished" -> COMPLETED
            else -> UNSTARTED
        }
    }
}

data class TeamStats(
    val kills: Int = 0,
    val gold: Int = 0,
    val towers: Int = 0,
    val inhibitors: Int = 0,
    val barons: Int = 0,
    val dragons: Int = 0,
    /** Larves del Buit (només GRID; `null` si la font no les dona). */
    val voidGrubs: Int? = null,
    /** Plaques de les torres exteriors fins al minut 14 (només GRID; `null` si no se saben). */
    val plates: Int? = null,
    /** Temps de joc (segons) en què s'acaba el buff del baró; 0 si l'equip no el té. */
    val baronBuffUntil: Int = 0,
    /** Temps de joc (segons) en què s'acaba el buff de l'Elder; 0 si l'equip no el té. */
    val elderBuffUntil: Int = 0,
    /**
     * Or que ha generat fins ara el baró actiu de l'equip («Baron power play», només GRID), o `null`
     * si l'equip no té el buff o la font no el dona. Surt a la pastilla del buff, sota el temps.
     */
    val baronPowerPlay: Int? = null,
    /**
     * Dracs de l'equip per ordre («ocean», «cloud»…, i «elder» per a l'Elder), de `dragonTypes`.
     * `null` a les notificacions antigues que només tenen el número: aleshores es mostra [dragons].
     */
    val dragonTypes: List<String>? = null,
) {
    val goldLabel: String get() = String.format(java.util.Locale.ROOT, "%.1fk", gold / 1000.0)

    /** Dracs elementals de l'equip, per ordre (sense l'Elder). */
    val elementalDragons: List<String> get() = dragonTypes.orEmpty().filter { it != ELDER_DRAGON }

    /**
     * Element de l'ànima si l'equip ja la té (4 dracs elementals), o `null`. Després del tercer drac
     * de la partida tots els dracs són de l'element de l'ànima, així que és el del quart drac.
     */
    val soulType: String? get() = elementalDragons.getOrNull(SOUL_DRAGONS - 1)

    /** Segons de buff del baró que queden a [seconds] (temps de joc), o 0 si no està actiu. */
    fun baronBuffLeft(seconds: Int): Int = (baronBuffUntil - seconds).coerceAtLeast(0)

    /** Segons de buff de l'Elder que queden a [seconds] (temps de joc), o 0 si no està actiu. */
    fun elderBuffLeft(seconds: Int): Int = (elderBuffUntil - seconds).coerceAtLeast(0)
}

data class GameStats(val blue: TeamStats, val red: TeamStats) {
    /** Hi ha recompte de larves (GRID): es mostra la fila «Larves». */
    val hasVoidGrubs: Boolean get() = blue.voidGrubs != null || red.voidGrubs != null

    /** Se saben les plaques (GRID i joc seguit abans del minut 14): es mostra la fila «Plaques». */
    val hasPlates: Boolean get() = blue.plates != null || red.plates != null

    /** Se sap quins dracs ha fet cada equip: la fila de dracs mostra les icones en lloc del número. */
    val hasDragonTypes: Boolean get() = blue.dragonTypes != null && red.dragonTypes != null
}

/** Nom de l'Elder a `dragonTypes` (els elementals: infernal, ocean, cloud, mountain, hextech, chemtech). */
const val ELDER_DRAGON = "elder"

/** Dracs elementals que calen per a l'ànima (amb un menys, punt d'ànima; el backend en fa les notificacions). */
const val SOUL_DRAGONS = 4

/**
 * Element del drac d'una notificació, del text del backend: «GEN killed an ocean dragon.»,
 * «GEN got the cloud soul!», «GEN reached soul point (cloud soul).» -> «ocean», «cloud». `null`
 * si el text no en diu cap (p. ex. l'Elder).
 */
fun dragonKindFromText(text: String): String? =
    DRAGON_TEXT.find(text.lowercase())?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }

private val DRAGON_TEXT = Regex("""killed an? (\w+) dragon|the (\w+) soul|\((\w+) soul\)""")

data class Game(
    val id: String,
    val number: Int,
    val state: GameState,
    val winnerId: String?,
    val blueTeam: String,
    val redTeam: String,
    val blueTeamId: String?,
    val redTeamId: String?,
    val playingSeconds: Int,
    val paused: Boolean,
    val stats: GameStats?,
    /** Draft de la partida (només amb GRID). En directe es va omplint fins que és complet. */
    val draft: Draft? = null,
    /** Estadístiques de cada jugador (només amb GRID): les actuals en directe, les finals si s'ha acabat. */
    val players: GamePlayers? = null,
    /** Or de cada equip un cop per minut de joc (camp `goldTimeline`), per al gràfic d'or. */
    val goldTimeline: List<GoldPoint> = emptyList(),
    /** Minimapa de l'última lectura (només amb GRID): estructures, monstres i jugadors. */
    val map: GameMap? = null,
)

/** Or total de cada equip en un moment de la partida (un punt del gràfic d'or). */
data class GoldPoint(val seconds: Int, val blue: Int, val red: Int) {
    /** Diferència d'or: positiva si va davant el blau, negativa si va davant el vermell. */
    val diff: Int get() = blue - red
}

/**
 * Punts del gràfic d'or fins a [untilSeconds]: els desats pel backend (un per minut) i, al final,
 * l'or de [current] en aquell moment (l'actual en directe, el de la notificació a la cronologia).
 * Així la corba arriba fins al moment exacte encara que l'últim punt desat sigui d'uns segons abans.
 */
fun goldCurve(timeline: List<GoldPoint>, untilSeconds: Int, current: GameStats?): List<GoldPoint> {
    val points = timeline.filter { it.seconds <= untilSeconds }.sortedBy { it.seconds }.toMutableList()
    if (current != null && (current.blue.gold > 0 || current.red.gold > 0)) {
        val now = GoldPoint(untilSeconds, current.blue.gold, current.red.gold)
        when {
            points.lastOrNull()?.seconds == untilSeconds -> points[points.lastIndex] = now
            points.isEmpty() || untilSeconds > points.last().seconds -> points += now
        }
    }
    return points
}

/**
 * Diferència d'or en un moment qualsevol de la partida, interpolant entre els dos punts del
 * gràfic més propers (abans del primer o després de l'últim, el valor d'aquell punt). `null` si
 * no hi ha punts.
 */
fun goldDiffAt(points: List<GoldPoint>, seconds: Int): Int? {
    if (points.isEmpty()) return null
    if (seconds <= points.first().seconds) return points.first().diff
    if (seconds >= points.last().seconds) return points.last().diff
    val after = points.indexOfFirst { it.seconds >= seconds }
    val a = points[after - 1]
    val b = points[after]
    val t = (seconds - a.seconds).toFloat() / (b.seconds - a.seconds)
    return Math.round(a.diff + (b.diff - a.diff) * t)
}

/**
 * Objectiu marcat sota el gràfic d'or: el moment, l'equip que l'ha fet, el tipus (drac, baró,
 * torre…) i el text de la notificació («GEN killed Baron Nashor!»), que surt en tocar la icona.
 */
data class GoldMarker(val seconds: Int, val side: EventSide, val type: EventType, val text: String = "")

/** Kills que es marquen al gràfic d'or (amb una icona més petita que els objectius). */
val GOLD_KILL_TYPES = listOf(EventType.KILL, EventType.FIRST_BLOOD, EventType.MULTIKILL)

/** Tipus d'esdeveniment que es marquen al gràfic d'or: les kills i els objectius. */
val GOLD_MARKER_TYPES = GOLD_KILL_TYPES + listOf(EventType.DRAGON, EventType.ELDER, EventType.BARON, EventType.TOWER, EventType.INHIBITOR)

/**
 * Marques del gràfic d'or a partir de la cronologia: kills (també la primera sang i les
 * multikills), dracs, Elder, barons, torres i inhibidors fins a la notificació [until] (inclosa),
 * o tots si és `null`. La primera torre es marca com una torre.
 */
fun goldMarkers(events: List<GameEvent>, until: GameEvent? = null): List<GoldMarker> = events
    .filter { until == null || it.order <= until.order }
    .mapNotNull { event ->
        val side = event.side ?: return@mapNotNull null
        val type = if (event.type == EventType.FIRST_TOWER) EventType.TOWER else event.type
        if (type in GOLD_MARKER_TYPES) GoldMarker(event.playingSeconds, side, type, event.text) else null
    }
    .sortedBy { it.seconds }

/** Diferència d'or curta i sense signe: 850 -> "850", 2340 -> "2.3k", 12000 -> "12k". */
fun goldDiffLabel(diff: Int): String {
    val value = kotlin.math.abs(diff)
    if (value < 1000) return value.toString()
    // Arrodonit a les centenes; a partir de 10k, als milers.
    val tenths = if (value >= 9_950) Math.round(value / 1000.0) * 10 else Math.round(value / 100.0)
    return if (tenths % 10 == 0L) "${tenths / 10}k" else "${tenths / 10}.${tenths % 10}k"
}

/** Or generat per un baró, amb signe i curt: 2400 -> "+2.4k", -370 -> "−370" (vegeu [goldDiffLabel]). */
fun powerPlayLabel(value: Int): String = (if (value < 0) "\u2212" else "+") + goldDiffLabel(value)

/** Abreviatura d'una posició del backend ("TOP", "JGL", "MID", "ADC", "SUP"), o buida si no se sap. */
fun positionLabel(role: String): String = when (role) {
    "top" -> "TOP"
    "jungle" -> "JGL"
    "mid" -> "MID"
    "bot" -> "ADC"
    "support" -> "SUP"
    else -> ""
}

/**
 * Pick d'un equip: el campió (nom i icona de Data Dragon), el jugador que el juga i la seva
 * posició (buits si encara no se saben). El backend els envia ordenats per posició: top, jungla,
 * mid, ADC i suport.
 */
data class DraftPick(val champion: String, val player: String, val role: String = "", val image: String = "") {
    /** Abreviatura de la posició ("TOP", "JGL", "MID", "ADC", "SUP"), o buida. */
    val roleLabel: String get() = positionLabel(role)
}

/** Campió vetat: el nom (per a l'accessibilitat) i la icona. */
data class DraftBan(val champion: String, val image: String = "")

data class DraftTeam(
    val teamId: String,
    val bans: List<DraftBan>,
    val picks: List<DraftPick>,
)

data class Draft(
    /** Versió del joc, p. ex. "16.20" (buida si no se sap). */
    val patch: String,
    val complete: Boolean,
    val blue: DraftTeam,
    val red: DraftTeam,
) {
    companion object {
        /** Bans i picks de cada equip en un draft de competició. */
        const val SLOTS = 5
    }
}

/** Objecte de l'inventari d'un jugador: el nom (en anglès, de GRID) i la icona de Data Dragon (pot faltar). */
data class PlayerItem(val name: String, val image: String = "")

/**
 * Estadístiques d'un jugador en una partida (camp `players` del backend, vegeu
 * `grid.players_from_game`). `netWorth`, `alive`, `health` i `multikills` només es mostren en
 * directe; `gold` és l'or total guanyat.
 */
data class PlayerStats(
    val player: String,
    val champion: String,
    val image: String = "",
    val role: String = "",
    val kills: Int = 0,
    val deaths: Int = 0,
    val assists: Int = 0,
    val level: Int = 1,
    val gold: Int = 0,
    val netWorth: Int = 0,
    val items: List<PlayerItem> = emptyList(),
    val kda: Double = 0.0,
    /** Percentatge (0-100) de les kills de l'equip en què ha participat. */
    val killParticipation: Double = 0.0,
    val visionScore: Double = 0.0,
    /** Minions i monstres neutrals morts (creep score). */
    val cs: Int = 0,
    val alive: Boolean = true,
    val health: Int = 0,
    val maxHealth: Int = 0,
    /** Multikills fetes: mida (2 = doble… 5 = pentakill) -> quantes. */
    val multikills: Map<Int, Int> = emptyMap(),
    /** Id del jugador a GRID: relaciona el jugador amb la seva posició al minimapa ([MapPlayer]). */
    val playerId: String = "",
    /** Segons que falten perquè reaparegui si és mort (només GRID; 0 si és viu o no se sap). */
    val respawnIn: Int = 0,
) {
    val roleLabel: String get() = positionLabel(role)
    val kdaLabel: String get() = "$kills/$deaths/$assists"
}

/** Jugadors de cada equip, ordenats per posició (top, jungla, mid, ADC i suport). */
data class GamePlayers(val blue: List<PlayerStats>, val red: List<PlayerStats>) {
    /** Parelles blau-vermell de la mateixa posició (un costat pot faltar si GRID no el dona). */
    val matchups: List<Pair<PlayerStats?, PlayerStats?>>
        get() = (0 until maxOf(blue.size, red.size)).map { blue.getOrNull(it) to red.getOrNull(it) }
}

/**
 * Una posició d'un equip a la secció «Draft i jugadors»: el campió i el jugador, i les
 * estadístiques ([stats]) quan GRID ja les dona. Durant el draft no n'hi ha.
 */
data class LineupSlot(
    val champion: String,
    val image: String,
    val role: String,
    val player: String,
    val stats: PlayerStats? = null,
) {
    val roleLabel: String get() = positionLabel(role)

    companion object {
        /** Posició encara buida (draft en curs). */
        val EMPTY = LineupSlot(champion = "", image = "", role = "", player = "")
    }
}

/**
 * Posicions d'un equip juntant el draft i els jugadors (tots dos ja ordenats per posició).
 *
 * Quan tots els jugadors tenen campió (el joc ha carregat) es fan servir els jugadors, que porten
 * les estadístiques; si no, els picks del draft, amb buits fins a 5 mentre es van fent.
 */
fun lineup(picks: List<DraftPick>, players: List<PlayerStats>, slots: Int = 0): List<LineupSlot> {
    val usePlayers = players.isNotEmpty() && players.all { it.champion.isNotBlank() }
    val count = maxOf(slots, picks.size, if (usePlayers) players.size else 0)
    return (0 until count).map { index ->
        if (usePlayers) {
            players.getOrNull(index)?.let { LineupSlot(it.champion, it.image, it.role, it.player, it) }
        } else {
            picks.getOrNull(index)?.let { LineupSlot(it.champion, it.image, it.role, it.player) }
        } ?: LineupSlot.EMPTY
    }
}

enum class EventSide { BLUE, RED }

/** Tipus d'esdeveniment que genera el backend (camp ``type``). */
enum class EventType {
    DRAFT, GAME_START, GAME_END, KILL, FIRST_BLOOD, MULTIKILL, TOWER, FIRST_TOWER, INHIBITOR,
    BARON, BARON_POWER_PLAY, DRAGON, ELDER, SOUL, SOUL_POINT, VOIDGRUBS, HERALD, PAUSE, UNPAUSE, OTHER;

    companion object {
        fun from(value: String?, text: String): EventType = when (value) {
            "draft" -> DRAFT
            "game_start" -> GAME_START
            "game_end" -> GAME_END
            "kill" -> KILL
            "first_blood" -> FIRST_BLOOD
            "multikill" -> MULTIKILL
            "tower" -> TOWER
            "first_tower" -> FIRST_TOWER
            "inhibitor" -> INHIBITOR
            "baron" -> BARON
            "baron_power_play" -> BARON_POWER_PLAY
            "dragon" -> DRAGON
            "elder" -> ELDER
            "soul" -> SOUL
            "soul_point" -> SOUL_POINT
            "voidgrubs" -> VOIDGRUBS
            "herald" -> HERALD
            "pause" -> PAUSE
            "unpause" -> UNPAUSE
            else -> guessFromText(text)
        }

        /** Les notificacions antigues no tenen ``type``: es dedueix del text. */
        private fun guessFromText(text: String): EventType {
            val t = text.lowercase()
            return when {
                "draft complete" in t -> DRAFT
                "has just started" in t -> GAME_START
                "wins the game" in t -> GAME_END
                "first blood" in t -> FIRST_BLOOD
                "double kill" in t || "triple kill" in t || "quadra kill" in t || "pentakill" in t -> MULTIKILL
                "got a kill" in t -> KILL
                "first tower" in t -> FIRST_TOWER
                "tower" in t -> TOWER
                "inhibitor" in t -> INHIBITOR
                "power play" in t -> BARON_POWER_PLAY
                "baron" in t -> BARON
                "soul point" in t -> SOUL_POINT
                "soul" in t -> SOUL
                "elder" in t -> ELDER
                "dragon" in t -> DRAGON
                "unpaused" in t -> UNPAUSE
                "paused" in t -> PAUSE
                else -> OTHER
            }
        }
    }
}

data class GameEvent(
    val id: String,
    val order: Int,
    val type: EventType,
    val text: String,
    val playingTime: String,
    val side: EventSide?,
    val blueTeam: String,
    val redTeam: String,
    val stats: GameStats?,
    /** Estat dels jugadors en el moment de la notificació (només amb GRID). */
    val players: GamePlayers? = null,
    /** Temps de joc de la notificació en segons (el mateix que [playingTime]). */
    val playingSeconds: Int = 0,
    /** Minimapa en el moment de la notificació (només amb GRID). */
    val map: GameMap? = null,
) {
    /**
     * Si la notificació té resum (estadístiques i jugadors) per desplegar. El draft i l'inici de la
     * partida són d'abans que es mogui res i el resum seria tot a 0. L'avís d'inici tardà
     * («… is already in progress (25:00).») sí que en porta: és l'únic inici que no és a 00:00.
     */
    val hasSummary: Boolean
        get() = stats != null && when (type) {
            EventType.DRAFT -> false
            EventType.GAME_START -> playingTime.trim().trimStart('0', ':').isNotEmpty()
            else -> true
        }
}

// ------------------------------------------------------------------------------------------ minimapa

/**
 * Límits del mapa en unitats del joc (camp `map.bounds`). L'origen és a la base blava (a baix a
 * l'esquerra) i la `y` creix cap amunt, al revés que a la pantalla.
 */
data class MapBounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
    /** Posició a la imatge del mapa, de 0 a 1 en cada eix (0, 0: a dalt a l'esquerra). */
    fun fraction(x: Int, y: Int): Pair<Float, Float> = Pair(
        ((x - minX) / (maxX - minX)).coerceIn(0f, 1f),
        (1f - (y - minY) / (maxY - minY)).coerceIn(0f, 1f),
    )

    companion object {
        /** Els de la Clau de la Invocadora segons GRID (final de Worlds 2026), si no n'arriben. */
        val SUMMONERS_RIFT = MapBounds(0f, -300f, 15000f, 14700f)
    }
}

enum class StructureType { TOWER, INHIBITOR, NEXUS;

    companion object {
        fun from(value: String?): StructureType = when (value) {
            "inhibitor" -> INHIBITOR
            "nexus" -> NEXUS
            else -> TOWER
        }
    }
}

/** Torre, inhibidor o nexe. [side] és el propietari; [respawnIn], els segons perquè torni (inhibidors). */
data class MapStructure(
    val id: String,
    val type: StructureType,
    val side: EventSide?,
    val x: Int,
    val y: Int,
    val destroyed: Boolean,
    val health: Int = 0,
    val maxHealth: Int = 0,
    val respawnIn: Int = 0,
)

/** Monstre neutral amb el seu id de GRID (`baron`, `oceanDrake`, `voidGrub1`…). */
data class MapMonster(val id: String, val x: Int, val y: Int, val alive: Boolean, val respawnIn: Int = 0) {
    val kind: MonsterKind get() = MonsterKind.from(id)

    /** Element del drac («ocean»…) si és un drac elemental (`oceanDrake`), o `null`. */
    val dragonType: String? get() = if (kind == MonsterKind.DRAKE) id.removeSuffix("Drake").lowercase() else null
}

enum class MonsterKind { BARON, HERALD, VOIDGRUB, ATAKHAN, ELDER, DRAKE, SCUTTLER, OTHER;

    companion object {
        fun from(id: String): MonsterKind = when {
            id == "baron" -> BARON
            id == "riftHerald" -> HERALD
            id.startsWith("voidGrub") -> VOIDGRUB
            id.contains("atakhan", ignoreCase = true) -> ATAKHAN
            id == "elderDragon" -> ELDER
            id.endsWith("Drake") -> DRAKE
            id.startsWith("riftScuttler") -> SCUTTLER
            else -> OTHER
        }
    }
}

/** Posició d'un jugador. El campió surt de `players` (el mateix document o notificació) per [playerId]. */
data class MapPlayer(
    val playerId: String,
    val side: EventSide,
    val x: Int,
    val y: Int,
    val alive: Boolean,
    val respawnIn: Int = 0,
)

/** Minimapa d'un moment de la partida (camp `map` del joc o d'una notificació, vegeu `grid.map_from_game`). */
data class GameMap(
    val bounds: MapBounds,
    val structures: List<MapStructure>,
    val monsters: List<MapMonster>,
    val players: List<MapPlayer>,
) {
    /**
     * Monstres que es dibuixen al mapa: un per fossat i els que no comparteixen lloc.
     *
     * * **Fossat del baró:** les larves mentre en queda alguna, el herald si és viu, el baró si és
     *   viu i, si no hi ha cap monstre viu, el que torna a sortir (primer el baró), amb el compte enrere.
     * * **Fossat del drac:** l'Elder o el drac elemental que és viu; si no, el que torna a sortir.
     *   GRID té una entrada per element: la que té el rellotge en marxa és el pròxim drac.
     * * **Atakhan i crancs:** si són vius o han de tornar a sortir.
     *
     * Els que ja no tornaran (rellotge a 0 i morts) no surten.
     */
    fun visibleMonsters(): List<MapMonster> {
        fun alive(kind: MonsterKind) = monsters.filter { it.kind == kind && it.alive }
        fun respawning(kind: MonsterKind) = monsters.filter { it.kind == kind && !it.alive && it.respawnIn > 0 }
        val baronPit = alive(MonsterKind.VOIDGRUB).firstOrNull()
            ?: alive(MonsterKind.HERALD).firstOrNull()
            ?: alive(MonsterKind.BARON).firstOrNull()
            ?: respawning(MonsterKind.BARON).firstOrNull()
            ?: respawning(MonsterKind.HERALD).firstOrNull()
        val dragonPit = alive(MonsterKind.ELDER).firstOrNull()
            ?: alive(MonsterKind.DRAKE).firstOrNull()
            ?: (respawning(MonsterKind.ELDER) + respawning(MonsterKind.DRAKE)).minByOrNull { it.respawnIn }
        val others = monsters.filter {
            it.kind in setOf(MonsterKind.ATAKHAN, MonsterKind.SCUTTLER) && (it.alive || it.respawnIn > 0)
        }
        return listOfNotNull(baronPit, dragonPit) + others
    }

    /** Larves del Buit que queden vives (es dibuixen com una sola icona amb el número). */
    val voidGrubsAlive: Int get() = monsters.count { it.kind == MonsterKind.VOIDGRUB && it.alive }
}

/** Carril d'una estructura de l'id de GRID (`blue-turret-top-1` → «top»), o `null` (nexe, torres del nexe). */
fun structureLane(id: String): String? = id.split('-').firstOrNull { it in setOf("top", "mid", "bot") }

/**
 * Versió de Data Dragon d'una icona (`…/cdn/16.20.1/img/champion/Ahri.png` → «16.20.1»), per baixar
 * la imatge del minimapa de la mateixa versió. `null` si l'adreça no en té.
 */
fun ddragonVersion(url: String): String? = DDRAGON_VERSION.find(url)?.groupValues?.get(1)

private val DDRAGON_VERSION = Regex("""/cdn/(\d+\.\d+\.\d+)/""")

