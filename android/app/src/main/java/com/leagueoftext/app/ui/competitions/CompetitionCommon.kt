package com.leagueoftext.app.ui.competitions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.leagueoftext.app.R
import com.leagueoftext.app.data.Match
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.Phase
import com.leagueoftext.app.data.PhaseState
import com.leagueoftext.app.ui.Formatters
import com.leagueoftext.app.ui.theme.RiotColors
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** «15 d'oct. – 14 de nov.» (o un sol dia). Buit si no se saben les dates. */
fun dateRange(start: Instant?, end: Instant?, locale: Locale = Locale.getDefault()): String {
    if (start == null) return ""
    val format = DateTimeFormatter.ofPattern("d MMM", locale)
    val first = Formatters.localDate(start)
    val last = end?.let { Formatters.localDate(it) } ?: first
    return if (first == last) format.format(first) else "${format.format(first)} – ${format.format(last)}"
}

/** Un decimal amb el separador de l'idioma: 3.25 -> «3,3» en català. */
fun decimal(value: Double, locale: Locale = Locale.getDefault()): String = String.format(locale, "%.1f", value)

/** Percentatge sense decimals: 0.625 -> «63%». */
fun percentLabel(rate: Double): String = "${Math.round(rate * 100)}%"

/**
 * Barra superior de la competició i de l'equip: enrere, el títol i el botó per seguir-lo
 * (campaneta amb «Segueix» / «Seguint»).
 */
@Composable
internal fun FollowTopBar(
    title: String,
    followed: Boolean,
    followLabel: String,
    unfollowLabel: String,
    onBack: () -> Unit,
    onToggleFollow: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = RiotColors.TextPrimary)
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = RiotColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        if (onToggleFollow != null) {
            FollowButton(followed, if (followed) unfollowLabel else followLabel, onToggleFollow)
        }
    }
}

@Composable
internal fun FollowButton(followed: Boolean, description: String, onClick: () -> Unit) {
    val color = if (followed) RiotColors.Gold else RiotColors.TextPrimary
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (followed) RiotColors.Gold.copy(alpha = 0.14f) else RiotColors.Chip)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (followed) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(if (followed) R.string.following_label else R.string.follow_label),
            style = MaterialTheme.typography.labelLarge,
            color = color,
        )
    }
}

/**
 * Amaga la classificació, el quadre i les estadístiques quan l'usuari té activat «Amaga els
 * resultats» (revelen qui ha guanyat), com el detall d'un partit.
 */
@Composable
internal fun SpoilerGate(onReveal: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.VisibilityOff, contentDescription = null, tint = RiotColors.TextSecondary, modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.spoilers_hidden_title),
            style = MaterialTheme.typography.titleMedium,
            color = RiotColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.competition_spoilers_message),
            style = MaterialTheme.typography.bodyMedium,
            color = RiotColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(RiotColors.Gold)
                .clickable(role = Role.Button, onClick = onReveal)
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            Text(stringResource(R.string.action_show_results), style = MaterialTheme.typography.labelLarge, color = Color.Black)
        }
    }
}

/** Fila de fases de la competició: la seleccionada amb vora i la que es juga ara amb un punt. */
@Composable
internal fun PhaseChips(phases: List<Phase>, selectedId: String?, currentId: String?, onSelect: (String) -> Unit) {
    if (phases.size < 2) return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
    ) {
        items(phases, key = { it.id }) { phase ->
            val selected = phase.id == selectedId
            val shape = RoundedCornerShape(10.dp)
            Row(
                modifier = Modifier
                    .clip(shape)
                    .background(if (selected) RiotColors.SurfaceHigh else RiotColors.Chip)
                    .then(if (selected) Modifier.border(1.dp, RiotColors.Gold, shape) else Modifier)
                    .clickable(role = Role.Tab) { onSelect(phase.id) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (phase.state == PhaseState.LIVE || (phase.id == currentId && phase.state != PhaseState.COMPLETED)) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (phase.state == PhaseState.LIVE) RiotColors.Live else RiotColors.Win),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = phase.name.ifBlank { stringResource(R.string.phase_main) },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) RiotColors.TextPrimary else RiotColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Partits d'una llista separats per estat: en directe, pròxims (per data) i jugats (el més recent primer). */
internal data class MatchGroups(val live: List<Match>, val upcoming: List<Match>, val played: List<Match>) {
    val isEmpty: Boolean get() = live.isEmpty() && upcoming.isEmpty() && played.isEmpty()

    companion object {
        fun of(matches: List<Match>) = MatchGroups(
            live = matches.filter { it.state == MatchState.LIVE }.sortedBy { it.startTime },
            upcoming = matches.filter { it.state == MatchState.SCHEDULED }.sortedBy { it.startTime },
            played = matches.filter { it.state == MatchState.COMPLETED }.sortedByDescending { it.startTime },
        )
    }
}

/** Nom d'una ronda del quadre (`final`, `semifinals`… del backend). */
@Composable
internal fun roundName(name: String, index: Int): String = when (name) {
    "final" -> stringResource(R.string.round_final)
    "semifinals" -> stringResource(R.string.round_semifinals)
    "quarterfinals" -> stringResource(R.string.round_quarterfinals)
    "round_of_16" -> stringResource(R.string.round_of_16)
    "round_of_32" -> stringResource(R.string.round_of_32)
    else -> stringResource(R.string.round_n, index + 1)
}

/** Text petit en gris (subtítols i notes). */
@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = RiotColors.TextTertiary,
        modifier = modifier,
    )
}
