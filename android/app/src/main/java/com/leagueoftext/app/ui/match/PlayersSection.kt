package com.leagueoftext.app.ui.match

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Agriculture
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leagueoftext.app.R
import com.leagueoftext.app.data.GamePlayers
import com.leagueoftext.app.data.LineupSlot
import com.leagueoftext.app.data.PlayerItem
import com.leagueoftext.app.data.PlayerStats
import com.leagueoftext.app.data.lineup
import com.leagueoftext.app.ui.theme.RiotColors
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Jugadors en el moment d'una notificació (sense draft ni bans): les mateixes files per posició
 * que la secció «Draft i jugadors» del resum, en format compacte.
 */
@Composable
internal fun PlayersSection(
    players: GamePlayers,
    live: Boolean,
    stateKey: String,
    horizontalPadding: Dp,
    compact: Boolean = false,
) {
    LineupRows(
        blue = lineup(emptyList(), players.blue),
        red = lineup(emptyList(), players.red),
        live = live,
        stateKey = stateKey,
        horizontalPadding = horizontalPadding,
        compact = compact,
    )
}

/**
 * Una fila per posició (top → suport) amb el jugador blau a l'esquerra i el vermell a la dreta:
 * campió, nom i, si ja hi ha estadístiques, el nivell i el K/M/A. Durant el draft els buits són
 * requadres buits. Tocant una fila amb estadístiques s'amplia amb la comparació dels dos jugadors
 * d'aquella posició (objectes, or, KDA, participació, visió…).
 *
 * Amb [live] (partida en directe o detall d'una notificació) també surten l'or actual, les
 * multikills i la vida, i els jugadors morts es veuen en gris. En una partida acabada no tenen
 * sentit i s'ometen. [stateKey] separa l'estat (fila oberta o tancada) de cada partida i notificació.
 */
@Composable
internal fun LineupRows(
    blue: List<LineupSlot>,
    red: List<LineupSlot>,
    live: Boolean,
    stateKey: String,
    horizontalPadding: Dp,
    compact: Boolean = false,
) {
    Column(Modifier.fillMaxWidth()) {
        for (index in 0 until maxOf(blue.size, red.size)) {
            key(index) {
                if (index > 0) {
                    HorizontalDivider(color = RiotColors.Divider.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = horizontalPadding))
                }
                MatchupRow(
                    blue.getOrElse(index) { LineupSlot.EMPTY },
                    red.getOrElse(index) { LineupSlot.EMPTY },
                    live,
                    "$stateKey-$index",
                    horizontalPadding,
                    compact,
                )
            }
        }
    }
}

@Composable
private fun MatchupRow(
    blue: LineupSlot,
    red: LineupSlot,
    live: Boolean,
    stateKey: String,
    horizontalPadding: Dp,
    compact: Boolean,
) {
    var expanded by rememberSaveable(stateKey) { mutableStateOf(false) }
    // Abans que el joc carregui (draft) no hi ha estadístiques: la fila no s'amplia.
    val expandable = blue.stats != null || red.stats != null
    val iconSize = if (compact) 32.dp else 38.dp
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = expandable) { expanded = !expanded }
            .padding(horizontal = horizontalPadding, vertical = if (compact) 6.dp else 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerSummary(blue, live, alignEnd = false, iconSize = iconSize, compact = compact, modifier = Modifier.weight(1f))
            // Al mig, centrada verticalment, la diferència d'or marcada cap al jugador que va davant.
            Box(contentAlignment = Alignment.Center, modifier = Modifier.width(CENTER_WIDTH)) {
                if (expandable) Difference(blue.stats?.gold, red.stats?.gold, format = ::goldDiffText)
            }
            PlayerSummary(red, live, alignEnd = true, iconSize = iconSize, compact = compact, modifier = Modifier.weight(1f))
        }
        AnimatedVisibility(visible = expanded && expandable) {
            MatchupDetails(blue.stats, red.stats, live, compact)
        }
    }
}

/** Amplades fixes del K/M/A (fins a "10/10/10"), de l'or (fins a "22.9k") i de la diferència a la fila plegada. */
private val CENTER_WIDTH = 48.dp
private val GOLD_GAP = 8.dp
private val KDA_WIDTH = 54.dp
private val KDA_WIDTH_COMPACT = 50.dp
private val GOLD_WIDTH = 40.dp
private val GOLD_WIDTH_COMPACT = 36.dp

/** Icona del campió (amb el nivell), nom del jugador, K/M/A i or. El vermell va en mirall. */
@Composable
private fun PlayerSummary(
    slot: LineupSlot,
    live: Boolean,
    alignEnd: Boolean,
    iconSize: Dp,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val stats = slot.stats
    val dead = live && stats != null && !stats.alive
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
    ) {
        if (!alignEnd) ChampionWithLevel(slot, iconSize, dead, alignEnd)
        // En el vermell, l'or va primer (tocant al centre); vegeu el final del blau.
        if (alignEnd && stats != null && !compact) {
            Spacer(Modifier.width(GOLD_GAP))  // separació respecte de la diferència d'or (a l'esquerra)
            GoldValue(stats.gold, compact = false)
        }
        // La columna ocupa tot l'espai que queda: així el K/M/A (tocant a la icona) i l'or
        // (tocant al centre) queden a la mateixa posició a totes les files.
        Column(
            horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
            // Marge petit: amb l'or i la seva separació, el K/M/A ha de cabre en uns 54 dp.
            modifier = Modifier.padding(horizontal = if (compact) 6.dp else 4.dp).weight(1f),
        ) {
            val name = @Composable { modifier: Modifier ->
                Text(
                    text = slot.player.ifBlank { "—" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (dead || slot.player.isBlank()) RiotColors.TextTertiary else RiotColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
                    modifier = modifier,
                )
            }
            if (stats == null) {
                name(Modifier)
                return@Column
            }
            val style = MaterialTheme.typography.labelSmall.copy(fontSize = if (compact) 10.sp else 11.sp)
            // Xifres d'amplada fixa (monospace) en caixes d'amplada fixa.
            val kda = @Composable {
                Text(
                    stats.kdaLabel,
                    style = style,
                    fontFamily = FontFamily.Monospace,
                    color = RiotColors.TextSecondary,
                    maxLines = 1,
                    textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
                    modifier = Modifier.width(if (compact) KDA_WIDTH_COMPACT else KDA_WIDTH),
                )
            }
            if (compact) {
                // Notificacions: no hi ha amplada per a res al costat del nom; una cosa per línia.
                name(Modifier.fillMaxWidth())
                kda()
                GoldValue(stats.gold, compact = true)
            } else {
                // Nom i, a sota, el K/M/A; l'or va a part (vegeu més avall), centrat verticalment.
                name(Modifier.fillMaxWidth())
                kda()
            }
        }
        // Or del blau, centrat verticalment i tocant al centre de la fila (la diferència va just al costat).
        if (!alignEnd && stats != null && !compact) {
            GoldValue(stats.gold, compact = false)
            Spacer(Modifier.width(GOLD_GAP))  // separació respecte de la diferència d'or (a la dreta)
        }
        if (alignEnd) ChampionWithLevel(slot, iconSize, dead, alignEnd)
    }
}

/**
 * Or total del jugador, en daurat, amb xifres monoespai i alineat per la dreta dins d'una caixa
 * d'amplada fixa: les xifres i el punt decimal queden un sota l'altre a totes les files.
 */
@Composable
private fun GoldValue(gold: Int, compact: Boolean) {
    Text(
        goldText(gold),
        style = if (compact) MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp) else MaterialTheme.typography.labelMedium,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        color = RiotColors.Gold,
        maxLines = 1,
        textAlign = TextAlign.End,
        modifier = Modifier.width(if (compact) GOLD_WIDTH_COMPACT else GOLD_WIDTH),
    )
}

@Composable
private fun ChampionWithLevel(slot: LineupSlot, size: Dp, dead: Boolean, alignEnd: Boolean) {
    Box {
        ChampionIcon(slot.champion, slot.image, size = size, greyed = dead)
        val stats = slot.stats
        if (stats != null) {
            Text(
                text = stats.level.toString(),
                color = RiotColors.TextPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(if (alignEnd) Alignment.BottomStart else Alignment.BottomEnd)
                    .offset(x = if (alignEnd) (-4).dp else 4.dp, y = 4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(RiotColors.Background)
                    .padding(horizontal = 4.dp),
            )
            // Mort (en directe): el temps que li falta per reaparèixer, a l'altra cantonada de baix.
            if (dead && stats.respawnIn > 0) {
                Text(
                    text = respawnClock(stats.respawnIn),
                    color = RiotColors.Live,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .align(if (alignEnd) Alignment.BottomEnd else Alignment.BottomStart)
                        .offset(x = if (alignEnd) 4.dp else (-4).dp, y = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(RiotColors.Background)
                        .padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** Comparació dels dos jugadors d'una posició. Sense dany: el de GRID inclou monstres i estructures. */
@Composable
private fun MatchupDetails(blue: PlayerStats?, red: PlayerStats?, live: Boolean, compact: Boolean) {
    Column(
        Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(RiotColors.Background.copy(alpha = 0.5f))
            .padding(vertical = 6.dp),
    ) {
        val padding = 10.dp
        // Objectes, sense icona ni etiqueta: les icones dels objectes ja diuen què són.
        ItemsRow(blue, red, padding, if (compact) 18.dp else 20.dp)
        DiffRow(Icons.AutoMirrored.Filled.TrendingUp, R.string.player_level, blue, red, padding, { level }) { it.toString() }
        // Or total i, en directe, l'or actual a la mateixa línia (més petit i en gris, cap al centre).
        // La diferència és només la de l'or total.
        DiffRow(
            null, if (live) R.string.player_gold_both else R.string.player_gold, blue, red, padding, { gold },
            diffFormat = ::goldDiffText,
            secondary = { player: PlayerStats -> goldText(player.netWorth) }.takeIf { live },
            format = ::goldText,
        )
        DiffRow(Icons.Filled.Agriculture, R.string.player_cs, blue, red, padding, { cs }) { it.toString() }
        DiffRow(CrossedSwords, R.string.player_kda, blue, red, padding, { kda }, iconUrl = RiotIcons.KILLS) { kdaText(it) }
        DiffRow(Icons.Filled.Groups, R.string.player_kill_participation, blue, red, padding, { killParticipation }) { "${it.roundToInt()}%" }
        DiffRow(Icons.Filled.Visibility, R.string.player_vision, blue, red, padding, { visionScore }) { it.roundToInt().toString() }
        if (live) {
            // Sense diferència: no són quantitats que es puguin restar.
            CompareLine(Icons.Filled.LocalFireDepartment, stringResource(R.string.player_multikills), multikillsText(blue), multikillsText(red), null, padding)
            CompareLine(Icons.Filled.Favorite, stringResource(R.string.player_health), healthText(blue), healthText(red), null, padding)
        }
    }
}

/**
 * Fila de la comparació amb la diferència: el valor de cada jugador a banda i banda i, al mig, la
 * diferència marcada cap al jugador que va davant (vegeu [Difference]). [value] treu el número del
 * jugador, [format] l'escriu i [diffFormat] escriu la diferència (per defecte, igual que el valor).
 */
@Composable
private fun <T> DiffRow(
    icon: ImageVector?,
    label: Int,
    blue: PlayerStats?,
    red: PlayerStats?,
    horizontalPadding: Dp,
    value: PlayerStats.() -> T,
    diffFormat: ((T) -> String)? = null,
    /** Icona de Riot del camp (vegeu [RiotIcons]); si no n'hi ha o no arriba, [icon]. */
    iconUrl: String? = null,
    /** Segon valor de cada jugador a la mateixa línia, sense diferència (p. ex. l'or actual). */
    secondary: ((PlayerStats) -> String)? = null,
    format: (T) -> String,
) where T : Number, T : Comparable<T> {
    val blueValue = blue?.value()
    val redValue = red?.value()
    CompareLine(
        icon = icon,
        label = stringResource(label),
        blue = blueValue?.let(format) ?: "—",
        red = redValue?.let(format) ?: "—",
        leader = leaderOf(blueValue, redValue),
        horizontalPadding = horizontalPadding,
        iconUrl = iconUrl,
        blueSecondary = secondary?.let { f -> blue?.let(f) },
        redSecondary = secondary?.let { f -> red?.let(f) },
    ) {
        Difference(blueValue, redValue) { diff -> (diffFormat ?: format)(diff) }
    }
}

/**
 * Línia de la comparació: la icona del camp als dos laterals (sense etiqueta; tocant-la surt el
 * nom), el valor de cada jugador al costat de la seva icona i, al mig, [center] (la diferència, si
 * n'hi ha). El valor del que va davant ([leader]) surt en negreta i el de l'altre, en gris.
 */
@Composable
private fun CompareLine(
    icon: ImageVector?,
    label: String,
    blue: String,
    red: String,
    leader: Leader?,
    horizontalPadding: Dp,
    iconUrl: String? = null,
    /** Segon valor, més petit i en gris, entre el valor de cada jugador i el centre. */
    blueSecondary: String? = null,
    redSecondary: String? = null,
    center: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(icon, label, contentDescription = label, iconUrl = iconUrl)
        Spacer(Modifier.width(8.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                blue,
                style = MaterialTheme.typography.titleSmall.tabular(),
                fontWeight = if (leader == Leader.BLUE) FontWeight.Bold else FontWeight.Normal,
                color = if (leader == Leader.RED) RiotColors.TextSecondary else RiotColors.TextPrimary,
            )
            blueSecondary?.let { SecondaryValue(it, Modifier.padding(start = 6.dp)) }
        }
        Box(contentAlignment = Alignment.Center, modifier = Modifier.width(CENTER_WIDTH)) { center() }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            redSecondary?.let { SecondaryValue(it, Modifier.padding(end = 6.dp)) }
            Text(
                red,
                style = MaterialTheme.typography.titleSmall.tabular(),
                fontWeight = if (leader == Leader.RED) FontWeight.Bold else FontWeight.Normal,
                color = if (leader == Leader.BLUE) RiotColors.TextSecondary else RiotColors.TextPrimary,
                textAlign = TextAlign.End,
            )
        }
        Spacer(Modifier.width(8.dp))
        LineIcon(icon, label, contentDescription = null, iconUrl = iconUrl)
    }
}

/** Segon valor d'una línia de la comparació (p. ex. l'or actual al costat del total): més petit i en gris. */
@Composable
private fun SecondaryValue(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall.tabular(), color = RiotColors.TextSecondary, modifier = modifier)
}

/**
 * Icona dels laterals d'una línia de la comparació; tocant-la surt una bombolla amb el nom del camp
 * ([NamedIcon]). Amb [iconUrl], la icona de Riot (KDA) i [icon] mentre no arriba; sense icona
 * ([icon] `null`), les monedes de l'or ([GoldCoinsIcon]), per a l'or total i l'actual. Les icones pròpies van
 * amb el daurat de les del client ([RiotColors.IconGold]), com les de Riot.
 */
@Composable
private fun LineIcon(icon: ImageVector?, name: String, contentDescription: String?, iconUrl: String? = null) {
    // Columna d'amplada fixa: les icones de mides diferents queden alineades (vegeu IconSlot).
    IconSlot(compact = false) { NamedIcon(name) {
        Box(Modifier.semantics { if (contentDescription != null) this.contentDescription = contentDescription }) {
            when {
                icon == null -> GoldCoinsIcon(16.dp)
                iconUrl != null -> RiotIcon(iconUrl, icon, 18.dp)
                else -> Icon(icon, contentDescription = null, tint = RiotColors.IconGold, modifier = Modifier.size(16.dp))
            }
        }
    } }
}

private enum class Leader { BLUE, RED }

private fun <T : Comparable<T>> leaderOf(blue: T?, red: T?): Leader? = when {
    blue == null || red == null -> null
    blue > red -> Leader.BLUE
    red > blue -> Leader.RED
    else -> null
}

/**
 * Diferència entre els dos jugadors, com a la retransmissió: el número (sempre positiu) dins d'una
 * pastilla amb una marca del color de l'equip que va davant, al seu costat i apuntant-hi. Si van
 * igualats, el número surt en gris i sense marca; si falta algun jugador, no surt res.
 * [textStyle] i [height] permeten fer-la més gran (p. ex. a la fila de l'or dels equips, perquè
 * el número tingui la mida de l'or de cada equip); la marca creix amb l'alçada.
 */
@Composable
internal fun <T> Difference(
    blue: T?,
    red: T?,
    textStyle: TextStyle = MaterialTheme.typography.labelSmall,
    height: Dp = 16.dp,
    format: (T) -> String,
) where T : Number, T : Comparable<T> {
    if (blue == null || red == null) return
    val leader = leaderOf(blue, red)
    @Suppress("UNCHECKED_CAST")
    val diff = when (blue) {
        is Int -> kotlin.math.abs(blue - (red as Int)) as T
        else -> kotlin.math.abs(blue.toDouble() - red.toDouble()) as T
    }
    Row(
        modifier = Modifier.height(height).clip(RoundedCornerShape(height * 0.19f)).background(RiotColors.Chip),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val flagWidth = height * 0.375f
        DiffFlag(RiotColors.BlueSide, pointsLeft = true, visible = leader == Leader.BLUE, width = flagWidth)
        Text(
            text = format(diff),
            style = textStyle,
            fontWeight = FontWeight.Bold,
            color = if (leader == null) RiotColors.TextTertiary else RiotColors.TextPrimary,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = height * 0.25f),
        )
        DiffFlag(RiotColors.RedSide, pointsLeft = false, visible = leader == Leader.RED, width = flagWidth)
    }
}

/** Marca de la diferència: una barra del color de l'equip amb punta cap a fora (cap al seu jugador). */
@Composable
private fun DiffFlag(color: Color, pointsLeft: Boolean, visible: Boolean, width: Dp = 6.dp) {
    Canvas(Modifier.width(width).fillMaxHeight()) {
        if (!visible) return@Canvas
        val w = size.width
        val h = size.height
        val path = Path().apply {
            if (pointsLeft) {
                moveTo(w, 0f); lineTo(w * 0.4f, 0f); lineTo(0f, h / 2); lineTo(w * 0.4f, h); lineTo(w, h)
            } else {
                moveTo(0f, 0f); lineTo(w * 0.6f, 0f); lineTo(w, h / 2); lineTo(w * 0.6f, h); lineTo(0f, h)
            }
            close()
        }
        drawPath(path, color)
    }
}

/** Objectes de cada jugador, el blau a l'esquerra i el vermell a la dreta. */
@Composable
private fun ItemsRow(blue: PlayerStats?, red: PlayerStats?, horizontalPadding: Dp, iconSize: Dp) {
    Row(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 6.dp)) {
        Box(Modifier.weight(1f)) { ItemIcons(blue?.items.orEmpty(), alignEnd = false, size = iconSize) }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { ItemIcons(red?.items.orEmpty(), alignEnd = true, size = iconSize) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemIcons(items: List<PlayerItem>, alignEnd: Boolean, size: Dp) {
    if (items.isEmpty()) {
        Text("—", style = MaterialTheme.typography.titleSmall, color = RiotColors.TextTertiary)
        return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(3.dp, if (alignEnd) Alignment.End else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        // Tocant un objecte surt el seu nom.
        for (item in items) NamedIcon(item.name) { ChampionIcon(item.name, item.image, size = size) }
    }
}

private inline fun PlayerStats?.text(value: PlayerStats.() -> String): String = this?.value() ?: "—"

private fun goldText(gold: Int): String = String.format(Locale.ROOT, "%.1fk", gold / 1000.0)

/** Diferència d'or: "1.2k" a partir de mil, si no el número sencer ("271"). */
internal fun goldDiffText(diff: Int): String = if (diff >= 1000) goldText(diff) else diff.toString()

private fun kdaText(kda: Double): String = String.format(Locale.getDefault(), "%.1f", kda)

@Composable
private fun multikillsText(player: PlayerStats?): String {
    if (player == null) return "—"
    val names = mapOf(
        2 to stringResource(R.string.multikill_double),
        3 to stringResource(R.string.multikill_triple),
        4 to stringResource(R.string.multikill_quadra),
        5 to stringResource(R.string.multikill_penta),
    )
    return player.multikills.entries
        .sortedByDescending { it.key }
        .mapNotNull { (size, count) -> names[size.coerceAtMost(5)]?.let { if (count > 1) "$it ×$count" else it } }
        .joinToString(" · ")
        .ifEmpty { "—" }
}

@Composable
private fun healthText(player: PlayerStats?): String = when {
    player == null -> "—"
    !player.alive -> stringResource(R.string.player_dead)
    player.maxHealth > 0 -> "${player.health}/${player.maxHealth}"
    else -> "—"
}
