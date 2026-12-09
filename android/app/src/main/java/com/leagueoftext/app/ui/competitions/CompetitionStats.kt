package com.leagueoftext.app.ui.competitions

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.leagueoftext.app.R
import com.leagueoftext.app.data.TeamCompetitionStats
import com.leagueoftext.app.data.TeamMetric
import com.leagueoftext.app.data.TeamRow
import com.leagueoftext.app.data.TeamSort
import com.leagueoftext.app.ui.Formatters
import com.leagueoftext.app.ui.components.RemoteLogo
import com.leagueoftext.app.ui.match.tabular
import com.leagueoftext.app.ui.theme.RiotColors

/** Capçalera curta de la columna d'una estadística a la taula d'equips. */
@Composable
internal fun TeamMetric.header(): String = stringResource(
    when (this) {
        TeamMetric.RECORD -> R.string.column_record
        TeamMetric.WIN_RATE -> R.string.column_win_rate
        TeamMetric.GOLD_PER_MIN -> R.string.column_gold_per_min
        TeamMetric.KILLS -> R.string.column_kills
        TeamMetric.DEATHS -> R.string.column_deaths
        TeamMetric.AVG_DURATION -> R.string.column_duration
        TeamMetric.TOWERS -> R.string.column_towers
        TeamMetric.DRAGONS -> R.string.column_dragons
        TeamMetric.BARONS -> R.string.column_barons
        TeamMetric.FIRST_BLOOD -> R.string.column_first_blood
        TeamMetric.FIRST_TOWER -> R.string.column_first_tower
        TeamMetric.FIRST_DRAGON -> R.string.column_first_dragon
        TeamMetric.BARON_SHARE -> R.string.column_baron_share
    },
)

/** Valor d'una estadística d'un equip, ja formatat («5-3», «63%», «1845», «31:20», «2,4»). */
internal fun TeamMetric.format(stats: TeamCompetitionStats): String = when (this) {
    TeamMetric.RECORD -> "${stats.wins}-${stats.losses}"
    TeamMetric.WIN_RATE -> percentLabel(stats.winRate)
    TeamMetric.GOLD_PER_MIN -> stats.goldPerMin.toString()
    TeamMetric.AVG_DURATION -> Formatters.clock(stats.avgDuration)
    TeamMetric.FIRST_BLOOD, TeamMetric.FIRST_TOWER, TeamMetric.FIRST_DRAGON -> percentLabel(value(stats))
    // Sense cap baró a les seves partides (o dades antigues sense `baronShare`), no hi ha percentatge.
    TeamMetric.BARON_SHARE -> if (stats.baronShare.known) percentLabel(stats.baronShare.rate) else "–"
    else -> decimal(value(stats))
}

private val TeamColumnWidth = 116.dp
private val ValueColumnWidth = 68.dp
private val HeaderHeight = 44.dp
private val RowHeight = 48.dp

/**
 * Taula d'equips de la competició: la columna de l'equip fixa a l'esquerra i les estadístiques a la
 * dreta, que es desplacen en horitzontal totes alhora. Per defecte, per ordre alfabètic; tocant la
 * capçalera d'una columna s'ordena per aquella estadística (i tornant-la a tocar, al revés), i tocant
 * «Equip» es torna a l'ordre alfabètic. La columna per la qual s'ordena es ressalta.
 *
 * Amb [showStats] `false` (resultats amagats) només surten els equips.
 */
@Composable
internal fun TeamsTable(
    rows: List<TeamRow>,
    sort: TeamSort,
    columns: List<TeamMetric>,
    showStats: Boolean,
    onSort: (TeamMetric?) -> Unit,
    onOpenTeam: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sorted = sort.apply(rows)
    val scroll = rememberScrollState()
    val shown = if (showStats) columns else emptyList()
    val widths = columnWidths(shown)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface),
    ) {
        // Capçalera.
        Row(Modifier.fillMaxWidth().height(HeaderHeight), verticalAlignment = Alignment.CenterVertically) {
            HeaderCell(
                label = stringResource(R.string.standings_team),
                active = sort.metric == null,
                arrow = null,
                width = TeamColumnWidth,
                align = Alignment.CenterStart,
                onClick = { onSort(null) },
            )
            ScrollingCells(scroll) {
                shown.forEach { column ->
                    HeaderCell(
                        label = column.header(),
                        active = sort.metric == column,
                        arrow = if (sort.metric == column) sort.descending else null,
                        width = widths.getValue(column),
                        align = Alignment.Center,
                        onClick = { onSort(column) },
                    )
                }
            }
        }
        HorizontalDivider(color = RiotColors.Divider, thickness = 1.dp)
        sorted.forEachIndexed { index, row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(RowHeight)
                    .background(if (index % 2 == 1) RiotColors.SurfaceHigh.copy(alpha = 0.45f) else Color.Transparent)
                    .clickable { onOpenTeam(row.team.id) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.width(TeamColumnWidth).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RemoteLogo(url = row.team.image, fallbackText = row.team.code, size = 24.dp, contentDescription = row.team.name)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        row.team.code,
                        style = MaterialTheme.typography.titleSmall,
                        color = RiotColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ScrollingCells(scroll) {
                    shown.forEach { column ->
                        val stats = row.stats?.takeIf { row.hasStats }
                        Box(
                            Modifier
                                .width(widths.getValue(column))
                                .height(RowHeight)
                                .background(if (sort.metric == column) RiotColors.Gold.copy(alpha = 0.08f) else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stats?.let { column.format(it) } ?: "–",
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                color = if (sort.metric == column) RiotColors.TextPrimary else RiotColors.TextSecondary,
                                fontWeight = if (sort.metric == column) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Cel·les d'estadístiques d'una fila: totes les files comparteixen [scroll] i es desplacen juntes. */
@Composable
private fun ScrollingCells(scroll: ScrollState, content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) { content() }
}

/**
 * Amplada de cada columna: com a mínim [ValueColumnWidth] i, si el nom no hi cap en una línia, la
 * del nom (en negreta, com quan la columna és l'activa) més la fletxa i els marges. Així cap
 * capçalera no ocupa dues línies ni tapa la fletxa.
 */
@Composable
private fun columnWidths(columns: List<TeamMetric>): Map<TeamMetric, Dp> {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
    return columns.associateWith { column ->
        val text = measurer.measure(column.header(), style, maxLines = 1, softWrap = false).size.width
        val needed = with(density) { text.toDp() } + ArrowGap + ArrowSize + HeaderPadding * 2
        maxOf(ValueColumnWidth, needed)
    }
}

/**
 * Capçalera d'una columna, en una sola línia: el nom, centrat, i a la columna activa la fletxa del
 * sentit de l'ordre al costat (el nom i la fletxa es centren junts). L'amplada de la columna ja
 * compta la fletxa ([columnWidths]), de manera que sempre hi cap.
 */
@Composable
private fun HeaderCell(label: String, active: Boolean, arrow: Boolean?, width: Dp, align: Alignment, onClick: () -> Unit) {
    val start = align == Alignment.CenterStart
    Row(
        Modifier
            .width(width)
            .height(HeaderHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = if (start) 10.dp else HeaderPadding, end = HeaderPadding),
        horizontalArrangement = if (start) Arrangement.Start else Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) RiotColors.Gold else RiotColors.TextTertiary,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
        )
        // Sense fletxa, el nom queda centrat a la columna; amb fletxa, el nom i la fletxa, junts.
        if (arrow != null) {
            Spacer(Modifier.width(ArrowGap))
            Icon(
                if (arrow) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                contentDescription = null,
                tint = RiotColors.Gold,
                modifier = Modifier.size(ArrowSize),
            )
        }
    }
}

/** Fletxa de l'ordre a la capçalera: mida, separació del nom i marge de cada costat de la cel·la. */
private val ArrowSize = 14.dp
private val ArrowGap = 2.dp
private val HeaderPadding = 8.dp
