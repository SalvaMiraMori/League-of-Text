package com.leagueoftext.app.ui.teams

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.leagueoftext.app.data.CompetitionRef
import com.leagueoftext.app.data.Match
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.PlayerCompetitionStats
import com.leagueoftext.app.data.RosterPlayer
import com.leagueoftext.app.data.TeamCompetitionStats
import com.leagueoftext.app.data.TeamProfile
import com.leagueoftext.app.data.fallbackProfile
import com.leagueoftext.app.ui.Formatters
import com.leagueoftext.app.ui.LocalRequestNotificationPermission
import com.leagueoftext.app.ui.competitions.FollowTopBar
import com.leagueoftext.app.ui.competitions.Hint
import com.leagueoftext.app.ui.competitions.MatchGroups
import com.leagueoftext.app.ui.competitions.PlayerCard
import com.leagueoftext.app.ui.competitions.SpoilerGate
import com.leagueoftext.app.ui.competitions.TeamStatsCard
import com.leagueoftext.app.ui.components.EmptyState
import com.leagueoftext.app.ui.components.LiveBadge
import com.leagueoftext.app.ui.components.LoadingState
import com.leagueoftext.app.ui.components.ManualRefresh
import com.leagueoftext.app.ui.components.MatchCard
import com.leagueoftext.app.ui.components.RefreshableContent
import com.leagueoftext.app.ui.components.RemoteLogo
import com.leagueoftext.app.ui.components.RiotTabs
import com.leagueoftext.app.ui.components.SectionHeader
import com.leagueoftext.app.ui.components.rememberTabSwipe
import com.leagueoftext.app.ui.match.ChampionIcon
import com.leagueoftext.app.ui.theme.RiotColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class TeamProfileUiState(
    val loading: Boolean = true,
    /** El document `Teams/{id}` o, si encara no s'ha calculat, les dades bàsiques d'un partit. */
    val profile: TeamProfile? = null,
    /** Tots els partits de l'equip (jugats, en directe i pendents). */
    val matches: List<Match> = emptyList(),
    val followed: Boolean = false,
    val subscriptions: Set<String> = emptySet(),
    val hideScores: Boolean = true,
    val spoilersRevealed: Boolean = false,
    val refreshing: Boolean = false,
    /** Competició de les estadístiques dels jugadors (la de la plantilla, si no se n'ha triat cap). */
    val statsCompetitionId: String? = null,
    /** Estadístiques de l'equip i dels seus jugadors en aquesta competició (`Competitions/{id}/Teams`). */
    val competitionStats: TeamCompetitionStats? = null,
) {
    val spoilersHidden: Boolean get() = hideScores && !spoilersRevealed
    val live: Boolean get() = matches.any { it.state == MatchState.LIVE } || profile?.live == true
}

class TeamProfileViewModel(val teamId: String, private val container: AppContainer) : ViewModel() {

    private val repository = container.teams
    private val manualRefresh = ManualRefresh(this)
    private val revealed = MutableStateFlow(false)

    private data class Data(val loading: Boolean, val profile: TeamProfile?, val matches: List<Match>)

    private data class Prefs(val followed: Set<String>, val subscriptions: Set<String>, val hideScores: Boolean, val refreshing: Boolean)

    /**
     * El document de l'equip. Si l'id és un àlies (un id antic d'un equip que ara té un altre
     * document, p. ex. des d'una competició antiga), el document que el té com a àlies.
     */
    private val resolved = combine(
        repository.team(teamId).map { it to false }.onStart { emit(null to true) },
        repository.all,
    ) { (doc, loading), all ->
        val profile = doc ?: all.data.firstOrNull { it.hasId(teamId) }
        profile to (loading || (profile == null && all.loading))
    }

    /** Partits de tots els ids de l'equip; només es torna a escoltar si canvien els ids. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val matches = resolved
        .map { (profile, _) -> profile?.ids ?: listOf(teamId) }
        .distinctUntilChanged()
        .flatMapLatest { ids -> repository.matches(ids).map<List<Match>, List<Match>?> { it }.onStart { emit(null) } }

    private val data = combine(resolved, matches) { (profile, loading), matches ->
        Data(loading || matches == null, profile ?: fallbackProfile(teamId, matches.orEmpty()), matches.orEmpty())
    }

    /** Competició triada als xips de la Plantilla (`null`: la de la plantilla). */
    private val selectedCompetition = MutableStateFlow<String?>(null)

    /**
     * Estadístiques dels jugadors (les que hi havia a la pàgina de l'equip de cada competició): les
     * de l'equip a la competició triada. Es busca a tots els equips de la competició el que té algun
     * dels ids de l'equip (a les competicions antigues, l'equip hi surt amb un àlies).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val competitionStats = combine(resolved.map { it.first }, selectedCompetition) { profile, selected ->
        val competitions = profile?.competitions.orEmpty()
        val id = selected?.takeIf { s -> competitions.any { it.id == s } }
            ?: profile?.rosterCompetition?.id
            ?: competitions.firstOrNull()?.id
        id to profile?.ids.orEmpty()
    }
        .distinctUntilChanged()
        .flatMapLatest { (id, ids) ->
            if (id == null || ids.isEmpty()) flowOf<Pair<String?, TeamCompetitionStats?>>(null to null)
            else container.competitions.teams(id)
                .map<List<TeamCompetitionStats>, Pair<String?, TeamCompetitionStats?>> { list -> id to list.firstOrNull { it.team.id in ids } }
                .onStart { emit(id to null) }
        }

    private val prefs = combine(
        container.subscriptions.teams,
        container.subscriptions.subscriptions,
        container.settings.hideScores,
        manualRefresh.refreshing,
    ) { followed, subs, hide, refreshing -> Prefs(followed, subs, hide, refreshing) }

    val uiState: StateFlow<TeamProfileUiState> = combine(data, prefs, revealed, competitionStats) { d, p, shown, (statsId, stats) ->
        TeamProfileUiState(
            statsCompetitionId = statsId,
            competitionStats = stats,
            loading = d.loading,
            profile = d.profile,
            matches = d.matches,
            followed = teamId in p.followed,
            subscriptions = p.subscriptions,
            hideScores = p.hideScores,
            spoilersRevealed = shown,
            refreshing = p.refreshing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TeamProfileUiState())

    fun refresh() = manualRefresh.launch { repository.refresh(uiState.value.profile?.ids ?: listOf(teamId)) }

    fun revealSpoilers() = revealed.update { true }

    fun selectCompetition(id: String) {
        selectedCompetition.value = id
    }

    fun toggleFollow() = container.subscriptions.toggleTeam(teamId)

    fun toggleMatch(matchId: String) = container.subscriptions.toggle(matchId)
}

/** Pestanyes de la pàgina de l'equip: primer la informació de l'equip i, al final, els partits. */
private enum class ProfileTab(val labelRes: Int) {
    ROSTER(R.string.team_tab_roster),
    STATS(R.string.team_section_stats),
    MATCHES(R.string.team_tab_matches),
    DETAILS(R.string.team_section_details),
    COMPETITIONS(R.string.team_section_competitions),
}

/**
 * Pàgina d'un equip (pestanya Equips i Seguint): capçalera amb el logotip i el color de l'equip, i
 * cinc pestanyes: **Plantilla** (estadístiques de cada jugador), **Estadístiques** (de l'equip),
 * **Detalls**, **Competicions** (on ha jugat) i **Partits** (en directe, pròxims i jugats).
 * La plantilla i les estadístiques són de la competició triada als xips.
 */
@Composable
fun TeamProfileRoute(
    teamId: String,
    onBack: () -> Unit,
    onOpenMatch: (String) -> Unit,
    onOpenCompetitionTeam: (competitionId: String, teamId: String) -> Unit,
) {
    val container = LocalContext.current.appContainer
    val viewModel: TeamProfileViewModel = viewModel(
        key = "team-profile-$teamId",
        factory = viewModelFactory { initializer { TeamProfileViewModel(teamId, container) } },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val requestPermission = LocalRequestNotificationPermission.current
    val profile = state.profile

    Column(Modifier.fillMaxSize()) {
        FollowTopBar(
            title = profile?.team?.name.orEmpty(),
            followed = state.followed,
            followLabel = stringResource(R.string.action_follow_team),
            unfollowLabel = stringResource(R.string.action_unfollow_team),
            onBack = onBack,
            onToggleFollow = if (profile == null) null else ({
                if (!state.followed) requestPermission()
                viewModel.toggleFollow()
            }),
        )
        RefreshableContent(refreshing = state.refreshing, onRefresh = viewModel::refresh) {
            when {
                profile == null && state.loading -> LoadingState()
                profile == null -> EmptyState(
                    Icons.Filled.Info,
                    stringResource(R.string.team_not_found_title),
                    stringResource(R.string.team_profile_not_found_message),
                )
                else -> ProfileContent(profile, state, viewModel, onOpenMatch, { onOpenCompetitionTeam(it, teamId) }) { matchId ->
                    if (matchId !in state.subscriptions) requestPermission()
                    viewModel.toggleMatch(matchId)
                }
            }
        }
    }
}

@Composable
private fun ProfileContent(
    profile: TeamProfile,
    state: TeamProfileUiState,
    viewModel: TeamProfileViewModel,
    onOpenMatch: (String) -> Unit,
    onOpenCompetition: (String) -> Unit,
    onToggleMatch: (String) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(ProfileTab.ROSTER.ordinal) }
    val swipe = rememberTabSwipe(selected = tab, count = ProfileTab.entries.size, onSelect = { tab = it })

    LazyColumn(
        contentPadding = PaddingValues(bottom = 32.dp),
        modifier = Modifier.fillMaxSize().then(swipe.gestures),
    ) {
        item(key = "header") { ProfileHeader(profile, state) }
        item(key = "tabs") {
            RiotTabs(
                tabs = ProfileTab.entries.map { stringResource(it.labelRes) },
                selected = tab,
                onSelect = swipe::select,
                dotTabs = if (state.live) setOf(ProfileTab.MATCHES.ordinal) else emptySet(),
            )
        }
        when (ProfileTab.entries[tab]) {
            ProfileTab.MATCHES -> matchesTab(profile, state, viewModel, onOpenMatch, onToggleMatch, swipe.content)
            ProfileTab.ROSTER -> rosterTab(profile, state, viewModel, swipe.content)
            ProfileTab.STATS -> statsTab(profile, state, viewModel, swipe.content)
            ProfileTab.DETAILS -> item(key = "details") {
                Column(swipe.content) {
                    Spacer(Modifier.height(16.dp))
                    DetailsCard(profile, state, viewModel::revealSpoilers)
                }
            }
            ProfileTab.COMPETITIONS -> competitionsTab(profile, onOpenCompetition, swipe.content)
        }
    }
}

/** Capçalera: degradat amb el color de l'equip, logotip, codi, nom, regió i balanç total. */
@Composable
private fun ProfileHeader(profile: TeamProfile, state: TeamProfileUiState) {
    val color = profile.uiColor(RiotColors.SurfaceHigh)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.45f), RiotColors.SurfaceHigh)))
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(76.dp).clip(CircleShape).background(RiotColors.Background.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center,
        ) {
            RemoteLogo(url = profile.team.image, fallbackText = profile.team.code, size = 54.dp, contentDescription = profile.team.name)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    profile.team.code,
                    style = MaterialTheme.typography.headlineSmall,
                    color = RiotColors.TextPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                RegionBadge(regionName(profile.region))
                if (state.live) {
                    Spacer(Modifier.width(8.dp))
                    LiveBadge()
                }
            }
            Text(profile.team.name, style = MaterialTheme.typography.bodyMedium, color = RiotColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val record = profile.record
            if (record.matches > 0 && !state.spoilersHidden) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.team_record, record.matchWins, record.matchLosses, record.wins, record.losses),
                    style = MaterialTheme.typography.labelLarge,
                    color = RiotColors.GoldLight,
                )
            }
        }
    }
}

@Composable
private fun RegionBadge(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(RiotColors.Background.copy(alpha = 0.5f))
            .border(1.dp, RiotColors.Gold.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = RiotColors.IconGold, maxLines = 1)
    }
}

// --------------------------------------------------------------------------- Partits

/** Partits de l'equip a la competició triada al desplegable (la mateixa que a la Plantilla i les Estadístiques). */
private fun LazyListScope.matchesTab(
    profile: TeamProfile,
    state: TeamProfileUiState,
    viewModel: TeamProfileViewModel,
    onOpenMatch: (String) -> Unit,
    onToggleMatch: (String) -> Unit,
    content: Modifier,
) {
    competitionSelector("matches", profile, state, viewModel, content)
    val competitionId = state.statsCompetitionId
    val matches = if (competitionId == null) state.matches else state.matches.filter { it.competitionId == competitionId }
    val groups = MatchGroups.of(matches)
    if (groups.isEmpty) {
        item(key = "no-matches") {
            Column(content) {
                when {
                    state.loading -> LoadingState()
                    state.matches.isNotEmpty() -> Hint(
                        stringResource(R.string.team_no_matches_in_competition),
                        Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                    else -> EmptyState(Icons.Outlined.CalendarMonth, stringResource(R.string.team_no_matches_title), stringResource(R.string.team_no_matches_message))
                }
            }
        }
        return
    }
    matchSection("live", R.string.tab_live, groups.live, state, viewModel, onOpenMatch, onToggleMatch, content)
    matchSection("upcoming", R.string.competition_next_matches, groups.upcoming, state, viewModel, onOpenMatch, onToggleMatch, content)
    matchSection("played", R.string.competition_played_matches, groups.played, state, viewModel, onOpenMatch, onToggleMatch, content)
}

private fun LazyListScope.matchSection(
    key: String,
    titleRes: Int,
    matches: List<Match>,
    state: TeamProfileUiState,
    viewModel: TeamProfileViewModel,
    onOpenMatch: (String) -> Unit,
    onToggleMatch: (String) -> Unit,
    content: Modifier,
) {
    if (matches.isEmpty()) return
    item(key = "section-$key") { Column(content) { SectionHeader(stringResource(titleRes)) } }
    items(matches, key = { "team-match-$key-${it.id}" }) { match ->
        Column(content) {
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
}

// --------------------------------------------------------------------------- Plantilla, estadístiques, detalls i competicions

/** Desplegable de competició de la Plantilla, les Estadístiques i els Partits (la triada és la mateixa a totes tres). */
private fun LazyListScope.competitionSelector(
    key: String,
    profile: TeamProfile,
    state: TeamProfileUiState,
    viewModel: TeamProfileViewModel,
    content: Modifier,
) {
    if (profile.competitions.isEmpty()) {
        item(key = "$key-top") { Spacer(Modifier.height(12.dp)) }
        return
    }
    item(key = "$key-competitions") {
        Column(content) { CompetitionDropdown(profile.competitions, state.statsCompetitionId, viewModel::selectCompetition) }
    }
}

/** Estadístiques de l'equip a la competició triada (les de la pàgina de l'equip a la competició). */
private fun LazyListScope.statsTab(
    profile: TeamProfile,
    state: TeamProfileUiState,
    viewModel: TeamProfileViewModel,
    content: Modifier,
) {
    competitionSelector("stats", profile, state, viewModel, content)
    val teamStats = state.competitionStats?.takeIf { it.games > 0 }
    val competition = profile.competitions.firstOrNull { it.id == state.statsCompetitionId }
    when {
        teamStats == null -> item(key = "team-stats-empty") {
            Column(content) { Hint(stringResource(R.string.team_no_stats), Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) }
        }
        state.spoilersHidden -> item(key = "team-stats-hidden") { Column(content) { SpoilerGate(viewModel::revealSpoilers) } }
        else -> {
            item(key = "team-stats-title") {
                Column(content) {
                    SectionHeader(competition?.name ?: stringResource(R.string.team_section_stats))
                }
            }
            item(key = "team-stats") { Column(content) { TeamStatsCard(teamStats) } }
        }
    }
}

/** Competicions on ha jugat l'equip: obren les seves estadístiques en aquella competició. */
private fun LazyListScope.competitionsTab(profile: TeamProfile, onOpenCompetition: (String) -> Unit, content: Modifier) {
    if (profile.competitions.isEmpty()) {
        item(key = "competitions-empty") {
            Column(content) { Hint(stringResource(R.string.team_no_matches_message), Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) }
        }
        return
    }
    item(key = "competitions-top") { Spacer(Modifier.height(12.dp)) }
    items(profile.competitions, key = { "team-competition-${it.id}" }) { competition ->
        Column(content) {
            CompetitionLink(competition, onClick = { onOpenCompetition(competition.id) }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
    item(key = "competitions-hint") {
        Column(content) { Hint(stringResource(R.string.team_competitions_hint), Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
    }
}

/** Plantilla: les estadístiques de cada jugador a la competició triada. */
private fun LazyListScope.rosterTab(
    profile: TeamProfile,
    state: TeamProfileUiState,
    viewModel: TeamProfileViewModel,
    content: Modifier,
) {
    competitionSelector("roster", profile, state, viewModel, content)
    val competition = profile.competitions.firstOrNull { it.id == state.statsCompetitionId } ?: profile.rosterCompetition
    val statsPlayers = state.competitionStats?.players.orEmpty()
    val isRosterCompetition = competition == null || competition.id == profile.rosterCompetition?.id
    val starters = profile.roster.associate { it.playerId to it.current }
    val hasSubs = isRosterCompetition && profile.roster.any { !it.current }
    when {
        // Estadístiques de cada jugador (les de la pàgina de l'equip a la competició).
        statsPlayers.isNotEmpty() && !state.spoilersHidden -> {
            items(statsPlayers, key = { "player-stats-${it.playerId.ifBlank { it.name }}" }) { player ->
                Column(content) {
                    PlayerCard(
                        player,
                        Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                        starter = if (hasSubs) starters[player.playerId] else null,
                    )
                }
            }
        }
        // Amb els resultats amagats: només els jugadors (sense victòries) i el botó per mostrar-les.
        statsPlayers.isNotEmpty() -> {
            items(statsPlayers, key = { "player-hidden-${it.playerId.ifBlank { it.name }}" }) { player ->
                Column(content) {
                    RosterRow(
                        player.toRosterPlayer(starters[player.playerId] ?: false),
                        showStarter = hasSubs,
                        showWins = false,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            item(key = "player-stats-hidden") { Column(content) { SpoilerGate(viewModel::revealSpoilers) } }
        }
        // Sense estadístiques (encara no s'han calculat): la plantilla de la competició més recent.
        isRosterCompetition && profile.roster.isNotEmpty() -> {
            items(profile.roster, key = { "roster-${it.playerId.ifBlank { it.name }}" }) { player ->
                Column(content) {
                    RosterRow(player, showStarter = hasSubs, showWins = !state.spoilersHidden, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
            }
        }
        else -> item(key = "roster-empty") {
            Column(content) {
                Hint(
                    stringResource(if (isRosterCompetition) R.string.team_roster_empty else R.string.team_player_stats_empty),
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** Un jugador de les estadístiques com a fila de la plantilla (amb els resultats amagats). */
private fun PlayerCompetitionStats.toRosterPlayer(current: Boolean) = RosterPlayer(
    playerId = playerId,
    name = name,
    role = role,
    games = games,
    wins = wins,
    current = current,
    champions = champions.take(3),
)

/**
 * Desplegable amb la competició de la qual es veuen les dades de l'equip (plantilla i estadístiques).
 * Amb una sola competició, només en mostra el nom.
 */
@Composable
private fun CompetitionDropdown(competitions: List<CompetitionRef>, selectedId: String?, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selected = competitions.firstOrNull { it.id == selectedId } ?: competitions.firstOrNull() ?: return
    val canChoose = competitions.size > 1
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(RiotColors.Surface)
                .border(1.dp, if (expanded) RiotColors.Gold else RiotColors.Divider, shape)
                .then(if (canChoose) Modifier.clickable(role = Role.DropdownList) { expanded = true } else Modifier)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.EmojiEvents, contentDescription = null, tint = RiotColors.IconGold, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.team_competition_label), style = MaterialTheme.typography.labelSmall, color = RiotColors.TextTertiary)
                Text(
                    selected.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = RiotColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (canChoose) {
                Icon(
                    if (expanded) Icons.Filled.ArrowDropUp else Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = RiotColors.TextSecondary,
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = RiotColors.SurfaceHigh,
        ) {
            competitions.forEach { competition ->
                val isSelected = competition.id == selected.id
                DropdownMenuItem(
                    text = {
                        Text(
                            competition.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isSelected) RiotColors.Gold else RiotColors.TextPrimary,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    trailingIcon = if (isSelected) ({ Icon(Icons.Filled.Check, contentDescription = null, tint = RiotColors.Gold) }) else null,
                    onClick = {
                        expanded = false
                        onSelect(competition.id)
                    },
                )
            }
        }
    }
}

/**
 * Un jugador de la plantilla: posició, nom, «Titular» / «Suplent» (si n'hi ha de suplents), les
 * partides (i victòries, si els resultats es mostren) i els campions que més ha jugat.
 */
@Composable
private fun RosterRow(player: RosterPlayer, showStarter: Boolean, showWins: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(40.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(RiotColors.Chip)
                .padding(vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(player.roleLabel.ifBlank { "–" }, style = MaterialTheme.typography.labelSmall, color = RiotColors.IconGold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    player.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = RiotColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (showStarter) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(if (player.current) R.string.team_roster_starter else R.string.team_roster_sub),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (player.current) RiotColors.Win else RiotColors.TextTertiary,
                    )
                }
            }
            Hint(
                if (showWins) pluralStringResource(R.plurals.player_games, player.games, player.games, player.wins)
                else pluralStringResource(R.plurals.team_roster_games, player.games, player.games),
            )
        }
        if (player.champions.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                player.champions.forEach { ChampionIcon(it.champion, it.image, size = 30.dp) }
            }
        }
    }
}

/** Detalls de l'equip: nom, codi, regió, colors, balanç total (amagat sense spoilers) i dates. */
@Composable
private fun DetailsCard(profile: TeamProfile, state: TeamProfileUiState, onReveal: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .padding(vertical = 4.dp),
    ) {
        DetailRow(stringResource(R.string.team_detail_name), profile.team.name)
        DetailDivider()
        DetailRow(stringResource(R.string.team_detail_code), profile.team.code)
        DetailDivider()
        DetailRow(stringResource(R.string.team_detail_region), regionName(profile.region))
        val colors = listOfNotNull(profile.colorArgb, profile.colorSecondaryArgb)
        if (colors.isNotEmpty()) {
            DetailDivider()
            DetailRow(stringResource(R.string.team_detail_colors)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    colors.forEach { argb ->
                        Box(Modifier.size(18.dp).clip(CircleShape).background(Color(argb)).border(1.dp, RiotColors.Divider, CircleShape))
                    }
                }
            }
        }
        val record = profile.record
        if (record.matches > 0) {
            DetailDivider()
            if (state.spoilersHidden) {
                DetailRow(stringResource(R.string.team_detail_record)) {
                    Text(
                        stringResource(R.string.action_show_results),
                        style = MaterialTheme.typography.labelLarge,
                        color = RiotColors.Gold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onReveal).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            } else {
                DetailRow(
                    stringResource(R.string.team_detail_record),
                    stringResource(R.string.team_record, record.matchWins, record.matchLosses, record.wins, record.losses),
                )
            }
        }
        profile.nextMatchTime?.let {
            DetailDivider()
            DetailRow(stringResource(R.string.team_detail_next_match), "${Formatters.shortDate(it)} · ${Formatters.time(it)}")
        }
        profile.lastMatchTime?.let {
            DetailDivider()
            DetailRow(stringResource(R.string.team_detail_last_match), Formatters.shortDate(it))
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    DetailRow(label) {
        Text(value, style = MaterialTheme.typography.bodyMedium, color = RiotColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DetailRow(label: String, value: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = RiotColors.TextSecondary, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        value()
    }
}

@Composable
private fun DetailDivider() {
    HorizontalDivider(color = RiotColors.Divider, thickness = 1.dp, modifier = Modifier.padding(horizontal = 16.dp))
}

/** Una competició de l'equip: obre les seves estadístiques en aquella competició. */
@Composable
private fun CompetitionLink(competition: CompetitionRef, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Groups, contentDescription = null, tint = RiotColors.IconGold, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(competition.name, style = MaterialTheme.typography.titleSmall, color = RiotColors.TextPrimary, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = RiotColors.TextTertiary)
    }
}
