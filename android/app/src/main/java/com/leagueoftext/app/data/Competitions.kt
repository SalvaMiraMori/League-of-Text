package com.leagueoftext.app.data

import java.time.Instant

/**
 * Competicions (pestanya «Competicions»): una edició d'una lliga o torneig («Worlds 2026») amb les
 * seves fases. Les calcula el backend (`backend/src/leagueoftext/competitions.py`) a
 * `Competitions/{id}` i `Competitions/{id}/Teams/{teamId}`.
 */
enum class CompetitionState(val firestoreValue: String) {
    UPCOMING("upcoming"),
    ONGOING("ongoing"),
    COMPLETED("completed");

    companion object {
        fun from(value: String?): CompetitionState = entries.firstOrNull { it.firestoreValue == value } ?: UPCOMING
    }
}

/** Format d'una fase: com es mostra la classificació. */
enum class PhaseFormat(val firestoreValue: String) {
    /** Fase suïssa (Worlds, MSI): taula amb el balanç i qui s'ha classificat o ha quedat eliminat. */
    SWISS("swiss"),
    /** Lliga regular o grups: taula de victòries i derrotes. */
    GROUPS("groups"),
    /** Eliminatòries: quadre per rondes. */
    BRACKET("bracket"),
    /** Doble eliminació (Play-In de Worlds): quadre de guanyadors, de perdedors i partit decisiu. */
    DOUBLE_ELIMINATION("double_elimination");

    val isBracket: Boolean get() = this == BRACKET || this == DOUBLE_ELIMINATION

    companion object {
        fun from(value: String?): PhaseFormat = entries.firstOrNull { it.firestoreValue == value } ?: GROUPS
    }
}

enum class PhaseState(val firestoreValue: String) {
    UPCOMING("upcoming"),
    ONGOING("ongoing"),
    LIVE("live"),
    COMPLETED("completed");

    companion object {
        fun from(value: String?): PhaseState = entries.firstOrNull { it.firestoreValue == value } ?: UPCOMING
    }
}

enum class StandingStatus { QUALIFIED, ELIMINATED;

    companion object {
        fun from(value: String?): StandingStatus? = when (value) {
            "qualified" -> QUALIFIED
            "eliminated" -> ELIMINATED
            else -> null
        }
    }
}

/** Una fila de la classificació d'una fase. */
data class Standing(
    val team: Team,
    val rank: Int,
    val matchWins: Int,
    val matchLosses: Int,
    val gameWins: Int,
    val gameLosses: Int,
    val status: StandingStatus? = null,
) {
    val record: String get() = "$matchWins-$matchLosses"
    val gameRecord: String get() = "$gameWins-$gameLosses"
    val gameDiff: Int get() = gameWins - gameLosses
}

/** Un equip en un partit del quadre, amb les partides que ha guanyat. */
data class BracketSlot(val team: Team, val wins: Int)

/** Partit del quadre d'eliminatòries. */
data class BracketMatch(
    val matchId: String,
    val startTime: Instant?,
    val state: MatchState,
    val bestOf: Int,
    val winnerId: String?,
    val slots: List<BracketSlot>,
) {
    val top: BracketSlot get() = slots.getOrElse(0) { BracketSlot(Team.TBD, 0) }
    val bottom: BracketSlot get() = slots.getOrElse(1) { BracketSlot(Team.TBD, 0) }
}

/** Part del quadre on va una ronda. */
enum class BracketSection { UPPER, LOWER, FINAL,
    /** Grup d'una ronda de la fase suïssa: [BracketRound.name] és el balanç dels equips («1-0»). */
    SWISS;

    companion object {
        fun from(value: String?): BracketSection = when (value) {
            "lower" -> LOWER
            "final" -> FINAL
            "swiss" -> SWISS
            else -> UPPER
        }
    }
}

/**
 * Ronda del quadre. [name]: `final`, `semifinals`, `quarterfinals`, `round_of_16`… o `round_N` en una
 * eliminatòria directa; `upper_N`, `lower_N` i `final` en una doble eliminació; el balanç dels equips
 * («1-0») en un grup de la fase suïssa. [column]: columna (la ronda a la fase suïssa) on
 * es dibuixa (des d'1); 0 si el backend no la dona (es fa servir l'ordre).
 */
data class BracketRound(
    val name: String,
    val matches: List<BracketMatch>,
    val section: BracketSection = BracketSection.UPPER,
    val column: Int = 0,
)

data class Phase(
    val id: String,
    val name: String,
    val format: PhaseFormat,
    val state: PhaseState,
    val startTime: Instant?,
    val endTime: Instant?,
    val matches: Int,
    val completedMatches: Int,
    val standings: List<Standing>,
    val rounds: List<BracketRound>,
)

data class Competition(
    val id: String,
    val name: String,
    val league: League?,
    val startTime: Instant?,
    val endTime: Instant?,
    val state: CompetitionState,
    /** Hi ha algun partit en directe ara mateix. */
    val live: Boolean,
    val liveMatches: Int,
    val matches: Int,
    val completedMatches: Int,
    val currentPhaseId: String?,
    val phases: List<Phase>,
    val teams: List<Team>,
) {
    /** Competició en curs: ha començat i encara queden partits (o se'n juga algun ara). */
    val isActive: Boolean get() = live || state == CompetitionState.ONGOING

    val currentPhase: Phase? get() = phases.firstOrNull { it.id == currentPhaseId } ?: phases.lastOrNull()

    fun phase(id: String?): Phase? = phases.firstOrNull { it.id == id }
}

/** Freqüència d'un «primer» (primera sang, primer drac…): [count] de [games] partides amb dades. */
data class FirstRate(val count: Int = 0, val games: Int = 0, val rate: Double = 0.0) {
    val known: Boolean get() = games > 0
}

/**
 * Part que s'ha endut l'equip d'un objectiu a les seves partides: [count] de [total] (p. ex. 2 dels 3
 * barons que s'han fet a les seves partides) i [rate], 0-1.
 */
data class Share(val count: Int = 0, val total: Int = 0, val rate: Double = 0.0) {
    val known: Boolean get() = total > 0
}

/** Campió que ha jugat un jugador a la competició. */
data class ChampionUsage(val champion: String, val image: String, val games: Int, val wins: Int)

data class PlayerCompetitionStats(
    val playerId: String,
    val name: String,
    val role: String,
    val games: Int,
    val wins: Int,
    val kills: Int,
    val deaths: Int,
    val assists: Int,
    val kda: Double,
    /** Mitjana del percentatge (0-100) de participació en kills. */
    val killParticipation: Double,
    val csPerMin: Double,
    val goldPerMin: Int,
    val visionScore: Double,
    val champions: List<ChampionUsage>,
) {
    val roleLabel: String get() = positionLabel(role)

    /** K/M/A mitjans per partida: «3.2 / 1.8 / 6.0». */
    fun averageKda(): Triple<Double, Double, Double> =
        if (games == 0) Triple(0.0, 0.0, 0.0) else Triple(kills.toDouble() / games, deaths.toDouble() / games, assists.toDouble() / games)
}

data class TeamCompetitionStats(
    val team: Team,
    val matches: Int,
    val matchWins: Int,
    val games: Int,
    val wins: Int,
    /** 0-1. */
    val winRate: Double,
    val blueGames: Int,
    val blueWins: Int,
    val redGames: Int,
    val redWins: Int,
    /** Durada mitjana de les partides, en segons. */
    val avgDuration: Int,
    val killsPerGame: Double,
    val deathsPerGame: Double,
    val goldPerMin: Int,
    val towersPerGame: Double,
    val dragonsPerGame: Double,
    val baronsPerGame: Double,
    val firstBlood: FirstRate,
    val firstTower: FirstRate,
    val firstDragon: FirstRate,
    val firstBaron: FirstRate,
    /** Percentatge dels barons de les seves partides que ha fet l'equip (`baronShare` del backend). */
    val baronShare: Share = Share(),
    val players: List<PlayerCompetitionStats>,
) {
    val losses: Int get() = games - wins
    val matchLosses: Int get() = matches - matchWins
}

/**
 * Columna de la taula d'equips (pestanya «Equips»), per la qual es pot ordenar. [higherIsBetter]
 * decideix l'ordre en triar-la (les morts i la durada, de menys a més). [firsts]: només té sentit si
 * GRID ha donat els «primers».
 */
enum class TeamMetric(val higherIsBetter: Boolean = true, val firsts: Boolean = false) {
    /** Balanç de partides (V-D): s'ordena per victòries. */
    RECORD,
    WIN_RATE,
    GOLD_PER_MIN,
    KILLS,
    DEATHS(higherIsBetter = false),
    AVG_DURATION(higherIsBetter = false),
    TOWERS,
    DRAGONS,
    BARONS,
    FIRST_BLOOD(firsts = true),
    FIRST_TOWER(firsts = true),
    FIRST_DRAGON(firsts = true),
    /** Percentatge dels barons de les seves partides que ha fet l'equip. */
    BARON_SHARE;

    fun value(stats: TeamCompetitionStats): Double = when (this) {
        RECORD -> stats.wins.toDouble()
        WIN_RATE -> stats.winRate
        GOLD_PER_MIN -> stats.goldPerMin.toDouble()
        KILLS -> stats.killsPerGame
        DEATHS -> stats.deathsPerGame
        AVG_DURATION -> stats.avgDuration.toDouble()
        TOWERS -> stats.towersPerGame
        DRAGONS -> stats.dragonsPerGame
        BARONS -> stats.baronsPerGame
        FIRST_BLOOD -> stats.firstBlood.rate
        FIRST_TOWER -> stats.firstTower.rate
        FIRST_DRAGON -> stats.firstDragon.rate
        BARON_SHARE -> stats.baronShare.rate
    }
}

/** Una fila de la taula d'equips: l'equip i, si ja ha jugat alguna partida, les seves estadístiques. */
data class TeamRow(val team: Team, val stats: TeamCompetitionStats?) {
    val hasStats: Boolean get() = stats != null && stats.games > 0
}

/** Ordre de la taula d'equips: alfabètic ([metric] `null`) o per una columna, de més a menys o al revés. */
data class TeamSort(val metric: TeamMetric? = null, val descending: Boolean = true) {

    /**
     * Ordre en tocar la capçalera de [column]: una columna nova s'ordena del millor al pitjor
     * ([TeamMetric.higherIsBetter]) i la mateixa columna inverteix el sentit. `null` (la columna
     * «Equip») torna a l'ordre alfabètic.
     */
    fun toggle(column: TeamMetric?): TeamSort = when {
        column == null -> TeamSort()
        column == metric -> copy(descending = !descending)
        else -> TeamSort(column, descending = column.higherIsBetter)
    }

    /**
     * Files ordenades: per ordre alfabètic del codi o, amb una columna, pel seu valor (a igualtat, per
     * ordre alfabètic); els equips que encara no han jugat van al final, per ordre alfabètic.
     */
    fun apply(rows: List<TeamRow>): List<TeamRow> {
        val alphabetical = compareBy<TeamRow> { it.team.code.lowercase() }.thenBy { it.team.name.lowercase() }
        val column = metric ?: return rows.sortedWith(alphabetical)
        val (played, rest) = rows.partition { it.hasStats }
        val byValue: Comparator<TeamRow> =
            if (descending) compareByDescending { column.value(it.stats!!) } else compareBy { column.value(it.stats!!) }
        return played.sortedWith(byValue.then(alphabetical)) + rest.sortedWith(alphabetical)
    }
}

/**
 * Totes les files de la taula d'equips: els equips de la competició i els que tenen estadístiques
 * (encara que no surtin a la llista), sense repetir-ne cap.
 */
fun teamRows(teams: List<Team>, stats: List<TeamCompetitionStats>): List<TeamRow> {
    val byId = stats.associateBy { it.team.id }
    val listed = teams.filter { !it.isTbd }.map { TeamRow(it, byId[it.id]) }
    val extra = stats.filter { s -> listed.none { it.team.id == s.team.id } }.map { TeamRow(it.team, it) }
    return listed + extra
}

/**
 * Lectura dels documents de competicions. Treballa amb mapes (el contingut del document) perquè es
 * pugui provar sense Firestore.
 */
internal object CompetitionParsers {

    fun competition(id: String, map: Map<*, *>): Competition = Competition(
        id = map.string("id").ifBlank { id },
        name = map.string("name").ifBlank { id },
        league = (map["league"] as? Map<*, *>)?.let { league ->
            val name = league.string("name")
            if (name.isBlank()) null
            else League(id = "", name = name, slug = league.string("slug"), image = league.string("image").replace("http:", "https:"))
        },
        startTime = FirestoreParsers.parseInstant(map["startTime"] as? String),
        endTime = FirestoreParsers.parseInstant(map["endTime"] as? String),
        state = CompetitionState.from(map["state"] as? String),
        live = map["live"] as? Boolean ?: false,
        liveMatches = map.int("liveMatches"),
        matches = map.int("matches"),
        completedMatches = map.int("completedMatches"),
        currentPhaseId = map["currentPhaseId"] as? String,
        phases = map.maps("phases").map(::phase),
        teams = map.maps("teams").map(::team),
    )

    fun phase(map: Map<*, *>): Phase = Phase(
        id = map.string("id"),
        name = map.string("name"),
        format = PhaseFormat.from(map["format"] as? String),
        state = PhaseState.from(map["state"] as? String),
        startTime = FirestoreParsers.parseInstant(map["startTime"] as? String),
        endTime = FirestoreParsers.parseInstant(map["endTime"] as? String),
        matches = map.int("matches"),
        completedMatches = map.int("completedMatches"),
        standings = map.maps("standings").map { row ->
            Standing(
                team = team(row),
                rank = row.int("rank"),
                matchWins = row.int("matchWins"),
                matchLosses = row.int("matchLosses"),
                gameWins = row.int("gameWins"),
                gameLosses = row.int("gameLosses"),
                status = StandingStatus.from(row["status"] as? String),
            )
        },
        rounds = map.maps("rounds").map { round ->
            BracketRound(
                name = round.string("name"),
                matches = round.maps("matches").map(::bracketMatch),
                section = BracketSection.from(round["section"] as? String),
                column = round.int("column"),
            )
        },
    )

    private fun bracketMatch(map: Map<*, *>): BracketMatch = BracketMatch(
        matchId = map.string("matchId"),
        startTime = FirestoreParsers.parseInstant(map["startTime"] as? String),
        state = MatchState.from(map["state"] as? String),
        bestOf = map.int("bestOf").coerceAtLeast(1),
        winnerId = map["winnerId"] as? String,
        slots = map.maps("teams").map { BracketSlot(team(it), it.int("wins")) },
    )

    fun team(map: Map<*, *>): Team {
        val name = map.string("name")
        val code = map.string("code")
        if (map.string("id").isBlank() || code.equals("TBD", ignoreCase = true)) return Team.TBD
        return Team(
            id = map.string("id"),
            code = code.ifBlank { name.take(3).uppercase() },
            name = name.ifBlank { code },
            image = map.string("image").replace("http:", "https:"),
        )
    }

    fun teamStats(map: Map<*, *>): TeamCompetitionStats = TeamCompetitionStats(
        team = team(map),
        matches = map.int("matches"),
        matchWins = map.int("matchWins"),
        games = map.int("games"),
        wins = map.int("wins"),
        winRate = map.double("winRate"),
        blueGames = map.int("blueGames"),
        blueWins = map.int("blueWins"),
        redGames = map.int("redGames"),
        redWins = map.int("redWins"),
        avgDuration = map.int("avgDuration"),
        killsPerGame = map.double("killsPerGame"),
        deathsPerGame = map.double("deathsPerGame"),
        goldPerMin = map.int("goldPerMin"),
        towersPerGame = map.double("towersPerGame"),
        dragonsPerGame = map.double("dragonsPerGame"),
        baronsPerGame = map.double("baronsPerGame"),
        firstBlood = firstRate(map["firstBlood"]),
        firstTower = firstRate(map["firstTower"]),
        firstDragon = firstRate(map["firstDragon"]),
        firstBaron = firstRate(map["firstBaron"]),
        baronShare = (map["baronShare"] as? Map<*, *>)?.let { Share(it.int("count"), it.int("total"), it.double("rate")) } ?: Share(),
        players = map.maps("players").map(::playerStats),
    )

    private fun firstRate(value: Any?): FirstRate {
        val map = value as? Map<*, *> ?: return FirstRate()
        return FirstRate(map.int("count"), map.int("games"), map.double("rate"))
    }

    private fun playerStats(map: Map<*, *>) = PlayerCompetitionStats(
        playerId = map.string("playerId"),
        name = map.string("name"),
        role = map.string("role"),
        games = map.int("games"),
        wins = map.int("wins"),
        kills = map.int("kills"),
        deaths = map.int("deaths"),
        assists = map.int("assists"),
        kda = map.double("kda"),
        killParticipation = map.double("killParticipation"),
        csPerMin = map.double("csPerMin"),
        goldPerMin = map.int("goldPerMin"),
        visionScore = map.double("visionScore"),
        champions = map.maps("champions").map {
            ChampionUsage(it.string("champion"), it.string("image"), it.int("games"), it.int("wins"))
        },
    )

    private fun Map<*, *>.string(key: String): String = (this[key] as? String).orEmpty()
    private fun Map<*, *>.int(key: String): Int = (this[key] as? Number)?.toInt() ?: 0
    private fun Map<*, *>.double(key: String): Double = (this[key] as? Number)?.toDouble() ?: 0.0
    private fun Map<*, *>.maps(key: String): List<Map<*, *>> = (this[key] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
}

/**
 * Un equip seguit a la pestanya «Seguint»: l'equip i la competició que més interessa (es mostra al
 * costat del nom). [team] és `null` si encara no se'n tenen dades (ni pàgina d'equip ni cap
 * competició); [profile], la seva pàgina (`Teams/{id}`) si el backend ja l'ha calculada.
 */
data class FollowedTeam(
    val teamId: String,
    val team: Team?,
    val competition: Competition?,
    val profile: TeamProfile? = null,
)

/**
 * Equips seguits, per ordre alfabètic, cadascun amb la competició que més interessa: la que té un
 * partit en directe, si no una en curs, si no la més recent. Les dades de l'equip surten de la
 * competició o, si no n'hi ha, de la seva pàgina ([profiles]). Els que no se'n sap res van al final.
 */
fun followedTeams(
    teamIds: Set<String>,
    competitions: List<Competition>,
    profiles: List<TeamProfile> = emptyList(),
): List<FollowedTeam> {
    val preference = compareByDescending<Competition> { it.live }
        .thenByDescending { it.isActive }
        .thenByDescending { it.endTime ?: it.startTime }
    val ordered = competitions.sortedWith(preference)
    // També pels àlies: un equip seguit amb un id antic troba la seva pàgina.
    val byId = profiles.flatMap { profile -> profile.ids.map { it to profile } }.toMap()
    return teamIds.map { id ->
        val competition = ordered.firstOrNull { c -> c.teams.any { it.id == id } }
        val profile = byId[id]
        FollowedTeam(id, competition?.teams?.firstOrNull { it.id == id } ?: profile?.team, competition, profile)
    }.sortedWith(compareBy<FollowedTeam> { it.team == null }.thenBy { it.team?.code?.lowercase() ?: it.teamId })
}

/**
 * Partit que surt a «Seguint»: el segueix directament (campaneta) o juga un equip seguit o és d'una
 * competició seguida. Per tots tres casos arriben les notificacions (vegeu [SubscriptionRepository]).
 */
fun isFollowedMatch(match: Match, matchIds: Set<String>, teamIds: Set<String>, competitionIds: Set<String>): Boolean =
    match.id in matchIds ||
        (match.competitionId.isNotBlank() && match.competitionId in competitionIds) ||
        match.teams.any { !it.isTbd && it.id in teamIds }
