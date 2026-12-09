package com.leagueoftext.app.ui.match

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.leagueoftext.app.R
import com.leagueoftext.app.data.ELDER_DRAGON
import com.leagueoftext.app.data.GameStats
import com.leagueoftext.app.data.TeamStats
import com.leagueoftext.app.ui.theme.RiotColors

/**
 * Element d'un drac: la icona de Riot ([iconUrl]), el color i el nom del drac. Si la
 * icona no es pot baixar, es fa servir [glyph] (un símbol de l'element de Material) en un cercle
 * del color de l'element. Els tipus són els de `dragonTypes`.
 */
internal enum class DragonKind(
    val key: String,
    val glyph: ImageVector,
    val color: Color,
    @StringRes val dragonName: Int,
) {
    INFERNAL("infernal", Icons.Filled.Whatshot, RiotColors.Infernal, R.string.dragon_infernal),
    OCEAN("ocean", Icons.Filled.WaterDrop, RiotColors.Ocean, R.string.dragon_ocean),
    CLOUD("cloud", Icons.Filled.Cloud, RiotColors.Cloud, R.string.dragon_cloud),
    MOUNTAIN("mountain", Icons.Filled.Terrain, RiotColors.Mountain, R.string.dragon_mountain),
    HEXTECH("hextech", Icons.Filled.FlashOn, RiotColors.Hextech, R.string.dragon_hextech),
    CHEMTECH("chemtech", Icons.Filled.Science, RiotColors.Chemtech, R.string.dragon_chemtech),
    ELDER(ELDER_DRAGON, Icons.Filled.AutoAwesome, RiotColors.Elder, R.string.dragon_elder),
    /** Un tipus que l'app no coneix (p. ex. un drac nou de Riot): icona genèrica en gris. */
    UNKNOWN("", Icons.Filled.Whatshot, RiotColors.TextSecondary, R.string.dragon_unknown);

    /** Icona del minimapa del joc («dragon» per a un tipus desconegut). */
    val iconUrl: String get() = if (key.isEmpty()) RiotIcons.DRAGON else RiotIcons.url("dragon_$key")

    companion object {
        fun from(type: String?): DragonKind {
            val key = type?.lowercase()?.let { ALIASES[it] ?: it }
            return entries.firstOrNull { it.key.isNotEmpty() && it.key == key } ?: UNKNOWN
        }

        /** Noms antics del feed de LoL Esports. */
        private val ALIASES = mapOf("fire" to "infernal", "water" to "ocean", "air" to "cloud", "earth" to "mountain")
    }
}

/** Icona d'un drac ([DragonImage]). Tocant-la, el nom del drac. */
@Composable
internal fun DragonIcon(kind: DragonKind, size: Dp, modifier: Modifier = Modifier) {
    NamedIcon(stringResource(kind.dragonName), modifier) {
        DragonImage(kind, size, contentDescription = stringResource(kind.dragonName))
    }
}

/**
 * La icona de Riot del drac ([DragonKind.iconUrl]). Mentre no s'ha baixat (o si falla, p. ex. sense
 * xarxa la primera vegada) surt el símbol de l'element en un cercle del seu color.
 */
@Composable
internal fun DragonImage(kind: DragonKind, size: Dp, modifier: Modifier = Modifier, contentDescription: String? = null) {
    RiotIcon(
        url = kind.iconUrl,
        fallback = {
            Box(
                modifier = Modifier.fillMaxSize().clip(CircleShape).background(kind.color.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(kind.glyph, contentDescription = null, tint = kind.color, modifier = Modifier.size(size * 0.66f))
            }
        },
        size = size,
        modifier = modifier,
        contentDescription = contentDescription,
    )
}

/**
 * Fila dels dracs de [StatsBlock], en una sola línia: en lloc del número, una icona per drac de
 * cada equip en l'ordre en què els ha fet (el primer, a la vora: el del blau a l'esquerra i el del
 * vermell a la dreta). Els Elder no hi surten (el seu buff va sota el nom de l'equip). Al mig, la
 * diferència de dracs elementals, com a les altres files. Si l'espai és just (pantalla estreta o
 * la targeta d'una notificació), les icones s'encongeixen fins a [MIN_DRAGON_SIZE]. Quan un
 * equip té l'ànima, el fons dels seus dracs es ressalta amb el color de l'element de l'ànima; el
 * punt d'ànima (3 dracs) no es marca.
 */
@Composable
internal fun DragonsRow(
    stats: GameStats,
    label: String,
    rowIcon: ImageVector,
    horizontalPadding: Dp,
    verticalPadding: Dp,
    compact: Boolean,
) {
    val iconSize = if (compact) 16.dp else 18.dp
    val dragonSize = if (compact) 17.dp else 20.dp
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconSlot(compact) { NamedIcon(label) { RiotIcon(RiotIcons.DRAGON, rowIcon, iconSize, contentDescription = label) } }
        Spacer(Modifier.width(8.dp))
        BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            TeamDragons(stats.blue, fittedDragonSize(stats.blue, maxWidth, dragonSize), compact, mirrored = false)
        }
        Box(contentAlignment = Alignment.Center, modifier = Modifier.width(TEAM_DIFF_WIDTH)) {
            Difference(stats.blue.elementalDragons.size, stats.red.elementalDragons.size, height = if (compact) 16.dp else 18.dp) { it.toString() }
        }
        BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            TeamDragons(stats.red, fittedDragonSize(stats.red, maxWidth, dragonSize), compact, mirrored = true)
        }
        Spacer(Modifier.width(8.dp))
        IconSlot(compact) { NamedIcon(label) { RiotIcon(RiotIcons.DRAGON, rowIcon, iconSize) } }
    }
}

/** Separació entre les icones dels dracs. */
private val DRAGON_GAP = 2.dp

/** Marge del fons ressaltat de l'ànima al voltant de les icones (a cada costat). */
private val SOUL_PADDING_H = 4.dp
private val SOUL_PADDING_V = 2.dp

/** Mida mínima de les icones dels dracs quan s'encongeixen per cabre. */
private val MIN_DRAGON_SIZE = 12.dp

/**
 * Mida de les icones dels dracs d'un equip perquè hi càpiguen tots a [available]: la mida normal
 * [preferred] si hi ha lloc i, si no, la que hi cap, com a mínim [MIN_DRAGON_SIZE].
 */
private fun fittedDragonSize(team: TeamStats, available: Dp, preferred: Dp): Dp {
    val icons = team.elementalDragons.size
    if (icons == 0) return preferred
    val soulPadding = if (team.soulType != null) SOUL_PADDING_H * 2 else 0.dp
    return ((available - soulPadding - DRAGON_GAP * (icons - 1)) / icons).coerceIn(MIN_DRAGON_SIZE, preferred)
}

/** Icones dels dracs d'un equip. [mirrored]: l'equip vermell, amb el primer drac a la dreta. */
@Composable
private fun TeamDragons(team: TeamStats, size: Dp, compact: Boolean, mirrored: Boolean) {
    val elementals = team.elementalDragons
    if (elementals.isEmpty()) {
        Text(
            "0",
            style = (if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium).tabular(),
            fontWeight = FontWeight.Normal,
            color = RiotColors.TextSecondary,
        )
        return
    }
    // Ànima: fons arrodonit del color de l'element darrere dels dracs de l'equip.
    val soul = team.soulType?.let { DragonKind.from(it) }
    val soulModifier = if (soul == null) Modifier else Modifier
        .clip(RoundedCornerShape(50))
        .background(soul.color.copy(alpha = 0.28f))
        .padding(horizontal = SOUL_PADDING_H, vertical = SOUL_PADDING_V)
    // Blau: el primer drac a l'esquerra; vermell, a la dreta.
    Row(soulModifier, horizontalArrangement = Arrangement.spacedBy(DRAGON_GAP), verticalAlignment = Alignment.CenterVertically) {
        (if (mirrored) elementals.reversed() else elementals).forEach { type -> DragonIcon(DragonKind.from(type), size) }
    }
}
