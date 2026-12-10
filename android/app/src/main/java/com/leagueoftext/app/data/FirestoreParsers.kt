package com.leagueoftext.app.data

import com.google.firebase.firestore.DocumentSnapshot
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Conversió de documents de Firestore a models.
 *
 * Es llegeix camp a camp (sense `toObject`) i amb valors per defecte, perquè una dada
 * inesperada no faci petar l'app (la versió anterior feia `as String` a tot arreu).
 * També s'accepta el format antic de les notificacions (blueTeamKills, redTeamGold...).
 */
internal object FirestoreParsers {

    fun match(doc: DocumentSnapshot): Match? {
        val startTime = parseInstant(doc.getString("startTime")) ?: return null
        val teams = (doc.get("teams") as? List<*>)
            ?.mapNotNull { item -> (item as? Map<*, *>)?.let { team(it) } }
            ?: emptyList()
        val score = (doc.get("score") as? Map<*, *>)
            ?.entries
            ?.mapNotNull { entry ->
                val key = entry.key as? String ?: return@mapNotNull null
                key to ((entry.value as? Number)?.toInt() ?: 0)
            }
            ?.toMap()
            ?: emptyMap()
        val bestOf = (doc.getLong("bestOf") ?: doc.getLong("numberOfGames") ?: 1L).toInt()
        return Match(
            id = doc.getString("esportsMatchId") ?: doc.id,
            state = MatchState.from(doc.getString("state")),
            startTime = startTime,
            bestOf = bestOf,
            blockName = doc.getString("blockName").orEmpty(),
            league = (doc.get("league") as? Map<*, *>)?.let { league(it) },
            teams = teams,
            score = score,
            winnerId = doc.getString("winnerId"),
            competitionId = doc.getString("competitionId").orEmpty(),
            phaseId = ((doc.get("phase") as? Map<*, *>)?.get("id") as? String).orEmpty(),
            headToHead = (doc.get("headToHead") as? Map<*, *>)?.let(::headToHead),
        )
    }

    /** `headToHead{matches, wins{teamId: n}}` dels partits pròxims. */
    internal fun headToHead(map: Map<*, *>): HeadToHead = HeadToHead(
        matches = (map["matches"] as? Number)?.toInt() ?: 0,
        wins = (map["wins"] as? Map<*, *>)?.entries
            ?.mapNotNull { (key, value) -> (key as? String)?.let { it to ((value as? Number)?.toInt() ?: 0) } }
            ?.toMap()
            .orEmpty(),
    )

    private fun team(map: Map<*, *>): Team {
        val name = map.string("name")
        if (name.isBlank()) return Team.TBD
        return Team(
            id = map.string("id"),
            code = map.string("code").ifBlank { name.take(3).uppercase() },
            name = name,
            image = map.string("image").replace("http:", "https:"),
        )
    }

    private fun league(map: Map<*, *>): League? {
        val name = map.string("name")
        if (name.isBlank()) return null
        return League(
            id = map.string("id"),
            name = name,
            slug = map.string("slug"),
            image = map.string("image").replace("http:", "https:"),
        )
    }

    fun game(doc: DocumentSnapshot): Game = Game(
        id = doc.getString("esportsGameId") ?: doc.id,
        number = (doc.getLong("number") ?: 0L).toInt(),
        state = GameState.from(doc.getString("state")),
        winnerId = doc.getString("winnerId"),
        blueTeam = doc.getString("blueTeam").orEmpty(),
        redTeam = doc.getString("redTeam").orEmpty(),
        blueTeamId = doc.getString("blueTeamId"),
        redTeamId = doc.getString("redTeamId"),
        playingSeconds = (doc.get("playingSeconds") as? Number)?.toInt() ?: 0,
        paused = doc.getBoolean("paused") ?: false,
        stats = (doc.get("stats") as? Map<*, *>)?.let { gameStats(it) },
        draft = (doc.get("draft") as? Map<*, *>)?.let { draft(it) },
        players = (doc.get("players") as? Map<*, *>)?.let { players(it) },
        goldTimeline = goldTimeline(doc.get("goldTimeline") as? List<*>),
        map = (doc.get("map") as? Map<*, *>)?.let { gameMap(it) },
    )

    /** Camp `goldTimeline` del joc: `[{seconds, blue, red}, ...]` (vegeu `Game._record_gold` al backend). */
    fun goldTimeline(list: List<*>?): List<GoldPoint> = list
        ?.mapNotNull { item ->
            (item as? Map<*, *>)?.let { GoldPoint(it.int("seconds"), it.int("blue"), it.int("red")) }
        }
        ?.sortedBy { it.seconds }
        .orEmpty()

    /** Camp `draft` del joc (vegeu `grid.draft_from_game` al backend). */
    fun draft(map: Map<*, *>): Draft? {
        val blue = (map["blue"] as? Map<*, *>)?.let { draftTeam(it) } ?: return null
        val red = (map["red"] as? Map<*, *>)?.let { draftTeam(it) } ?: return null
        return Draft(
            patch = map.string("patch"),
            complete = map["complete"] as? Boolean ?: false,
            blue = blue,
            red = red,
        )
    }

    private fun draftTeam(map: Map<*, *>) = DraftTeam(
        teamId = map.string("teamId"),
        // Els primers drafts desaven els bans només amb el nom: s'accepten totes dues formes.
        bans = (map["bans"] as? List<*>)?.map { item ->
            when (item) {
                is Map<*, *> -> DraftBan(item.string("champion"), item.string("image"))
                else -> DraftBan(item as? String ?: "")
            }
        } ?: emptyList(),
        picks = (map["picks"] as? List<*>)
            ?.mapNotNull { item ->
                (item as? Map<*, *>)?.let {
                    DraftPick(it.string("champion"), it.string("player"), it.string("role"), it.string("image"))
                }
            }
            ?: emptyList(),
    )

    /**
     * Camp `map` del joc o d'una notificació (vegeu `grid.map_from_game` al backend). `null` si no
     * hi ha cap estructura, monstre ni jugador amb posició.
     */
    fun gameMap(map: Map<*, *>): GameMap? {
        fun items(key: String) = (map[key] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
        val bounds = (map["bounds"] as? Map<*, *>)?.let { b ->
            val minX = (b["minX"] as? Number)?.toFloat()
            val minY = (b["minY"] as? Number)?.toFloat()
            val maxX = (b["maxX"] as? Number)?.toFloat()
            val maxY = (b["maxY"] as? Number)?.toFloat()
            if (minX != null && minY != null && maxX != null && maxY != null && maxX > minX && maxY > minY) {
                MapBounds(minX, minY, maxX, maxY)
            } else {
                null
            }
        } ?: MapBounds.SUMMONERS_RIFT
        val structures = items("structures").map {
            MapStructure(
                id = it.string("id"),
                type = StructureType.from(it["type"] as? String),
                side = side(it["side"] as? String),
                x = it.int("x"),
                y = it.int("y"),
                destroyed = it["destroyed"] as? Boolean ?: false,
                health = it.int("health"),
                maxHealth = it.int("maxHealth"),
                respawnIn = it.int("respawnIn"),
            )
        }
        val monsters = items("monsters").map {
            MapMonster(it.string("id"), it.int("x"), it.int("y"), it["alive"] as? Boolean ?: false, it.int("respawnIn"))
        }
        val players = items("players").mapNotNull {
            val team = side(it["side"] as? String) ?: return@mapNotNull null
            MapPlayer(it.string("playerId"), team, it.int("x"), it.int("y"), it["alive"] as? Boolean ?: true, it.int("respawnIn"))
        }
        if (structures.isEmpty() && monsters.isEmpty() && players.isEmpty()) return null
        return GameMap(bounds, structures, monsters, players)
    }

    private fun side(value: String?): EventSide? = when (value) {
        "blue" -> EventSide.BLUE
        "red" -> EventSide.RED
        else -> null
    }

    /** Camp `players` del joc o d'una notificació (vegeu `grid.players_from_game` al backend). */
    fun players(map: Map<*, *>): GamePlayers? {
        fun side(key: String) = (map[key] as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.let(::playerStats) }.orEmpty()
        val players = GamePlayers(side("blue"), side("red"))
        return players.takeIf { it.blue.isNotEmpty() || it.red.isNotEmpty() }
    }

    private fun playerStats(map: Map<*, *>) = PlayerStats(
        playerId = map.string("playerId"),
        player = map.string("player"),
        champion = map.string("champion"),
        image = map.string("image"),
        role = map.string("role"),
        kills = map.int("kills"),
        deaths = map.int("deaths"),
        assists = map.int("assists"),
        level = map.int("level").coerceAtLeast(1),
        gold = map.int("gold"),
        netWorth = map.int("netWorth"),
        items = (map["items"] as? List<*>)?.mapNotNull { item ->
            (item as? Map<*, *>)?.let { PlayerItem(it.string("name"), it.string("image")) }
        }.orEmpty(),
        kda = map.double("kda"),
        killParticipation = map.double("killParticipation"),
        visionScore = map.double("visionScore"),
        cs = map.int("cs"),
        alive = map["alive"] as? Boolean ?: true,
        respawnIn = map.int("respawnIn"),
        health = map.int("health"),
        maxHealth = map.int("maxHealth"),
        // Firestore desa les claus dels mapes com a text: {"2": 1, "3": 1}.
        multikills = (map["multikills"] as? Map<*, *>)?.entries?.mapNotNull { entry ->
            val size = (entry.key as? String)?.toIntOrNull() ?: return@mapNotNull null
            val count = (entry.value as? Number)?.toInt() ?: 0
            if (count > 0) size to count else null
        }?.toMap().orEmpty(),
    )

    fun event(doc: DocumentSnapshot): GameEvent {
        val text = doc.getString("text").orEmpty().trim()
        val playingTime = doc.getString("playingTime") ?: doc.id
        val seq = (doc.get("seq") as? Number)?.toInt()
        val stats = (doc.get("stats") as? Map<*, *>)?.let { gameStats(it) } ?: legacyStats(doc)
        return GameEvent(
            id = doc.id,
            // Les notificacions antigues no tenen seq: s'ordenen pel temps de joc.
            order = seq ?: clockToSeconds(playingTime),
            type = EventType.from(doc.getString("type"), text),
            text = text,
            playingTime = playingTime,
            side = when (doc.getString("side")) {
                "blue" -> EventSide.BLUE
                "red" -> EventSide.RED
                else -> null
            },
            blueTeam = doc.getString("blueSideTeam").orEmpty(),
            redTeam = doc.getString("redSideTeam").orEmpty(),
            stats = stats,
            players = (doc.get("players") as? Map<*, *>)?.let { players(it) },
            playingSeconds = (doc.get("playingSeconds") as? Number)?.toInt() ?: clockToSeconds(playingTime),
            map = (doc.get("map") as? Map<*, *>)?.let { gameMap(it) },
        )
    }

    private fun gameStats(map: Map<*, *>): GameStats? {
        val blue = (map["blue"] as? Map<*, *>)?.let { teamStats(it) } ?: return null
        val red = (map["red"] as? Map<*, *>)?.let { teamStats(it) } ?: return null
        return GameStats(blue, red)
    }

    internal fun teamStats(map: Map<*, *>) = TeamStats(
        kills = map.int("kills"),
        gold = map.int("gold"),
        towers = map.int("towers"),
        inhibitors = map.int("inhibitors"),
        barons = map.int("barons"),
        dragons = map.int("dragons"),
        // Només GRID: si no hi són, no es mostren (null) o no hi ha buff (0).
        voidGrubs = (map["voidGrubs"] as? Number)?.toInt(),
        plates = (map["plates"] as? Number)?.toInt(),
        baronBuffUntil = map.int("baronBuffUntil"),
        elderBuffUntil = map.int("elderBuffUntil"),
        baronPowerPlay = (map["baronPowerPlay"] as? Number)?.toInt(),
        dragonTypes = (map["dragonTypes"] as? List<*>)?.mapNotNull { (it as? String)?.lowercase() },
    )

    private fun legacyStats(doc: DocumentSnapshot): GameStats? {
        fun num(field: String) = doc.getString(field)?.trim()?.toDoubleOrNull()
        val blueKills = num("blueTeamKills") ?: return null
        return GameStats(
            blue = TeamStats(
                kills = blueKills.toInt(),
                gold = parseGold(doc.getString("blueTeamGold")),
                towers = num("blueTeamTowers")?.toInt() ?: 0,
                dragons = num("blueTeamDragons")?.toInt() ?: 0,
            ),
            red = TeamStats(
                kills = num("redTeamKills")?.toInt() ?: 0,
                gold = parseGold(doc.getString("redTeamGold")),
                towers = num("redTeamTowers")?.toInt() ?: 0,
                dragons = num("redTeamDragons")?.toInt() ?: 0,
            ),
        )
    }

    /**
     * Or de les notificacions antigues: "48.6k" (o "48.6", sempre en milers) -> 48600.
     * Abans es feia `toDoubleOrNull()` sobre "48.6k", que fallava per la "k" i deixava l'or a 0.
     */
    fun parseGold(value: String?): Int {
        val clean = value?.trim()?.lowercase()?.replace(",", ".")?.removeSuffix("k")?.trim() ?: return 0
        val number = clean.toDoubleOrNull() ?: return 0
        // Si ja ve en unitats (p. ex. "48600") no es multiplica.
        return if (number >= 1000) number.toInt() else Math.round(number * 1000).toInt()
    }

    fun parseInstant(value: String?): Instant? = try {
        value?.let { Instant.parse(it) }
    } catch (e: DateTimeParseException) {
        null
    }

    /** "12:34" -> 754, "1:02:34" -> 3754. */
    fun clockToSeconds(clock: String): Int =
        clock.split(":").mapNotNull { it.trim().toIntOrNull() }.fold(0) { acc, part -> acc * 60 + part }

    private fun Map<*, *>.string(key: String): String = (this[key] as? String).orEmpty()
    private fun Map<*, *>.int(key: String): Int = (this[key] as? Number)?.toInt() ?: 0
    private fun Map<*, *>.double(key: String): Double = (this[key] as? Number)?.toDouble() ?: 0.0
}
