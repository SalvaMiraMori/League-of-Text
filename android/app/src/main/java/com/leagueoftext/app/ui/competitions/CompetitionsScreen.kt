package com.leagueoftext.app.ui.competitions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.leagueoftext.app.AppContainer
import com.leagueoftext.app.R
import com.leagueoftext.app.appContainer
import com.leagueoftext.app.data.Competition
import com.leagueoftext.app.data.CompetitionState
import com.leagueoftext.app.ui.components.EmptyState
import com.leagueoftext.app.ui.components.LiveBadge
import com.leagueoftext.app.ui.components.LoadingState
import com.leagueoftext.app.ui.components.ManualRefresh
import com.leagueoftext.app.ui.components.RefreshableContent
import com.leagueoftext.app.ui.components.RemoteLogo
import com.leagueoftext.app.ui.components.ScreenHeader
import com.leagueoftext.app.ui.components.SectionHeader
import com.leagueoftext.app.ui.theme.RiotColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class CompetitionsUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    /** En curs (amb partits en directe primer). */
    val active: List<Competition> = emptyList(),
    val upcoming: List<Competition> = emptyList(),
    val completed: List<Competition> = emptyList(),
    val followed: Set<String> = emptySet(),
    val refreshing: Boolean = false,
) {
    val isEmpty: Boolean get() = active.isEmpty() && upcoming.isEmpty() && completed.isEmpty()
}

class CompetitionsViewModel(private val container: AppContainer) : ViewModel() {

    private val repository = container.competitions
    private val manualRefresh = ManualRefresh(this)

    val uiState: StateFlow<CompetitionsUiState> = combine(
        repository.all,
        container.subscriptions.competitions,
        manualRefresh.refreshing,
    ) { feed, followed, refreshing ->
        val list = feed.data
        CompetitionsUiState(
            loading = feed.loading,
            error = feed.error != null && list.isEmpty(),
            active = list.filter { it.isActive }
                .sortedWith(compareByDescending<Competition> { it.live }.thenBy { it.startTime }),
            upcoming = list.filter { !it.isActive && it.state == CompetitionState.UPCOMING }.sortedBy { it.startTime },
            completed = list.filter { !it.isActive && it.state == CompetitionState.COMPLETED }
                .sortedByDescending { it.endTime ?: it.startTime },
            followed = followed,
            refreshing = refreshing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CompetitionsUiState())

    fun refresh() = manualRefresh.launch { repository.refreshAll() }
}

@Composable
fun CompetitionsRoute(onOpenCompetition: (String) -> Unit) {
    val container = LocalContext.current.appContainer
    val viewModel: CompetitionsViewModel = viewModel(factory = viewModelFactory { initializer { CompetitionsViewModel(container) } })
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    RefreshableContent(refreshing = state.refreshing, onRefresh = viewModel::refresh) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
            item(key = "header") { ScreenHeader(stringResource(R.string.tab_competitions)) }
            when {
                state.isEmpty && state.loading -> item(key = "loading") { LoadingState() }
                state.isEmpty -> item(key = "empty") {
                    EmptyState(
                        Icons.Outlined.EmojiEvents,
                        stringResource(if (state.error) R.string.error_title_competitions else R.string.empty_competitions_title),
                        stringResource(if (state.error) R.string.error_message else R.string.empty_competitions_message),
                    )
                }
                else -> {
                    section(R.string.competitions_active, state.active, state.followed, onOpenCompetition)
                    section(R.string.competitions_upcoming, state.upcoming, state.followed, onOpenCompetition)
                    section(R.string.competitions_completed, state.completed, state.followed, onOpenCompetition)
                }
            }
        }
    }
}

private fun LazyListScope.section(
    titleRes: Int,
    competitions: List<Competition>,
    followed: Set<String>,
    onOpen: (String) -> Unit,
) {
    if (competitions.isEmpty()) return
    item(key = "section-$titleRes") { SectionHeader(stringResource(titleRes)) }
    items(competitions, key = { "competition-${it.id}" }) { competition ->
        CompetitionRow(
            competition = competition,
            followed = competition.id in followed,
            onClick = { onOpen(competition.id) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
        )
    }
}

@Composable
internal fun CompetitionRow(competition: Competition, followed: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompetitionLogo(competition, size = 44.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = competition.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = RiotColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (followed) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Filled.NotificationsActive,
                        contentDescription = stringResource(R.string.following_label),
                        tint = RiotColors.Gold,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = competitionSubtitle(competition),
                style = MaterialTheme.typography.bodyMedium,
                color = RiotColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        when {
            competition.live -> LiveBadge()
            competition.isActive -> StateChip(stringResource(R.string.competition_active_badge), RiotColors.Win)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = RiotColors.TextTertiary,
        )
    }
}

/** «Swiss · 23 d'oct. – 14 de nov.»: la fase actual (si està en curs) i les dates. */
@Composable
internal fun competitionSubtitle(competition: Competition): String {
    val dates = dateRange(competition.startTime, competition.endTime)
    val phase = competition.currentPhase?.name?.takeIf { it.isNotBlank() && competition.isActive }
    return listOfNotNull(phase, dates.ifBlank { null }).joinToString(" · ")
}

@Composable
internal fun CompetitionLogo(competition: Competition, size: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(RiotColors.Background),
        contentAlignment = Alignment.Center,
    ) {
        val league = competition.league
        RemoteLogo(
            url = league?.image.orEmpty(),
            fallbackText = league?.name ?: competition.name,
            size = size * 0.62f,
            contentDescription = competition.name,
        )
    }
}

@Composable
internal fun StateChip(text: String, color: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, color = color, style = MaterialTheme.typography.labelSmall)
    }
}
