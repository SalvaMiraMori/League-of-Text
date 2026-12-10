package com.leagueoftext.app.data

import java.time.Instant

/**
 * Pestanya «Equips» (punt 12 del full de ruta): els equips classificats per regió i la pàgina de
 * cada equip. Les calcula el backend (`backend/src/leagueoftext/teams.py`) a `Teams/{teamId}`;
 * l'historial de partits són els `Matches` amb `teamIds` que contenen l'equip.
 */
enum class Region(val id: String, val label: String) {
    LCK("lck", "LCK"),
    LPL("lpl", "LPL"),
    LEC("lec", "LEC"),
    LCS("lcs", "LCS"),
    LCP("lcp", "LCP"),
    CBLOL("cblol", "CBLOL"),
    /** Regió desconeguda («Altres regions» a l'app): sempre l'última. */
    OTHER("other", "");

    companion object {
        fun from(id: String?): Region = entries.firstOrNull { it.id == id } ?: OTHER
    }
}

/** Una competició on ha jugat l'equip (per obrir les seves estadístiques en aquella competició). */
data class CompetitionRef(val id: String, val name: String)

/** Balanç de l'equip en els partits acabats de totes les competicions. */
data class TeamRecord(val matches: Int = 0, val matchWins: Int = 0, val games: Int = 0, val wins: Int = 0) {
    val matchLosses: Int get() = matches - matchWins
    val losses: Int get() = games - wins
}

/**
 * Jugador de la plantilla: els que han jugat alguna partida de l'equip a la competició més recent.
 * [current]: ha jugat l'última partida (titular). [champions]: els més jugats.
 */
data class RosterPlayer(
    val playerId: String,
    val name: String,
    val role: String,
    val games: Int,
    val wins: Int,
    val current: Boolean,
    val champions: List<ChampionUsage>,
) {
    val roleLabel: String get() = positionLabel(role)
}

/** Document `Teams/{teamId}`: dades de l'equip per a la pestanya Equips i la seva pàgina. */
data class TeamProfile(
    val team: Team,
    /** Colors de GRID en hexadecimal (`#b69419`); `null` si no se saben. */
    val color: String? = null,
    val colorSecondary: String? = null,
    val region: Region = Region.OTHER,
    val record: TeamRecord = TeamRecord(),
    val roster: List<RosterPlayer> = emptyList(),
    /** Competició d'on surt la plantilla. */
    val rosterCompetition: CompetitionRef? = null,
    /** Competicions on ha jugat, de la més recent a la més antiga. */
    val competitions: List<CompetitionRef> = emptyList(),
    val live: Boolean = false,
    val lastMatchTime: Instant? = null,
    val nextMatchTime: Instant? = null,
    /**
     * Altres ids del mateix equip (p. ex. els de l'API de LoL Esports dels partits antics): els seus
     * partits també són de l'equip, però no tenen document propi.
     */
    val aliases: List<String> = emptyList(),
) {
    val id: String get() = team.id

    /** Tots els ids de l'equip, el principal primer (per buscar-ne els partits). */
    val ids: List<String> get() = listOf(id) + aliases.filter { it != id }

    fun hasId(teamId: String): Boolean = teamId == id || teamId in aliases

    /** Color principal com a ARGB, o `null` si no n'hi ha (o no és vàlid). */
    val colorArgb: Long? get() = parseHexColor(color)
    val colorSecondaryArgb: Long? get() = parseHexColor(colorSecondary)
}

/** Els equips d'una regió, per ordre alfabètic del codi. */
data class RegionGroup(val region: Region, val teams: List<TeamProfile>)

/**
 * Equips agrupats per regió, en l'ordre de [Region] (LCK, LPL, LEC, LCS, LCP, CBLOL i, al final, la
 * resta). Sense els grups buits. Si [region] no és `null`, només aquella regió.
 */
fun groupByRegion(teams: List<TeamProfile>, region: Region? = null): List<RegionGroup> =
    teams.filter { region == null || it.region == region }
        .groupBy { it.region }
        .toSortedMap(compareBy { it.ordinal })
        .map { (key, list) -> RegionGroup(key, list.sortedWith(compareBy({ it.team.code.lowercase() }, { it.team.name.lowercase() }))) }

/** Regions que tenen algun equip, en ordre (per als xips de filtre). */
fun regionsOf(teams: List<TeamProfile>): List<Region> = teams.map { it.region }.distinct().sortedBy { it.ordinal }

/**
 * Pàgina d'un equip quan el backend encara no l'ha calculada: les dades bàsiques de l'equip del seu
 * partit més recent (així la pàgina s'obre igualment i mostra els partits).
 */
fun fallbackProfile(teamId: String, matches: List<Match>): TeamProfile? =
    matches.sortedByDescending { it.startTime }
        .flatMap { it.teams }
        .firstOrNull { it.id == teamId && !it.isTbd }
        ?.let { TeamProfile(team = it, live = matches.any { m -> m.state == MatchState.LIVE }) }

/** `#b69419` o `b69419` (també amb transparència, `#80b69419`) → ARGB. `null` si no és un color. */
fun parseHexColor(hex: String?): Long? {
    val digits = hex?.trim()?.removePrefix("#") ?: return null
    if (!digits.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
    return when (digits.length) {
        6 -> 0xFF000000L or digits.toLong(16)
        8 -> digits.toLong(16)
        else -> null
    }
}

/** Lectura dels documents `Teams/{teamId}`. Treballa amb mapes perquè es pugui provar sense Firestore. */
internal object TeamParsers {

    fun profile(id: String, map: Map<*, *>): TeamProfile? {
        val team = CompetitionParsers.team(HashMap<Any?, Any?>(map).apply { put("id", map.string("id").ifBlank { id }) })
        if (team.isTbd) return null
        return TeamProfile(
            team = team,
            color = map.string("color").ifBlank { null },
            colorSecondary = map.string("colorSecondary").ifBlank { null },
            region = Region.from((map["region"] as? Map<*, *>)?.get("id") as? String),
            record = (map["record"] as? Map<*, *>)?.let {
                TeamRecord(it.int("matches"), it.int("matchWins"), it.int("games"), it.int("wins"))
            } ?: TeamRecord(),
            roster = map.maps("roster").map { player ->
                RosterPlayer(
                    playerId = player.string("playerId"),
                    name = player.string("name"),
                    role = player.string("role"),
                    games = player.int("games"),
                    wins = player.int("wins"),
                    current = player["current"] as? Boolean ?: false,
                    champions = player.maps("champions").map {
                        ChampionUsage(it.string("champion"), it.string("image"), it.int("games"), it.int("wins"))
                    },
                )
            },
            rosterCompetition = (map["rosterCompetition"] as? Map<*, *>)?.let(::competitionRef),
            competitions = map.maps("competitions").mapNotNull(::competitionRef),
            live = map["live"] as? Boolean ?: false,
            lastMatchTime = FirestoreParsers.parseInstant(map["lastMatchTime"] as? String),
            nextMatchTime = FirestoreParsers.parseInstant(map["nextMatchTime"] as? String),
            aliases = (map["aliases"] as? List<*>)?.mapNotNull { (it as? String)?.takeIf(String::isNotBlank) }.orEmpty(),
        )
    }

    private fun competitionRef(map: Map<*, *>): CompetitionRef? {
        val id = map.string("id")
        return if (id.isBlank()) null else CompetitionRef(id, map.string("name").ifBlank { id })
    }

    private fun Map<*, *>.string(key: String): String = (this[key] as? String).orEmpty()
    private fun Map<*, *>.int(key: String): Int = (this[key] as? Number)?.toInt() ?: 0
    private fun Map<*, *>.maps(key: String): List<Map<*, *>> = (this[key] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
}
