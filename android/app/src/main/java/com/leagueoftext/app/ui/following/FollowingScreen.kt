package com.leagueoftext.app.ui.following

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.leagueoftext.app.data.FollowedTeam
import com.leagueoftext.app.data.Match
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.followedTeams
import com.leagueoftext.app.data.isFollowedMatch
import com.leagueoftext.app.ui.competitions.CompetitionRow
import com.leagueoftext.app.ui.competitions.FollowTopBar
import com.leagueoftext.app.ui.components.EmptyState
import com.leagueoftext.app.ui.components.LoadingState
import com.leagueoftext.app.ui.components.ManualRefresh
import com.leagueoftext.app.ui.components.MatchCard
import com.leagueoftext.app.ui.components.RefreshableContent
import com.leagueoftext.app.ui.components.RemoteLogo
import com.leagueoftext.app.ui.components.ScreenHeader
import com.leagueoftext.app.ui.components.SectionHeader
import com.leagueoftext.app.ui.theme.RiotColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class FollowingUiState(
    val loading: Boolean = true,
    /** Competicions seguides (les que el backend ja ha calculat), de la més recent a la més antiga. */
    val competitions: List<Competition> = emptyList(),
    /** Equips seguits, amb la competició on s'obre la seva pàgina. */
    val teams: List<FollowedTeam> = emptyList(),
    val live: List<Match> = emptyList(),
    val upcoming: List<Match> = emptyList(),
    val finished: List<Match> = emptyList(),
    val subscriptions: Set<String> = emptySet(),
    val hideScores: Boolean = true,
    val revealed: Set<String> = emptySet(),
    val refreshing: Boolean = false,
) {
    val hasMatches: Boolean get() = live.isNotEmpty() || upcoming.isNotEmpty() || finished.isNotEmpty()
    val isEmpty: Boolean get() = competitions.isEmpty() && teams.isEmpty() && !hasMatches
}

class FollowingViewModel(private val container: AppContainer) : ViewModel() {

    private val revealed = MutableStateFlow<Set<String>>(emptySet())
    private val matches = container.matches
    private val manualRefresh = ManualRefresh(this)

    private val prefs = combine(container.subscriptions.subscriptions, container.settings.hideScores, revealed, manualRefresh.refreshing) { subs, hide, shown, refreshing ->
        Prefs(subs, hide, shown, refreshing)
    }

    /** Competicions i equips seguits, a partir de la llista de competicions i de les pàgines d'equip. */
    private val follows = combine(
        container.competitions.all,
        container.teams.all,
        container.subscriptions.competitions,
        container.subscriptions.teams,
    ) { feed, profiles, competitionIds, teamIds ->
        Follows(
            loading = feed.loading,
            competitions = feed.data.filter { it.id in competitionIds }
                .sortedWith(compareByDescending<Competition> { it.live }.thenByDescending { it.isActive }.thenByDescending { it.startTime }),
            teams = followedTeams(teamIds, feed.data, profiles.data),
            competitionIds = competitionIds,
            teamIds = teamIds,
        )
    }

    val uiState: StateFlow<FollowingUiState> =
        combine(matches.live, matches.scheduled, matches.completed, prefs, follows) { live, scheduled, completed, (subs, hide, shown, refreshing), f ->
            // Partits seguits directament i els dels equips i competicions seguits.
            val followed = { match: Match -> isFollowedMatch(match, subs, f.teamIds, f.competitionIds) }
            FollowingUiState(
                loading = live.loading || scheduled.loading || completed.loading || f.loading,
                competitions = f.competitions,
                teams = f.teams,
                live = live.data.filter(followed),
                upcoming = scheduled.data.filter(followed),
                finished = completed.data.filter(followed),
                subscriptions = subs,
                hideScores = hide,
                revealed = shown,
                refreshing = refreshing,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FollowingUiState())

    fun refresh() = manualRefresh.launch {
        matches.refreshLists()
        container.competitions.refreshAll()
        container.teams.refreshAll()
    }

    fun revealScore(matchId: String) = revealed.update { it + matchId }

    fun toggleSubscription(matchId: String) = container.subscriptions.toggle(matchId)

    fun toggleTeam(teamId: String) = container.subscriptions.toggleTeam(teamId)

    private data class Prefs(val subs: Set<String>, val hide: Boolean, val shown: Set<String>, val refreshing: Boolean)

    private data class Follows(
        val loading: Boolean,
        val competitions: List<Competition>,
        val teams: List<FollowedTeam>,
        val competitionIds: Set<String>,
        val teamIds: Set<String>,
    )
}

@Composable
fun FollowingRoute(
    onOpenMatch: (String) -> Unit,
    onOpenCompetition: (String) -> Unit,
    onOpenTeam: (teamId: String) -> Unit,
    /** Des del Perfil: barra amb el botó enrere en lloc del títol gran de pestanya. */
    onBack: (() -> Unit)? = null,
) {
    val container = LocalContext.current.appContainer
    val viewModel: FollowingViewModel = viewModel(factory = viewModelFactory { initializer { FollowingViewModel(container) } })
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        if (onBack != null) {
            FollowTopBar(
                title = stringResource(R.string.tab_following),
                followed = false,
                followLabel = "",
                unfollowLabel = "",
                onBack = onBack,
                onToggleFollow = null,
            )
        }
        RefreshableContent(refreshing = state.refreshing, onRefresh = viewModel::refresh) {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
                if (onBack == null) item(key = "header") { ScreenHeader(stringResource(R.string.tab_following)) }
                when {
                    state.isEmpty && state.loading -> item(key = "loading") { LoadingState() }
                    state.isEmpty -> item(key = "empty") {
                        EmptyState(
                            Icons.Outlined.NotificationsNone,
                            stringResource(R.string.empty_following_title),
                            stringResource(R.string.empty_following_message),
                        )
                    }
                    else -> {
                        // 1. Competicions.
                        if (state.competitions.isNotEmpty()) {
                            item(key = "group-competitions") { GroupHeader(stringResource(R.string.following_competitions)) }
                            items(state.competitions, key = { "following-competition-${it.id}" }) { competition ->
                                CompetitionRow(
                                    competition = competition,
                                    followed = true,
                                    onClick = { onOpenCompetition(competition.id) },
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                                )
                            }
                        }
                        // 2. Equips.
                        if (state.teams.isNotEmpty()) {
                            item(key = "group-teams") { GroupHeader(stringResource(R.string.following_teams)) }
                            items(state.teams, key = { "following-team-${it.teamId}" }) { team ->
                                FollowedTeamRow(
                                    team = team,
                                    // La pàgina de l'equip (pestanya Equips) s'obre sempre: com a mínim mostra els seus partits.
                                    onClick = { onOpenTeam(team.teamId) },
                                    onUnfollow = { viewModel.toggleTeam(team.teamId) },
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                                )
                            }
                        }
                        // 3. Partits.
                        if (state.hasMatches) {
                            item(key = "group-matches") { GroupHeader(stringResource(R.string.following_matches)) }
                            section(R.string.tab_live, state.live, state, viewModel, onOpenMatch)
                            section(R.string.tab_upcoming, state.upcoming, state, viewModel, onOpenMatch)
                            section(R.string.tab_results, state.finished, state, viewModel, onOpenMatch)
                        }
                    }
                }
            }
        }
    }
}

/** Capçalera de cada bloc de Seguint (Competicions, Equips, Partits): més gran que la dels apartats. */
@Composable
private fun GroupHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = RiotColors.TextPrimary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp),
    )
}

/**
 * Un equip seguit: logotip, codi, nom i la competició que més interessa, i la campaneta per deixar-lo
 * de seguir. En tocar-lo s'obre la seva pàgina (pestanya Equips).
 */
@Composable
private fun FollowedTeamRow(team: FollowedTeam, onClick: (() -> Unit)?, onUnfollow: () -> Unit, modifier: Modifier = Modifier) {
    val info = team.team
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RemoteLogo(url = info?.image.orEmpty(), fallbackText = info?.code ?: "?", size = 40.dp, contentDescription = info?.name)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = info?.code ?: team.teamId,
                style = MaterialTheme.typography.titleMedium,
                color = RiotColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = listOfNotNull(info?.name, team.competition?.name).joinToString(" · ")
                    .ifBlank { stringResource(R.string.following_team_no_data) },
                style = MaterialTheme.typography.bodyMedium,
                color = RiotColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onUnfollow) {
            Icon(
                Icons.Filled.NotificationsActive,
                contentDescription = stringResource(R.string.action_unfollow_team),
                tint = RiotColors.Gold,
            )
        }
        if (onClick != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = RiotColors.TextTertiary)
        }
    }
}

private fun LazyListScope.section(
    titleRes: Int,
    matches: List<Match>,
    state: FollowingUiState,
    viewModel: FollowingViewModel,
    onOpenMatch: (String) -> Unit,
) {
    if (matches.isEmpty()) return
    item(key = "section-$titleRes") { SectionHeader(stringResource(titleRes)) }
    items(matches, key = { "following-${it.id}" }) { match ->
        MatchCard(
            match = match,
            subscribed = match.id in state.subscriptions,
            scoreHidden = state.hideScores && match.id !in state.revealed,
            onRevealScore = { viewModel.revealScore(match.id) },
            onToggleSubscription = { viewModel.toggleSubscription(match.id) },
            onClick = if (match.state == MatchState.SCHEDULED) null else ({ onOpenMatch(match.id) }),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            showDate = true,
        )
    }
}
