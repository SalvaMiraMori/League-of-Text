package com.leagueoftext.app.ui.competitions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.leagueoftext.app.data.FirstRate
import com.leagueoftext.app.data.Match
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.PlayerCompetitionStats
import com.leagueoftext.app.data.Team
import com.leagueoftext.app.data.TeamCompetitionStats
import com.leagueoftext.app.ui.Formatters
import com.leagueoftext.app.ui.LocalRequestNotificationPermission
import com.leagueoftext.app.ui.components.EmptyState
import com.leagueoftext.app.ui.components.LoadingState
import com.leagueoftext.app.ui.components.ManualRefresh
import com.leagueoftext.app.ui.components.MatchCard
import com.leagueoftext.app.ui.components.RefreshableContent
import com.leagueoftext.app.ui.components.RemoteLogo
import com.leagueoftext.app.ui.components.SectionHeader
import com.leagueoftext.app.ui.match.ChampionIcon
import com.leagueoftext.app.ui.match.tabular
import com.leagueoftext.app.ui.theme.RiotColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class TeamUiState(
    val loading: Boolean = true,
    val competition: Competition? = null,
    val stats: TeamCompetitionStats? = null,
    /** Partits de l'equip en aquesta competició. */
    val matches: List<Match> = emptyList(),
    val followed: Boolean = false,
    val subscriptions: Set<String> = emptySet(),
    val hideScores: Boolean = true,
    val spoilersRevealed: Boolean = false,
    val refreshing: Boolean = false,
) {
    /** L'equip: el de les estadístiques o, si encara no n'hi ha, el de la llista d'equips o d'un partit. */
    fun team(teamId: String): Team? = stats?.team
        ?: competition?.teams?.firstOrNull { it.id == teamId }
        ?: matches.flatMap { it.teams }.firstOrNull { it.id == teamId }

    val spoilersHidden: Boolean get() = hideScores && !spoilersRevealed
}

class TeamViewModel(
    private val competitionId: String,
    val teamId: String,
    private val container: AppContainer,
) : ViewModel() {

    private val repository = container.competitions
    private val manualRefresh = ManualRefresh(this)
    private val revealed = MutableStateFlow(false)

    private data class Data(val loading: Boolean, val competition: Competition?, val stats: TeamCompetitionStats?, val matches: List<Match>)

    private data class Prefs(val followed: Set<String>, val subscriptions: Set<String>, val hideScores: Boolean, val refreshing: Boolean)

    private val data = combine(
        repository.competition(competitionId).map { it to false }.onStart { emit(null to true) },
        repository.team(competitionId, teamId).onStart { emit(null) },
        repository.matches(competitionId).map { list -> list.filter { match -> match.teams.any { it.id == teamId } } }.onStart { emit(emptyList()) },
    ) { (competition, loading), stats, matches -> Data(loading, competition, stats, matches) }

    private val prefs = combine(
        container.subscriptions.teams,
        container.subscriptions.subscriptions,
        container.settings.hideScores,
        manualRefresh.refreshing,
    ) { followed, subs, hide, refreshing -> Prefs(followed, subs, hide, refreshing) }

    val uiState: StateFlow<TeamUiState> = combine(data, prefs, revealed) { d, p, shown ->
        TeamUiState(
            loading = d.loading,
            competition = d.competition,
            stats = d.stats,
            matches = d.matches,
            followed = teamId in p.followed,
            subscriptions = p.subscriptions,
            hideScores = p.hideScores,
            spoilersRevealed = shown,
            refreshing = p.refreshing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TeamUiState())

    fun refresh() = manualRefresh.launch { repository.refresh(competitionId) }

    fun revealSpoilers() = revealed.update { true }

    fun toggleFollow() = container.subscriptions.toggleTeam(teamId)

    fun toggleMatch(matchId: String) = container.subscriptions.toggle(matchId)
}

@Composable
fun TeamRoute(
    competitionId: String,
    teamId: String,
    onBack: () -> Unit,
    onOpenMatch: (String) -> Unit,
    onOpenTeamPage: (String) -> Unit,
) {
    val container = LocalContext.current.appContainer
    val viewModel: TeamViewModel = viewModel(
        key = "team-$competitionId-$teamId",
        factory = viewModelFactory { initializer { TeamViewModel(competitionId, teamId, container) } },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val requestPermission = LocalRequestNotificationPermission.current
    val team = state.team(teamId)

    Column(Modifier.fillMaxSize()) {
        FollowTopBar(
            title = team?.name.orEmpty(),
            followed = state.followed,
            followLabel = stringResource(R.string.action_follow_team),
            unfollowLabel = stringResource(R.string.action_unfollow_team),
            onBack = onBack,
            onToggleFollow = if (team == null) null else ({
                if (!state.followed) requestPermission()
                viewModel.toggleFollow()
            }),
        )
        RefreshableContent(refreshing = state.refreshing, onRefresh = viewModel::refresh) {
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp), modifier = Modifier.fillMaxSize()) {
                when {
                    team == null && state.loading -> item(key = "loading") { LoadingState() }
                    team == null -> item(key = "not-found") {
                        EmptyState(Icons.Filled.Info, stringResource(R.string.team_not_found_title), stringResource(R.string.team_not_found_message))
                    }
                    else -> {
                        item(key = "header") { TeamHeader(team, state) }
                        // Pàgina general de l'equip (pestanya Equips): plantilla i partits de totes les competicions.
                        item(key = "team-page") { TeamPageLink { onOpenTeamPage(teamId) } }
                        val stats = state.stats
                        when {
                            stats == null || stats.games == 0 -> item(key = "no-stats") {
                                Hint(stringResource(R.string.team_no_stats), Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
                            }
                            state.spoilersHidden -> item(key = "hidden") { SpoilerGate(viewModel::revealSpoilers) }
                            else -> {
                                item(key = "stats-title") { SectionHeader(stringResource(R.string.team_section_stats)) }
                                item(key = "stats") { TeamStatsCard(stats) }
                                if (stats.players.isNotEmpty()) {
                                    item(key = "players-title") { SectionHeader(stringResource(R.string.team_section_players)) }
                                    items(stats.players, key = { "player-${it.playerId.ifBlank { it.name }}" }) { player ->
                                        PlayerCard(player, Modifier.padding(horizontal = 16.dp, vertical = 5.dp))
                                    }
                                }
                            }
                        }
                        teamMatches(state, viewModel, onOpenMatch) { matchId ->
                            if (matchId !in state.subscriptions) requestPermission()
                            viewModel.toggleMatch(matchId)
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.teamMatches(
    state: TeamUiState,
    viewModel: TeamViewModel,
    onOpenMatch: (String) -> Unit,
    onToggleMatch: (String) -> Unit,
) {
    val groups = MatchGroups.of(state.matches)
    if (groups.isEmpty) return
    item(key = "matches-title") { SectionHeader(stringResource(R.string.team_section_matches)) }
    val ordered = groups.live + groups.upcoming + groups.played
    items(ordered, key = { "team-match-${it.id}" }) { match ->
        MatchCard(
            match = match,
            subscribed = match.id in state.subscriptions,
            scoreHidden = state.spoilersHidden,
            onRevealScore = viewModel::revealSpoilers,
            onToggleSubscription = { onToggleMatch(match.id) },
            onClick = if (match.state == MatchState.SCHEDULED) null else ({ onOpenMatch(match.id) }),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            showDate = true,
        )
    }
}

@Composable
private fun TeamPageLink(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Groups, contentDescription = null, tint = RiotColors.IconGold, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.team_open_page),
            style = MaterialTheme.typography.labelLarge,
            color = RiotColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = RiotColors.TextTertiary)
    }
}

@Composable
private fun TeamHeader(team: Team, state: TeamUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(RiotColors.SurfaceHigh)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RemoteLogo(url = team.image, fallbackText = team.code, size = 64.dp, contentDescription = team.name)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(team.code, style = MaterialTheme.typography.headlineSmall, color = RiotColors.TextPrimary, fontWeight = FontWeight.ExtraBold)
            Text(team.name, style = MaterialTheme.typography.bodyMedium, color = RiotColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            state.competition?.let { competition ->
                Spacer(Modifier.height(4.dp))
                Hint(competition.name)
            }
            val stats = state.stats
            if (stats != null && stats.matches > 0 && !state.spoilersHidden) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.team_record, stats.matchWins, stats.matchLosses, stats.wins, stats.losses),
                    style = MaterialTheme.typography.labelLarge,
                    color = RiotColors.GoldLight,
                )
            }
        }
    }
}

/** Una casella de la graella d'estadístiques de l'equip. */
private data class Tile(val label: String, val value: String, val detail: String? = null)

/** Graella d'estadístiques de l'equip a la competició. També a la pàgina de l'equip (pestanya Equips). */
@Composable
internal fun TeamStatsCard(stats: TeamCompetitionStats) {
    val tiles = buildList {
        add(Tile(stringResource(R.string.metric_win_rate), percentLabel(stats.winRate), stringResource(R.string.stats_games_record, stats.wins, stats.losses)))
        add(Tile(stringResource(R.string.metric_duration), Formatters.clock(stats.avgDuration)))
        add(Tile(stringResource(R.string.team_blue_side), sideRate(stats.blueWins, stats.blueGames), stringResource(R.string.stats_games_record, stats.blueWins, stats.blueGames - stats.blueWins)))
        add(Tile(stringResource(R.string.team_red_side), sideRate(stats.redWins, stats.redGames), stringResource(R.string.stats_games_record, stats.redWins, stats.redGames - stats.redWins)))
        add(Tile(stringResource(R.string.metric_gold_per_min), stats.goldPerMin.toString()))
        add(Tile(stringResource(R.string.team_kills_deaths), "${decimal(stats.killsPerGame)} / ${decimal(stats.deathsPerGame)}"))
        add(Tile(stringResource(R.string.metric_towers), decimal(stats.towersPerGame)))
        add(Tile(stringResource(R.string.metric_dragons), decimal(stats.dragonsPerGame)))
        add(Tile(stringResource(R.string.metric_barons), decimal(stats.baronsPerGame)))
        firstTile(stringResource(R.string.metric_first_blood), stats.firstBlood)?.let { add(it) }
        firstTile(stringResource(R.string.metric_first_tower), stats.firstTower)?.let { add(it) }
        firstTile(stringResource(R.string.metric_first_dragon), stats.firstDragon)?.let { add(it) }
        firstTile(stringResource(R.string.metric_first_baron), stats.firstBaron)?.let { add(it) }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .padding(8.dp),
    ) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { tile -> StatTile(tile, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Hint(stringResource(R.string.team_stats_per_game), Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
    }
}

private fun sideRate(wins: Int, games: Int): String = if (games > 0) percentLabel(wins.toDouble() / games) else "–"

@Composable
private fun firstTile(label: String, rate: FirstRate): Tile? =
    if (!rate.known) null else Tile(label, percentLabel(rate.rate), stringResource(R.string.stats_first_detail, rate.count, rate.games))

@Composable
private fun StatTile(tile: Tile, modifier: Modifier) {
    Column(modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
        Text(tile.label, style = MaterialTheme.typography.bodySmall, color = RiotColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(tile.value, style = MaterialTheme.typography.titleMedium.tabular(), color = RiotColors.TextPrimary, fontWeight = FontWeight.Bold)
            tile.detail?.let {
                Spacer(Modifier.width(6.dp))
                Text(it, style = MaterialTheme.typography.bodySmall.tabular(), color = RiotColors.TextSecondary, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

/**
 * Targeta d'un jugador: posició, nom, partides, KDA i mitjanes, i els campions que ha jugat. També a
 * la pàgina de l'equip (pestanya Equips). [starter]: «Titular» (`true`) o «Suplent» (`false`) al
 * costat del nom; `null`, res.
 */
@Composable
internal fun PlayerCard(player: PlayerCompetitionStats, modifier: Modifier = Modifier, starter: Boolean? = null) {
    val (kills, deaths, assists) = player.averageKda()
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (player.roleLabel.isNotBlank()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(RiotColors.Chip)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(player.roleLabel, style = MaterialTheme.typography.labelSmall, color = RiotColors.IconGold)
                }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                player.name,
                style = MaterialTheme.typography.titleMedium,
                color = RiotColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = starter == null),
            )
            if (starter != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(if (starter) R.string.team_roster_starter else R.string.team_roster_sub),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (starter) RiotColors.Win else RiotColors.TextTertiary,
                    modifier = Modifier.weight(1f),
                )
            }
            Hint(pluralStringResource(R.plurals.player_games, player.games, player.games, player.wins))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            PlayerValue(stringResource(R.string.player_kda), decimal(player.kda), Modifier.weight(1f), highlight = true)
            PlayerValue(stringResource(R.string.player_kda_average), "${decimal(kills)}/${decimal(deaths)}/${decimal(assists)}", Modifier.weight(1.6f))
            PlayerValue(stringResource(R.string.player_kp), "${Math.round(player.killParticipation)}%", Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            PlayerValue(stringResource(R.string.player_cs_min), decimal(player.csPerMin), Modifier.weight(1f))
            PlayerValue(stringResource(R.string.metric_gold_per_min), player.goldPerMin.toString(), Modifier.weight(1.6f))
            PlayerValue(stringResource(R.string.player_vision), decimal(player.visionScore), Modifier.weight(1f))
        }
        if (player.champions.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                player.champions.forEach { champion ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ChampionIcon(champion.champion, champion.image, size = 34.dp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            stringResource(R.string.player_champion_record, champion.wins, champion.games - champion.wins),
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = RiotColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerValue(label: String, value: String, modifier: Modifier, highlight: Boolean = false) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = RiotColors.TextTertiary, maxLines = 1)
        Text(
            value,
            style = MaterialTheme.typography.titleSmall.tabular(),
            color = if (highlight) RiotColors.GoldLight else RiotColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
