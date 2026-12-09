package com.leagueoftext.app.ui.competitions

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
import com.leagueoftext.app.data.Match
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.Phase
import com.leagueoftext.app.data.PhaseState
import com.leagueoftext.app.data.TeamCompetitionStats
import com.leagueoftext.app.data.PhaseFormat
import com.leagueoftext.app.data.TeamMetric
import com.leagueoftext.app.data.TeamSort
import com.leagueoftext.app.data.teamRows
import com.leagueoftext.app.ui.LocalRequestNotificationPermission
import com.leagueoftext.app.ui.components.EmptyState
import com.leagueoftext.app.ui.components.LiveBadge
import com.leagueoftext.app.ui.components.LoadingState
import com.leagueoftext.app.ui.components.ManualRefresh
import com.leagueoftext.app.ui.components.MatchCard
import com.leagueoftext.app.ui.components.RefreshableContent
import com.leagueoftext.app.ui.components.RiotTabs
import com.leagueoftext.app.ui.components.SectionHeader
import com.leagueoftext.app.ui.components.rememberTabSwipe
import com.leagueoftext.app.ui.theme.RiotColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class CompetitionUiState(
    val loading: Boolean = true,
    val competition: Competition? = null,
    val matches: List<Match> = emptyList(),
    val teams: List<TeamCompetitionStats> = emptyList(),
    /** Fase triada per l'usuari; `null` = la fase actual de la competició. */
    val selectedPhaseId: String? = null,
    /** Ordre de la taula d'equips (per defecte, alfabètic). */
    val sort: TeamSort = TeamSort(),
    val followed: Boolean = false,
    val subscriptions: Set<String> = emptySet(),
    val hideScores: Boolean = true,
    /** L'usuari ha tocat «Mostra els resultats» en aquesta pantalla (classificació i estadístiques). */
    val spoilersRevealed: Boolean = false,
    /** Partits dels quals s'ha revelat el resultat a la llista de partits. */
    val revealedMatches: Set<String> = emptySet(),
    val refreshing: Boolean = false,
) {
    val phase: Phase? get() = competition?.phase(selectedPhaseId) ?: competition?.currentPhase
    val spoilersHidden: Boolean get() = hideScores && !spoilersRevealed

    /** Partits de la fase seleccionada (tots si els partits no porten la fase: documents antics). */
    val phaseMatches: List<Match>
        get() {
            val phase = phase ?: return matches
            val withPhase = matches.filter { it.phaseId.isNotBlank() }
            if (withPhase.isEmpty()) return matches.filter { it.blockName == phase.name }
            return matches.filter { it.phaseId == phase.id }
        }
}

class CompetitionViewModel(private val competitionId: String, private val container: AppContainer) : ViewModel() {

    private val repository = container.competitions
    private val manualRefresh = ManualRefresh(this)
    private val selection = MutableStateFlow(Selection())

    private data class Selection(
        val phaseId: String? = null,
        val sort: TeamSort = TeamSort(),
        val spoilersRevealed: Boolean = false,
        val revealedMatches: Set<String> = emptySet(),
    )

    private data class Data(val loading: Boolean, val competition: Competition?, val matches: List<Match>, val teams: List<TeamCompetitionStats>)

    private data class Prefs(val followed: Set<String>, val subscriptions: Set<String>, val hideScores: Boolean, val refreshing: Boolean)

    private val data = combine(
        repository.competition(competitionId).map { it to false }.onStart { emit(null to true) },
        repository.matches(competitionId).onStart { emit(emptyList()) },
        repository.teams(competitionId).onStart { emit(emptyList()) },
    ) { (competition, loading), matches, teams -> Data(loading, competition, matches, teams) }

    private val prefs = combine(
        container.subscriptions.competitions,
        container.subscriptions.subscriptions,
        container.settings.hideScores,
        manualRefresh.refreshing,
    ) { followed, subs, hide, refreshing -> Prefs(followed, subs, hide, refreshing) }

    val uiState: StateFlow<CompetitionUiState> = combine(data, prefs, selection) { d, p, s ->
        CompetitionUiState(
            loading = d.loading,
            competition = d.competition,
            matches = d.matches,
            teams = d.teams,
            selectedPhaseId = s.phaseId,
            sort = s.sort,
            followed = competitionId in p.followed,
            subscriptions = p.subscriptions,
            hideScores = p.hideScores,
            spoilersRevealed = s.spoilersRevealed,
            revealedMatches = s.revealedMatches,
            refreshing = p.refreshing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CompetitionUiState())

    fun refresh() = manualRefresh.launch { repository.refresh(competitionId) }

    fun selectPhase(id: String) = selection.update { it.copy(phaseId = id) }

    /** Capçalera tocada a la taula d'equips (`null` = «Equip», ordre alfabètic). */
    fun sortTeams(column: TeamMetric?) = selection.update { it.copy(sort = it.sort.toggle(column)) }

    fun revealSpoilers() = selection.update { it.copy(spoilersRevealed = true) }

    fun revealMatch(matchId: String) = selection.update { it.copy(revealedMatches = it.revealedMatches + matchId) }

    fun toggleFollow() = container.subscriptions.toggleCompetition(competitionId)

    fun toggleMatch(matchId: String) = container.subscriptions.toggle(matchId)
}

@Composable
fun CompetitionRoute(
    competitionId: String,
    onBack: () -> Unit,
    onOpenMatch: (String) -> Unit,
    onOpenTeam: (String) -> Unit,
) {
    val container = LocalContext.current.appContainer
    val viewModel: CompetitionViewModel = viewModel(
        key = "competition-$competitionId",
        factory = viewModelFactory { initializer { CompetitionViewModel(competitionId, container) } },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val requestPermission = LocalRequestNotificationPermission.current
    val competition = state.competition

    Column(Modifier.fillMaxSize()) {
        FollowTopBar(
            title = competition?.name.orEmpty(),
            followed = state.followed,
            followLabel = stringResource(R.string.action_follow_competition),
            unfollowLabel = stringResource(R.string.action_unfollow_competition),
            onBack = onBack,
            onToggleFollow = if (competition == null) null else ({
                if (!state.followed) requestPermission()
                viewModel.toggleFollow()
            }),
        )
        RefreshableContent(refreshing = state.refreshing, onRefresh = viewModel::refresh) {
            when {
                competition == null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    if (state.loading) LoadingState()
                    else EmptyState(Icons.Filled.Info, stringResource(R.string.competition_not_found_title), stringResource(R.string.competition_not_found_message))
                }
                else -> CompetitionContent(
                    competition = competition,
                    state = state,
                    viewModel = viewModel,
                    onOpenMatch = onOpenMatch,
                    onOpenTeam = onOpenTeam,
                    onToggleMatch = { matchId ->
                        if (matchId !in state.subscriptions) requestPermission()
                        viewModel.toggleMatch(matchId)
                    },
                )
            }
        }
    }
}

/**
 * Pestanyes de la competició. Els partits no tenen pestanya pròpia: surten al quadre de la
 * classificació (fase suïssa i eliminatòries) o sota la taula (lligues i grups).
 */
private enum class CompetitionTab { STANDINGS, TEAMS }

@Composable
private fun CompetitionContent(
    competition: Competition,
    state: CompetitionUiState,
    viewModel: CompetitionViewModel,
    onOpenMatch: (String) -> Unit,
    onOpenTeam: (String) -> Unit,
    onToggleMatch: (String) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(CompetitionTab.STANDINGS.ordinal) }
    val swipe = rememberTabSwipe(selected = tab, count = CompetitionTab.entries.size, onSelect = { tab = it })
    val phase = state.phase

    LazyColumn(
        contentPadding = PaddingValues(bottom = 32.dp),
        modifier = Modifier.fillMaxSize().then(swipe.gestures),
    ) {
        item(key = "header") { CompetitionHeader(competition) }
        item(key = "tabs") {
            RiotTabs(
                tabs = listOf(
                    stringResource(R.string.competition_tab_standings),
                    stringResource(R.string.competition_tab_teams),
                ),
                selected = tab,
                onSelect = swipe::select,
                dotTabs = if (competition.live) setOf(CompetitionTab.STANDINGS.ordinal) else emptySet(),
            )
        }
        when (CompetitionTab.entries[tab]) {
            CompetitionTab.STANDINGS -> {
                item(key = "phases-standings") {
                    Column(swipe.content) {
                        PhaseChips(competition.phases, phase?.id, competition.currentPhaseId, viewModel::selectPhase)
                    }
                }
                item(key = "standings-${phase?.id}") {
                    Column(swipe.content) {
                        when {
                            phase == null -> EmptyState(Icons.Outlined.HourglassEmpty, stringResource(R.string.phase_not_started_title), stringResource(R.string.phase_not_started_message))
                            // Amb resultats a la vista, s'amaga com el marcador dels partits.
                            state.spoilersHidden && (phase.completedMatches > 0 || phase.state == PhaseState.LIVE) ->
                                SpoilerGate(viewModel::revealSpoilers)
                            else -> {
                                PhaseInfo(phase)
                                PhaseStandings(phase, onOpenTeam, onOpenMatch)
                            }
                        }
                    }
                }
                // Lligues i grups: la taula no mostra els partits, que van a sota.
                if (phase != null && !phase.format.isBracket && phase.format != PhaseFormat.SWISS) {
                    val groups = MatchGroups.of(state.phaseMatches)
                    matchSection(R.string.tab_live, groups.live, state, viewModel, onOpenMatch, onToggleMatch, swipe.content)
                    matchSection(R.string.competition_next_matches, groups.upcoming, state, viewModel, onOpenMatch, onToggleMatch, swipe.content)
                    matchSection(R.string.competition_played_matches, groups.played, state, viewModel, onOpenMatch, onToggleMatch, swipe.content)
                }
            }
            CompetitionTab.TEAMS -> {
                val rows = teamRows(competition.teams, state.teams)
                val withStats = state.teams.filter { it.games > 0 }
                val showStats = withStats.isNotEmpty() && !state.spoilersHidden
                if (rows.isEmpty()) {
                    item(key = "no-teams") {
                        Column(swipe.content) {
                            EmptyState(Icons.Outlined.Groups, stringResource(R.string.teams_empty_title), stringResource(R.string.teams_empty_message))
                        }
                    }
                } else {
                    if (withStats.isNotEmpty() && state.spoilersHidden) {
                        item(key = "teams-hidden") { Column(swipe.content) { SpoilerGate(viewModel::revealSpoilers) } }
                    }
                    item(key = "teams-table") {
                        Column(swipe.content) {
                            val hasFirsts = withStats.any { it.firstBlood.known }
                            TeamsTable(
                                rows = rows,
                                sort = if (showStats) state.sort else TeamSort(),
                                columns = TeamMetric.entries.filter { hasFirsts || !it.firsts },
                                showStats = showStats,
                                onSort = viewModel::sortTeams,
                                onOpenTeam = onOpenTeam,
                            )
                            Hint(
                                stringResource(if (showStats) R.string.teams_table_hint else R.string.teams_table_hint_no_stats),
                                Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.matchSection(
    titleRes: Int,
    matches: List<Match>,
    state: CompetitionUiState,
    viewModel: CompetitionViewModel,
    onOpenMatch: (String) -> Unit,
    onToggleMatch: (String) -> Unit,
    content: Modifier,
) {
    if (matches.isEmpty()) return
    item(key = "section-$titleRes") { SectionHeader(stringResource(titleRes), content) }
    items(matches, key = { "competition-match-${it.id}" }) { match ->
        MatchCard(
            match = match,
            subscribed = match.id in state.subscriptions,
            scoreHidden = state.hideScores && match.id !in state.revealedMatches && !state.spoilersRevealed,
            onRevealScore = { viewModel.revealMatch(match.id) },
            onToggleSubscription = { onToggleMatch(match.id) },
            onClick = if (match.state == MatchState.SCHEDULED) null else ({ onOpenMatch(match.id) }),
            modifier = content.padding(horizontal = 16.dp, vertical = 6.dp),
            showDate = true,
        )
    }
}

@Composable
private fun CompetitionHeader(competition: Competition) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(RiotColors.SurfaceHigh)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompetitionLogo(competition, size = 56.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(competition.name, style = MaterialTheme.typography.titleLarge, color = RiotColors.TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(
                dateRange(competition.startTime, competition.endTime),
                style = MaterialTheme.typography.bodyMedium,
                color = RiotColors.TextSecondary,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    competition.live -> LiveBadge()
                    competition.isActive -> StateChip(stringResource(R.string.competition_active_badge), RiotColors.Win)
                    competition.state == CompetitionState.UPCOMING -> StateChip(stringResource(R.string.competition_upcoming_badge), RiotColors.GoldLight)
                    else -> StateChip(stringResource(R.string.competition_completed_badge), RiotColors.TextSecondary)
                }
                Spacer(Modifier.width(8.dp))
                Hint(pluralStringResource(R.plurals.competition_matches_progress, competition.matches, competition.completedMatches, competition.matches))
            }
        }
    }
}

/** «Swiss · 21 de 33 partits jugats». */
@Composable
private fun PhaseInfo(phase: Phase) {
    val name = phase.name.ifBlank { stringResource(R.string.phase_main) }
    Hint(
        "$name · " + pluralStringResource(R.plurals.competition_matches_progress, phase.matches, phase.completedMatches, phase.matches),
        Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
    )
}
