package com.leagueoftext.app.ui.match

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Castle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.leagueoftext.app.R
import com.leagueoftext.app.data.EventSide
import com.leagueoftext.app.data.GameMap
import com.leagueoftext.app.data.GamePlayers
import com.leagueoftext.app.data.MapMonster
import com.leagueoftext.app.data.MapPlayer
import com.leagueoftext.app.data.MapStructure
import com.leagueoftext.app.data.MonsterKind
import com.leagueoftext.app.data.PlayerStats
import com.leagueoftext.app.data.StructureType
import com.leagueoftext.app.data.ddragonVersion
import com.leagueoftext.app.data.structureLane
import com.leagueoftext.app.ui.theme.RiotColors
import java.util.Locale

/**
 * Minimapa de la Clau de la Invocadora amb tres capes: les estructures (del color del propietari,
 * apagades si estan destruïdes), els monstres neutrals (un per fossat, en gris amb el compte
 * enrere si no són vius, vegeu [GameMap.visibleMonsters]) i els jugadors vius (la icona del campió
 * amb una vora del color de l'equip). Els morts no surten: GRID dona la posició on han mort i encara
 * s'ha de decidir on mostrar-los (issue a GitHub); el temps de reaparició surt a la seva fila de
 * «Draft i jugadors». Tocant una icona, el seu nom ([NamedIcon]). La capçalera plega i desplega el mapa.
 *
 * Les dades arriben cada 10-15 s (i 5 minuts tard): els jugadors llisquen d'una posició a la
 * següent ([PLAYER_MOVE_MILLIS]) perquè no «saltin», però no és el moviment real.
 */
@Composable
internal fun MapSection(
    map: GameMap,
    players: GamePlayers?,
    showPlayers: Boolean,
    stateKey: String,
    compact: Boolean = false,
    horizontalPadding: Dp = 20.dp,
) {
    var expanded by rememberSaveable(stateKey) { mutableStateOf(true) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = horizontalPadding, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Map, contentDescription = null, tint = RiotColors.TextTertiary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.map_title), style = MaterialTheme.typography.titleSmall, color = RiotColors.TextPrimary)
            Spacer(Modifier.weight(1f))
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = RiotColors.TextTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(expanded) {
            GameMapView(
                map = map,
                players = players,
                showPlayers = showPlayers,
                compact = compact,
                modifier = Modifier.padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp),
            )
        }
    }
}

@Composable
private fun GameMapView(map: GameMap, players: GamePlayers?, showPlayers: Boolean, compact: Boolean, modifier: Modifier) {
    val scale = if (compact) 0.85f else 1f
    val all = remember(players) { players?.blue.orEmpty() + players?.red.orEmpty() }
    val byId = remember(all) { all.filter { it.playerId.isNotBlank() }.associateBy { it.playerId } }
    // La imatge del minimapa, de la mateixa versió de Data Dragon que les icones dels campions.
    val version = remember(all) { all.firstNotNullOfOrNull { ddragonVersion(it.image) } ?: MINIMAP_VERSION }
    val description = stringResource(R.string.map_description)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(RiotColors.Background)
            .semantics { contentDescription = description },
    ) {
        val width = maxWidth
        val height = maxHeight
        // Posició de la cantonada d'una icona de mida [size] centrada al punt (x, y) del joc.
        fun at(x: Int, y: Int, size: Dp): DpOffset {
            val (fx, fy) = map.bounds.fraction(x, y)
            return DpOffset(width * fx - size / 2, height * fy - size / 2)
        }

        AsyncImage(
            model = "https://ddragon.leagueoflegends.com/cdn/$version/img/map/map11.png",
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            alpha = 0.8f,
            modifier = Modifier.fillMaxSize(),
        )

        map.structures.forEach { structure ->
            val size = (if (structure.type == StructureType.NEXUS) NEXUS_SIZE else STRUCTURE_SIZE) * scale
            val offset = at(structure.x, structure.y, size)
            NamedIcon(structureName(structure), Modifier.offset(offset.x, offset.y)) {
                StructureIcon(structure, size)
            }
        }

        val grubs = map.voidGrubsAlive
        map.visibleMonsters().forEach { monster ->
            val size = MONSTER_SIZE * scale
            val offset = at(monster.x, monster.y, size)
            NamedIcon(monsterName(monster, grubs), Modifier.offset(offset.x, offset.y)) {
                MonsterIcon(monster, size, grubs)
            }
        }

        if (showPlayers) {
            map.players.filter { it.alive }.forEach { player ->
                // Una clau per jugador: en reaparèixer torna a sortir a la font, sense lliscar des d'on va morir.
                key(player.playerId) {
                    val size = PLAYER_SIZE * scale
                    MapPlayerIcon(player, byId[player.playerId], size, at(player.x, player.y, size))
                }
            }
        }
    }
}

@Composable
private fun MapPlayerIcon(player: MapPlayer, stats: PlayerStats?, size: Dp, target: DpOffset) {
    val x by animateDpAsState(target.x, tween(PLAYER_MOVE_MILLIS, easing = LinearEasing), label = "mapPlayerX")
    val y by animateDpAsState(target.y, tween(PLAYER_MOVE_MILLIS, easing = LinearEasing), label = "mapPlayerY")
    val name = listOfNotNull(stats?.player?.takeIf { it.isNotBlank() }, stats?.champion?.takeIf { it.isNotBlank() })
        .joinToString(" · ")
    NamedIcon(name, Modifier.offset(x, y)) {
        Box(
            modifier = Modifier
                .size(size)
                .border(1.5.dp, sideColor(player.side), CircleShape)
                .padding(1.5.dp)
                .clip(CircleShape)
                .background(sideColor(player.side).copy(alpha = 0.4f)),
            contentAlignment = Alignment.Center,
        ) {
            if (stats != null) {
                ChampionIcon(stats.champion, stats.image, size)
            }
        }
    }
}

@Composable
private fun StructureIcon(structure: MapStructure, size: Dp) {
    val (url, fallback) = when (structure.type) {
        StructureType.TOWER -> RiotIcons.TOWER to Icons.Filled.Castle
        StructureType.INHIBITOR -> RiotIcons.INHIBITOR to Icons.Filled.Shield
        StructureType.NEXUS -> RiotIcons.NEXUS to Icons.Filled.Home
    }
    Box(Modifier.size(size)) {
        Box(
            modifier = Modifier
                .size(size)
                .alpha(if (structure.destroyed) 0.35f else 1f)
                .clip(CircleShape)
                .background(sideColor(structure.side).copy(alpha = if (structure.destroyed) 0.3f else 0.85f)),
            contentAlignment = Alignment.Center,
        ) {
            RiotIcon(url, fallback, size * 0.8f, tint = Color.White)
        }
        // Inhibidor destruït: quan torna a sortir.
        if (structure.destroyed && structure.respawnIn > 0) {
            TimerLabel(structure.respawnIn, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun MonsterIcon(monster: MapMonster, size: Dp, grubs: Int) {
    Box(Modifier.size(size)) {
        Box(
            modifier = Modifier
                .size(size)
                .alpha(if (monster.alive) 1f else 0.45f)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center,
        ) {
            when (monster.kind) {
                MonsterKind.DRAKE -> DragonImage(DragonKind.from(monster.dragonType), size)
                MonsterKind.ELDER -> DragonImage(DragonKind.ELDER, size)
                else -> {
                    val (url, fallback) = monsterIcon(monster.kind)
                    RiotIcon(url, fallback, size)
                }
            }
        }
        if (monster.kind == MonsterKind.VOIDGRUB && grubs > 1) {
            Text(
                grubs.toString(),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = RiotColors.TextPrimary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .background(RiotColors.SurfaceHigh)
                    .padding(horizontal = 3.dp),
            )
        }
        if (!monster.alive && monster.respawnIn > 0) {
            TimerLabel(monster.respawnIn, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Compte enrere sota una icona del mapa («2:40»), que pot sobresortir de l'amplada de la icona. */
@Composable
private fun TimerLabel(seconds: Int, modifier: Modifier) {
    Text(
        respawnClock(seconds),
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        color = RiotColors.TextPrimary,
        softWrap = false,
        maxLines = 1,
        modifier = modifier
            .wrapContentWidth(unbounded = true)
            .offset(y = 11.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 3.dp),
    )
}

private fun monsterIcon(kind: MonsterKind): Pair<String?, ImageVector> = when (kind) {
    MonsterKind.BARON -> RiotIcons.BARON to Icons.Filled.AutoAwesome
    MonsterKind.HERALD -> RiotIcons.HERALD to Icons.Filled.Visibility
    MonsterKind.VOIDGRUB -> RiotIcons.VOIDGRUB to Icons.Filled.BugReport
    MonsterKind.SCUTTLER -> RiotIcons.SCUTTLER to Icons.Filled.Pets
    // Atakhan: el minimapa en té dues (atakhan_v i atakhan_r, una per forma) i GRID no diu quina és.
    else -> null to Icons.Filled.LocalFireDepartment
}

@Composable
private fun structureName(structure: MapStructure): String {
    val base = stringResource(
        when (structure.type) {
            StructureType.TOWER -> if (structure.destroyed) R.string.map_tower_destroyed else R.string.map_tower
            StructureType.INHIBITOR -> if (structure.destroyed) R.string.map_inhibitor_destroyed else R.string.map_inhibitor
            StructureType.NEXUS -> if (structure.destroyed) R.string.map_nexus_destroyed else R.string.map_nexus
        },
    )
    val lane = when (structureLane(structure.id)) {
        "top" -> stringResource(R.string.map_lane_top)
        "mid" -> stringResource(R.string.map_lane_mid)
        "bot" -> stringResource(R.string.map_lane_bot)
        else -> null
    }
    val name = if (lane != null) stringResource(R.string.map_with_lane, base, lane) else base
    return if (structure.destroyed && structure.respawnIn > 0) {
        stringResource(R.string.map_respawn, name, respawnClock(structure.respawnIn))
    } else {
        name
    }
}

@Composable
private fun monsterName(monster: MapMonster, grubs: Int): String {
    val name = when (monster.kind) {
        MonsterKind.BARON -> stringResource(R.string.map_baron)
        MonsterKind.HERALD -> stringResource(R.string.map_herald)
        MonsterKind.VOIDGRUB -> stringResource(R.string.map_voidgrubs) + if (grubs > 1) " ($grubs)" else ""
        MonsterKind.ATAKHAN -> stringResource(R.string.map_atakhan)
        MonsterKind.SCUTTLER -> stringResource(R.string.map_scuttler)
        MonsterKind.ELDER -> stringResource(DragonKind.ELDER.dragonName)
        MonsterKind.DRAKE -> stringResource(DragonKind.from(monster.dragonType).dragonName)
        MonsterKind.OTHER -> monster.id
    }
    return if (!monster.alive && monster.respawnIn > 0) {
        stringResource(R.string.map_respawn, name, respawnClock(monster.respawnIn))
    } else {
        name
    }
}

private fun sideColor(side: EventSide?): Color = when (side) {
    EventSide.BLUE -> RiotColors.BlueSide
    EventSide.RED -> RiotColors.RedSide
    null -> RiotColors.TextSecondary
}

/** «2:40» (sense el zero de davant dels minuts, com als comptes enrere del joc). */
internal fun respawnClock(seconds: Int): String =
    String.format(Locale.ROOT, "%d:%02d", seconds.coerceAtLeast(0) / 60, seconds.coerceAtLeast(0) % 60)

/** Versió de Data Dragon per a la imatge del minimapa quan no se'n sap cap altra. */
private const val MINIMAP_VERSION = "16.20.1"

private val STRUCTURE_SIZE = 14.dp
private val NEXUS_SIZE = 18.dp
private val MONSTER_SIZE = 20.dp
private val PLAYER_SIZE = 22.dp

/**
 * Temps que triga un jugador a lliscar d'una posició a la següent. Una mica menys que el temps
 * entre lectures (12 s), perquè arribi abans que arribi la següent.
 */
private const val PLAYER_MOVE_MILLIS = 10_000
