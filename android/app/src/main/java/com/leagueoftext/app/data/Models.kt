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
) {
    val team1: Team get() = teams.getOrElse(0) { Team.TBD }
    val team2: Team get() = teams.getOrElse(1) { Team.TBD }
    val hasScore: Boolean get() = score.values.any { it > 0 } || state != MatchState.SCHEDULED
    fun wins(team: Team): Int = score[team.id] ?: 0
    val title: String get() = "${team1.code} vs ${team2.code}"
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
) {
    val goldLabel: String get() = String.format(java.util.Locale.ROOT, "%.1fk", gold / 1000.0)
}

data class GameStats(val blue: TeamStats, val red: TeamStats)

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
)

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
    BARON, DRAGON, ELDER, SOUL, PAUSE, UNPAUSE, OTHER;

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
            "dragon" -> DRAGON
            "elder" -> ELDER
            "soul" -> SOUL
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
                "baron" in t -> BARON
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
