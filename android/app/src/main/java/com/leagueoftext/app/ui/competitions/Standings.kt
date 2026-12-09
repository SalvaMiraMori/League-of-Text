package com.leagueoftext.app.ui.competitions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.leagueoftext.app.R
import com.leagueoftext.app.data.BracketMatch
import com.leagueoftext.app.data.BracketRound
import com.leagueoftext.app.data.BracketSection
import com.leagueoftext.app.data.BracketSlot
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.Phase
import com.leagueoftext.app.data.PhaseFormat
import com.leagueoftext.app.data.Standing
import com.leagueoftext.app.data.StandingStatus
import com.leagueoftext.app.ui.Formatters
import com.leagueoftext.app.ui.components.RemoteLogo
import com.leagueoftext.app.ui.match.tabular
import com.leagueoftext.app.ui.theme.RiotColors

/**
 * Classificació d'una fase: taula per a la fase suïssa i les lligues, quadre per a les eliminatòries.
 * Tocar un equip obre la seva pàgina; tocar un partit del quadre, el partit.
 */
@Composable
internal fun PhaseStandings(
    phase: Phase,
    onOpenTeam: (String) -> Unit,
    onOpenMatch: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        phase.format == PhaseFormat.DOUBLE_ELIMINATION && phase.rounds.isNotEmpty() -> DoubleBracket(phase.rounds, onOpenMatch, modifier)
        phase.format == PhaseFormat.BRACKET && phase.rounds.isNotEmpty() -> Bracket(phase.rounds, onOpenMatch, modifier)
        phase.format == PhaseFormat.SWISS && phase.rounds.isNotEmpty() -> Column(modifier) {
            SwissRounds(phase.rounds, onOpenMatch)
            StandingsTable(phase, onOpenTeam)
        }
        phase.standings.isEmpty() -> Hint(
            stringResource(R.string.phase_no_teams),
            modifier.padding(horizontal = 20.dp, vertical = 24.dp),
        )
        else -> StandingsTable(phase, onOpenTeam, modifier)
    }
}

private val RankWidth = 28.dp
private val RecordWidth = 52.dp

@Composable
private fun StandingsTable(phase: Phase, onOpenTeam: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderText("#", Modifier.width(RankWidth), TextAlign.Center)
            HeaderText(stringResource(R.string.standings_team), Modifier.weight(1f).padding(start = 8.dp))
            HeaderText(stringResource(R.string.standings_matches), Modifier.width(RecordWidth), TextAlign.Center)
            HeaderText(stringResource(R.string.standings_games), Modifier.width(RecordWidth), TextAlign.Center)
        }
        HorizontalDivider(color = RiotColors.Divider, thickness = 1.dp)
        phase.standings.forEachIndexed { index, row ->
            StandingRow(row, onClick = { onOpenTeam(row.team.id) })
            if (index < phase.standings.lastIndex) {
                // Línia daurada entre els classificats i la resta (fase suïssa).
                val next = phase.standings[index + 1]
                val boundary = row.status == StandingStatus.QUALIFIED && next.status != StandingStatus.QUALIFIED
                HorizontalDivider(
                    color = if (boundary) RiotColors.Gold.copy(alpha = 0.5f) else RiotColors.Divider.copy(alpha = 0.6f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
        if (phase.format == PhaseFormat.SWISS) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendDot(RiotColors.Win)
                Hint(stringResource(R.string.standing_qualified), Modifier.padding(start = 6.dp, end = 16.dp))
                LegendDot(RiotColors.TextTertiary)
                Hint(stringResource(R.string.standing_eliminated), Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun HeaderText(text: String, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = RiotColors.TextTertiary, textAlign = align, modifier = modifier)
}

@Composable
private fun LegendDot(color: Color) {
    Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
}

@Composable
private fun StandingRow(row: Standing, onClick: () -> Unit) {
    val eliminated = row.status == StandingStatus.ELIMINATED
    val textColor = if (eliminated) RiotColors.TextTertiary else RiotColors.TextPrimary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(RankWidth), contentAlignment = Alignment.Center) {
            Text(
                text = row.rank.toString(),
                style = MaterialTheme.typography.labelLarge.tabular(),
                color = when (row.status) {
                    StandingStatus.QUALIFIED -> RiotColors.Win
                    StandingStatus.ELIMINATED -> RiotColors.TextTertiary
                    null -> RiotColors.TextSecondary
                },
            )
        }
        Spacer(Modifier.width(8.dp))
        RemoteLogo(url = row.team.image, fallbackText = row.team.code, size = 28.dp, contentDescription = row.team.name)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(row.team.code, style = MaterialTheme.typography.titleSmall, color = textColor, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                row.team.name,
                style = MaterialTheme.typography.bodySmall,
                color = RiotColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            row.record,
            style = MaterialTheme.typography.titleSmall.tabular(),
            color = textColor,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(RecordWidth),
        )
        Text(
            row.gameRecord,
            style = MaterialTheme.typography.bodyMedium.tabular(),
            color = RiotColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(RecordWidth),
        )
    }
}

// --------------------------------------------------------------------------- quadre

private val BracketCardWidth = 168.dp
private val BracketCardHeight = 72.dp
private val BracketGap = 12.dp

/**
 * Quadre d'eliminatòries: una columna per ronda, que es desplaça en horitzontal. Cada columna té la
 * mateixa alçada (la de la primera ronda) i hi reparteix els seus partits, de manera que cada partit
 * queda a l'altura dels dos de la ronda anterior d'on surten els seus equips.
 */
@Composable
private fun Bracket(rounds: List<BracketRound>, onOpenMatch: (String) -> Unit, modifier: Modifier = Modifier) {
    val maxMatches = rounds.maxOf { it.matches.size }.coerceAtLeast(1)
    val columnHeight = BracketCardHeight * maxMatches + BracketGap * (maxMatches - 1)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        rounds.forEachIndexed { index, round ->
            Column(Modifier.width(BracketCardWidth)) {
                Text(
                    roundName(round.name, index),
                    style = MaterialTheme.typography.labelLarge,
                    color = RiotColors.TextSecondary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Column(
                    modifier = Modifier.height(columnHeight),
                    verticalArrangement = Arrangement.SpaceAround,
                ) {
                    round.matches.forEach { match -> BracketCard(match, onOpenMatch) }
                }
            }
        }
    }
}

/**
 * Quadre de doble eliminació, com l'oficial: una columna per ronda («Ronda 1», «Ronda 2»…); a dalt
 * el quadre de guanyadors, a sota (amb l'etiqueta «Quadre de perdedors») el de perdedors, i el partit
 * decisiu a la columna de la dreta, centrat entre tots dos.
 */
@Composable
private fun DoubleBracket(rounds: List<BracketRound>, onOpenMatch: (String) -> Unit, modifier: Modifier = Modifier) {
    fun columnOf(round: BracketRound, index: Int) = round.column.takeIf { it > 0 } ?: (index + 1)
    val indexed = rounds.mapIndexed { index, round -> columnOf(round, index) to round }
    fun height(section: BracketSection): androidx.compose.ui.unit.Dp {
        val most = indexed.filter { it.second.section == section }.maxOfOrNull { it.second.matches.size } ?: 0
        return if (most == 0) 0.dp else BracketCardHeight * most + BracketGap * (most - 1)
    }
    val upperHeight = height(BracketSection.UPPER)
    val lowerHeight = height(BracketSection.LOWER)
    val labelHeight = if (lowerHeight > 0.dp) 36.dp else 0.dp
    val columns = indexed.maxOf { it.first }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        for (column in 1..columns) {
            val inColumn = indexed.filter { it.first == column }.map { it.second }
            val decider = inColumn.firstOrNull { it.section == BracketSection.FINAL }
            Column(Modifier.width(BracketCardWidth)) {
                Text(
                    if (decider != null) roundName(decider.name, column - 1) else stringResource(R.string.round_n, column),
                    style = MaterialTheme.typography.labelLarge,
                    color = RiotColors.TextSecondary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                if (decider != null) {
                    Column(
                        modifier = Modifier.height(upperHeight + labelHeight + lowerHeight),
                        verticalArrangement = Arrangement.spacedBy(BracketGap, Alignment.CenterVertically),
                    ) {
                        decider.matches.forEach { BracketCard(it, onOpenMatch) }
                    }
                } else {
                    BracketBlock(inColumn.firstOrNull { it.section == BracketSection.UPPER }, upperHeight, onOpenMatch)
                    Box(Modifier.height(labelHeight), contentAlignment = Alignment.BottomStart) {
                        if (column == 1 && labelHeight > 0.dp) {
                            Text(
                                stringResource(R.string.bracket_lower),
                                style = MaterialTheme.typography.labelLarge,
                                color = RiotColors.TextSecondary,
                                modifier = Modifier.padding(bottom = 6.dp),
                            )
                        }
                    }
                    BracketBlock(inColumn.firstOrNull { it.section == BracketSection.LOWER }, lowerHeight, onOpenMatch)
                }
            }
        }
    }
}

/**
 * Fase suïssa com el quadre oficial: una columna per ronda («Ronda 1», «Ronda 2»…) i, a cada columna,
 * els partits agrupats pel balanç amb què hi arribaven els equips («1-0», «0-1»…). Les columnes es
 * desplacen en horitzontal; a sota hi ha la taula de la classificació.
 */
@Composable
private fun SwissRounds(rounds: List<BracketRound>, onOpenMatch: (String) -> Unit) {
    val columns = rounds.mapIndexed { index, round -> (round.column.takeIf { it > 0 } ?: (index + 1)) to round }
        .groupBy({ it.first }, { it.second })
        .toSortedMap()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(SwissColumnGap),
    ) {
        columns.forEach { (column, groups) ->
            Column(Modifier.width(SwissGroupWidth)) {
                Text(
                    stringResource(R.string.round_n, column),
                    style = MaterialTheme.typography.titleSmall,
                    color = RiotColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    groups.forEach { group -> SwissGroup(group, onOpenMatch) }
                }
            }
        }
    }
}

/** Separació entre les columnes (rondes) de la fase suïssa. */
private val SwissColumnGap = 32.dp

/** Amplada d'un grup: la targeta del partit i el marge interior del requadre. */
private val SwissGroupWidth = BracketCardWidth + 16.dp

/**
 * Un grup d'una ronda de la fase suïssa, en un requadre propi: capçalera amb el balanç i el nombre de
 * partits, i les targetes a sota. El color diu què s'hi juga: verd si el guanyador es classifica (2
 * victòries), vermell si el perdedor queda eliminat (2 derrotes), daurat si totes dues coses (2-2).
 */
@Composable
private fun SwissGroup(group: BracketRound, onOpenMatch: (String) -> Unit) {
    val accent = swissAccent(group.name)
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .width(SwissGroupWidth)
            .clip(shape)
            .background(RiotColors.SurfaceHigh)
            .border(1.dp, accent.copy(alpha = 0.55f), shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(accent.copy(alpha = 0.16f))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                group.name,
                style = MaterialTheme.typography.titleSmall.tabular(),
                color = if (accent == RiotColors.TextTertiary) RiotColors.GoldLight else accent,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                pluralStringResource(R.plurals.calendar_matches, group.matches.size, group.matches.size),
                style = MaterialTheme.typography.labelSmall,
                color = RiotColors.TextSecondary,
            )
        }
        Column(
            Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            group.matches.forEach { BracketCard(it, onOpenMatch) }
        }
    }
}

/** Color d'un grup segons el balanç («2-1»): vegeu [SwissGroup]. */
private fun swissAccent(record: String): Color {
    val parts = record.split('-').mapNotNull { it.trim().toIntOrNull() }
    if (parts.size != 2) return RiotColors.TextTertiary
    val (wins, losses) = parts
    val decidesQualification = wins == SWISS_TARGET - 1
    val decidesElimination = losses == SWISS_TARGET - 1
    return when {
        decidesQualification && decidesElimination -> RiotColors.Gold
        decidesQualification -> RiotColors.Win
        decidesElimination -> RiotColors.Live
        else -> RiotColors.TextTertiary
    }
}

/** Victòries per classificar-se (i derrotes per quedar eliminat) a la fase suïssa (`SWISS_TARGET` del backend). */
private const val SWISS_TARGET = 3

/** Partits d'una ronda repartits en l'alçada del seu quadre (buit si la columna no en té). */
@Composable
private fun BracketBlock(round: BracketRound?, height: androidx.compose.ui.unit.Dp, onOpenMatch: (String) -> Unit) {
    Column(Modifier.height(height), verticalArrangement = Arrangement.SpaceAround) {
        round?.matches?.forEach { BracketCard(it, onOpenMatch) }
    }
}

@Composable
private fun BracketCard(match: BracketMatch, onOpenMatch: (String) -> Unit) {
    val clickable = match.state != MatchState.SCHEDULED && match.matchId.isNotBlank()
    Column(
        modifier = Modifier
            .width(BracketCardWidth)
            .height(BracketCardHeight)
            .clip(RoundedCornerShape(10.dp))
            .background(RiotColors.Surface)
            .then(if (clickable) Modifier.clickable { onOpenMatch(match.matchId) } else Modifier),
    ) {
        BracketSlotRow(match, match.top, isTop = true, Modifier.weight(1f))
        HorizontalDivider(color = RiotColors.Divider, thickness = 1.dp)
        BracketSlotRow(match, match.bottom, isTop = false, Modifier.weight(1f))
    }
}

@Composable
private fun BracketSlotRow(match: BracketMatch, slot: BracketSlot, isTop: Boolean, modifier: Modifier) {
    val decided = match.state == MatchState.COMPLETED && match.winnerId != null
    val winner = decided && match.winnerId == slot.team.id
    val color = when {
        slot.team.isTbd -> RiotColors.TextTertiary
        decided && !winner -> RiotColors.TextTertiary
        else -> RiotColors.TextPrimary
    }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight(0.6f).background(if (winner) RiotColors.Gold else Color.Transparent))
        Spacer(Modifier.width(6.dp))
        RemoteLogo(url = slot.team.image, fallbackText = slot.team.code, size = 20.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            slot.team.code,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            fontWeight = if (winner) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        val score = when {
            match.state == MatchState.SCHEDULED -> match.startTime?.takeIf { isTop }?.let { Formatters.shortDate(it) }
            else -> slot.wins.toString()
        }
        if (score != null) {
            Text(
                score,
                style = (if (match.state == MatchState.SCHEDULED) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge).tabular(),
                color = if (match.state == MatchState.LIVE) RiotColors.Live else color,
                fontWeight = if (winner) FontWeight.ExtraBold else FontWeight.Normal,
            )
        }
    }
}
