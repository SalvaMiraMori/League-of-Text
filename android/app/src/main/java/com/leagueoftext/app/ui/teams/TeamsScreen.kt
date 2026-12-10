package com.leagueoftext.app.ui.teams

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import com.leagueoftext.app.data.Region
import com.leagueoftext.app.data.RegionGroup
import com.leagueoftext.app.data.TeamProfile
import com.leagueoftext.app.data.groupByRegion
import com.leagueoftext.app.data.regionsOf
import com.leagueoftext.app.ui.Formatters
import com.leagueoftext.app.ui.components.EmptyState
import com.leagueoftext.app.ui.components.LiveBadge
import com.leagueoftext.app.ui.components.LoadingState
import com.leagueoftext.app.ui.components.ManualRefresh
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

data class TeamsUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    /** Regions que tenen algun equip (xips de filtre). */
    val regions: List<Region> = emptyList(),
    /** Regió triada als xips; `null` = totes. */
    val selectedRegion: Region? = null,
    val groups: List<RegionGroup> = emptyList(),
    val followed: Set<String> = emptySet(),
    val refreshing: Boolean = false,
) {
    val isEmpty: Boolean get() = groups.isEmpty()
}

class TeamsViewModel(private val container: AppContainer) : ViewModel() {

    private val repository = container.teams
    private val manualRefresh = ManualRefresh(this)
    private val region = MutableStateFlow<Region?>(null)

    val uiState: StateFlow<TeamsUiState> = combine(
        repository.all,
        region,
        container.subscriptions.teams,
        manualRefresh.refreshing,
    ) { feed, selected, followed, refreshing ->
        // Només els equips amb plantilla (el backend ja no desa els altres; per si en queda algun d'abans).
        val withRoster = feed.data.filter { it.roster.isNotEmpty() }
        val regions = regionsOf(withRoster)
        // Si la regió triada ja no té cap equip (p. ex. després de refrescar), es tornen a mostrar totes.
        val active = selected?.takeIf { it in regions }
        TeamsUiState(
            loading = feed.loading,
            error = feed.error != null && feed.data.isEmpty(),
            regions = regions,
            selectedRegion = active,
            groups = groupByRegion(withRoster, active),
            followed = followed,
            refreshing = refreshing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TeamsUiState())

    fun selectRegion(value: Region?) {
        region.value = value
    }

    fun refresh() = manualRefresh.launch { repository.refreshAll() }
}

/** Pestanya «Equips»: tots els equips, classificats per regió (LCK, LPL, LEC…). */
@Composable
fun TeamsRoute(onOpenTeam: (String) -> Unit) {
    val container = LocalContext.current.appContainer
    val viewModel: TeamsViewModel = viewModel(factory = viewModelFactory { initializer { TeamsViewModel(container) } })
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    RefreshableContent(refreshing = state.refreshing, onRefresh = viewModel::refresh) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
            item(key = "header") { ScreenHeader(stringResource(R.string.tab_teams)) }
            when {
                state.isEmpty && state.loading -> item(key = "loading") { LoadingState() }
                state.isEmpty -> item(key = "empty") {
                    EmptyState(
                        Icons.Outlined.Groups,
                        stringResource(if (state.error) R.string.error_title_teams else R.string.teams_list_empty_title),
                        stringResource(if (state.error) R.string.error_message else R.string.teams_list_empty_message),
                    )
                }
                else -> {
                    item(key = "regions") { RegionChips(state.regions, state.selectedRegion, viewModel::selectRegion) }
                    state.groups.forEach { group ->
                        item(key = "region-${group.region.id}") { SectionHeader(regionName(group.region)) }
                        items(group.teams, key = { "team-${it.id}" }) { team ->
                            TeamListRow(
                                team = team,
                                followed = team.id in state.followed,
                                onClick = { onOpenTeam(team.id) },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Nom d'una regió: l'abreviatura de la lliga o «Altres regions». */
@Composable
internal fun regionName(region: Region): String =
    if (region == Region.OTHER) stringResource(R.string.region_other) else region.label

/** Xips de regió: «Totes» i una per regió amb equips; la triada amb vora daurada. */
@Composable
private fun RegionChips(regions: List<Region>, selected: Region?, onSelect: (Region?) -> Unit) {
    if (regions.size < 2) return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
    ) {
        item(key = "all") { RegionChip(stringResource(R.string.teams_region_all), selected == null) { onSelect(null) } }
        items(regions, key = { it.id }) { region ->
            RegionChip(regionName(region), selected == region) { onSelect(region) }
        }
    }
}

@Composable
private fun RegionChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) RiotColors.SurfaceHigh else RiotColors.Chip)
            .then(if (selected) Modifier.border(1.dp, RiotColors.Gold, shape) else Modifier)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) RiotColors.TextPrimary else RiotColors.TextSecondary,
            maxLines = 1,
        )
    }
}

/** Color de l'equip per a la interfície, o [fallback] si GRID no l'ha donat. */
internal fun TeamProfile.uiColor(fallback: Color = RiotColors.Gold): Color = colorArgb?.let { Color(it) } ?: fallback

/**
 * Un equip a la llista: una franja amb el seu color, el logotip, el codi i el nom i, a la dreta,
 * «EN DIRECTE» si juga ara o la data del pròxim partit, i la campaneta si se segueix.
 */
@Composable
private fun TeamListRow(team: TeamProfile, followed: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(team.uiColor(RiotColors.Chip)))
        Spacer(Modifier.width(12.dp))
        RemoteLogo(url = team.team.image, fallbackText = team.team.code, size = 40.dp, contentDescription = team.team.name)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = team.team.code,
                    style = MaterialTheme.typography.titleMedium,
                    color = RiotColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                if (followed) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Filled.NotificationsActive,
                        contentDescription = stringResource(R.string.following_label),
                        tint = RiotColors.Gold,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            Text(
                text = team.team.name,
                style = MaterialTheme.typography.bodyMedium,
                color = RiotColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            team.live -> LiveBadge()
            team.nextMatchTime != null -> Column(horizontalAlignment = Alignment.End) {
                Text(
                    stringResource(R.string.team_next_match_short),
                    style = MaterialTheme.typography.labelSmall,
                    color = RiotColors.TextTertiary,
                )
                Text(
                    Formatters.shortDate(team.nextMatchTime),
                    style = MaterialTheme.typography.labelMedium,
                    color = RiotColors.TextSecondary,
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = RiotColors.TextTertiary,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}
