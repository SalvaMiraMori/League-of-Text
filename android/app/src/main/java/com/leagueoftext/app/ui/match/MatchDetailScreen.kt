package com.leagueoftext.app.ui.match

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Castle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import com.leagueoftext.app.R
import com.leagueoftext.app.appContainer
import com.leagueoftext.app.data.Draft
import com.leagueoftext.app.data.lineup
import com.leagueoftext.app.data.DraftTeam
import com.leagueoftext.app.data.EventSide
import com.leagueoftext.app.data.EventType
import com.leagueoftext.app.data.Game
import com.leagueoftext.app.data.GameEvent
import com.leagueoftext.app.data.GamePlayers
import com.leagueoftext.app.data.GameState
import com.leagueoftext.app.data.GameStats
import com.leagueoftext.app.data.GoldMarker
import com.leagueoftext.app.data.GoldPoint
import com.leagueoftext.app.data.goldCurve
import com.leagueoftext.app.data.goldMarkers
import com.leagueoftext.app.data.Match
import com.leagueoftext.app.data.MatchState
import com.leagueoftext.app.data.TeamStats
import com.leagueoftext.app.data.dragonKindFromText
import com.leagueoftext.app.data.powerPlayLabel
import com.leagueoftext.app.ui.Formatters
import com.leagueoftext.app.ui.LocalRequestNotificationPermission
import com.leagueoftext.app.ui.components.EmptyState
import com.leagueoftext.app.ui.components.LiveBadge
import com.leagueoftext.app.ui.components.LoadingState
import com.leagueoftext.app.ui.components.MatchTeamsRow
import com.leagueoftext.app.ui.components.RefreshableContent
import com.leagueoftext.app.ui.components.RemoteLogo
import com.leagueoftext.app.ui.components.RiotTabs
import com.leagueoftext.app.ui.components.SubscribeButton
import com.leagueoftext.app.ui.components.rememberTabSwipe
import com.leagueoftext.app.ui.theme.RiotColors

@Composable
fun MatchDetailRoute(matchId: String, onBack: () -> Unit) {
    val container = LocalContext.current.appContainer
    val viewModel: MatchDetailViewModel = viewModel(
        key = "match-$matchId",
        factory = viewModelFactory { initializer { MatchDetailViewModel(matchId, container) } },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val requestPermission = LocalRequestNotificationPermission.current
    MatchDetailScreen(
        state = state,
        onBack = onBack,
        onSelectGame = viewModel::selectGame,
        onReveal = viewModel::revealSpoilers,
        onRefresh = viewModel::refresh,
        onToggleSubscription = {
            requestPermission()
            viewModel.toggleSubscription()
        },
    )
}

@Composable
fun MatchDetailScreen(
    state: MatchDetailUiState,
    onBack: () -> Unit,
    onSelectGame: (Int) -> Unit,
    onReveal: () -> Unit,
    onRefresh: () -> Unit,
    onToggleSubscription: () -> Unit,
) {
    val match = state.match
    Column(Modifier.fillMaxWidth()) {
        TopBar(match, state.subscribed, onBack, onToggleSubscription)
        RefreshableContent(refreshing = state.refreshing, onRefresh = onRefresh) {
            when {
                match == null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    if (state.loading) {
                        LoadingState()
                    } else {
                        EmptyState(Icons.Filled.Info, stringResource(R.string.match_not_found_title), stringResource(R.string.match_not_found_message))
                    }
                }
                else -> MatchContent(match, state, onSelectGame, onReveal)
            }
        }
    }
}

@Composable
private fun TopBar(match: Match?, subscribed: Boolean, onBack: () -> Unit, onToggleSubscription: () -> Unit) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = RiotColors.TextPrimary)
        }
        Spacer(Modifier.weight(1f))
        if (match != null) {
            if (match.state != MatchState.COMPLETED) {
                ChipButton { SubscribeButton(subscribed, onToggleSubscription) }
                Spacer(Modifier.width(10.dp))
            }
            val shareText = stringResource(
                R.string.share_text,
                match.title,
                match.league?.name.orEmpty(),
                Formatters.shortDate(match.startTime),
            )
            ChipButton {
                IconButton(onClick = {
                    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText)
                    context.startActivity(Intent.createChooser(intent, null))
                }) {
                    Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.action_share), tint = RiotColors.TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun ChipButton(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(RiotColors.Chip),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Pestanyes de la partida seleccionada. */
private enum class MatchTab { DETAILS, TIMELINE }

@Composable
private fun MatchContent(
    match: Match,
    state: MatchDetailUiState,
    onSelectGame: (Int) -> Unit,
    onReveal: () -> Unit,
) {
    val hidden = state.spoilersHidden
    val game = state.selectedGame
    val notStarted = game == null || (game.state == GameState.UNSTARTED && state.events.isEmpty())
    // Les pestanyes només hi són quan hi ha alguna cosa a ensenyar (partida començada i sense spoilers amagats).
    val showTabs = !notStarted && !hidden
    var tab by rememberSaveable { mutableIntStateOf(MatchTab.DETAILS.ordinal) }
    val swipe = rememberTabSwipe(
        selected = tab,
        count = if (showTabs) MatchTab.entries.size else 1,
        onSelect = { tab = it },
    )
    // Lliscament llarg i ràpid sobre el gràfic d'or: canvia de pestanya com el lliscament normal
    // (cap a l'esquerra, la pestanya següent; cap a la dreta, l'anterior).
    val onChartSwipe: (Int) -> Unit = { direction ->
        val target = if (direction < 0) tab + 1 else tab - 1
        if (showTabs && target in MatchTab.entries.indices) swipe.select(target)
    }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 32.dp),
        modifier = Modifier
            .fillMaxSize()
            .then(swipe.gestures),
    ) {
        item(key = "teams") {
            Box(Modifier.background(RiotColors.SurfaceHigh)) {
                MatchTeamsRow(match, scoreHidden = hidden, onRevealScore = onReveal)
            }
        }
        item(key = "league") { LeagueRow(match) }
        item(key = "selector") {
            Column {
                Spacer(Modifier.height(8.dp))
                GameSelector(match.bestOf, state.games, game, hidden, onSelectGame)
            }
        }

        when {
            game == null || notStarted -> item(key = "not-started") {
                EmptyState(Icons.Filled.HourglassEmpty, stringResource(R.string.game_not_started_title), stringResource(R.string.game_not_started_message))
            }
            hidden -> item(key = "hidden") { SpoilerCard(onReveal) }
            else -> {
                item(key = "tabs") {
                    RiotTabs(
                        tabs = listOf(stringResource(R.string.tab_details), stringResource(R.string.timeline)),
                        selected = tab,
                        onSelect = swipe::select,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                when (MatchTab.entries[tab]) {
                    MatchTab.DETAILS -> item(key = "details-${game.id}") {
                        // Equips, estadístiques, gràfic d'or i draft en una sola targeta.
                        GameDetailsCard(game, game.stats ?: finalStats(state.events), state.events, onChartSwipe, swipe.content)
                    }
                    MatchTab.TIMELINE -> {
                        if (state.events.isEmpty()) {
                            item(key = "no-events") {
                                Text(
                                    stringResource(R.string.no_events),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = RiotColors.TextSecondary,
                                    modifier = swipe.content.padding(horizontal = 20.dp, vertical = 16.dp),
                                )
                            }
                        }
                        items(state.events, key = { "event-${game.id}-${it.id}" }) { event ->
                            EventRow(event, game.goldTimeline, state.events, onChartSwipe, swipe.content)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LeagueRow(match: Match) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(RiotColors.Surface)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(RiotColors.Background),
            contentAlignment = Alignment.Center,
        ) {
            RemoteLogo(url = match.league?.image.orEmpty(), fallbackText = match.league?.name ?: "LoL", size = 26.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val format = pluralStringResource(R.plurals.best_of, match.bestOf, match.bestOf)
            Text(
                text = listOf(match.blockName, format).filter { it.isNotBlank() }.joinToString(" - "),
                style = MaterialTheme.typography.titleSmall,
                color = RiotColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(match.league?.name, "${Formatters.shortDate(match.startTime)} ${Formatters.time(match.startTime)}")
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = RiotColors.TextTertiary,
            )
        }
        if (match.state == MatchState.LIVE) LiveBadge()
    }
}

@Composable
private fun GameSelector(
    bestOf: Int,
    games: List<Game>,
    selected: Game?,
    spoilersHidden: Boolean,
    onSelect: (Int) -> Unit,
) {
    val count = maxOf(bestOf, games.maxOfOrNull { it.number } ?: 0, 1)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(RiotColors.Surface)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.game_label), style = MaterialTheme.typography.titleSmall, color = RiotColors.TextTertiary)
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (number in 1..count) {
                val game = games.firstOrNull { it.number == number }
                // Amb els resultats amagats no es revela quantes partides s'han jugat.
                val enabled = game != null && (spoilersHidden || game.state != GameState.UNSTARTED)
                val isSelected = selected?.number == number
                val shape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(shape)
                        .then(if (isSelected) Modifier.border(BorderStroke(2.dp, RiotColors.TextPrimary), shape) else Modifier)
                        .clickable(enabled = enabled) { onSelect(number) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = number.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (enabled) RiotColors.TextPrimary else RiotColors.TextTertiary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpoilerCard(onReveal: () -> Unit) {
    Column(
        modifier = Modifier
            .padding(16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.spoilers_hidden_title), style = MaterialTheme.typography.titleMedium, color = RiotColors.TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.spoilers_hidden_message),
            style = MaterialTheme.typography.bodyMedium,
            color = RiotColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(RiotColors.Chip)
                .clickable(onClick = onReveal)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Visibility, contentDescription = null, tint = RiotColors.Gold, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_show_results), style = MaterialTheme.typography.labelLarge, color = RiotColors.TextPrimary)
        }
    }
}

/**
 * Targeta de detalls de la partida: equips, estat i guanyador; a sota les estadístiques (or,
 * kills, torres...), el gràfic de diferència d'or i, si n'hi ha, el draft i els jugadors junts
 * (una fila per posició) i els bans. En directe, tot s'actualitza amb cada lectura del backend.
 */
@Composable
private fun GameDetailsCard(
    game: Game,
    stats: GameStats?,
    events: List<GameEvent>,
    onChartSwipe: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val draft = game.draft
    val players = game.players
    val blueName = game.blueTeam.ifBlank { "BLUE" }
    val redName = game.redTeam.ifBlank { "RED" }
    Column(
        modifier = modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .padding(vertical = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(blueName, color = RiotColors.BlueSide, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            val status = when {
                game.state == GameState.COMPLETED -> stringResource(R.string.game_finished)
                game.paused -> stringResource(R.string.game_paused)
                game.playingSeconds > 0 -> Formatters.clock(game.playingSeconds)
                else -> ""
            }
            Text(status, style = MaterialTheme.typography.labelLarge, color = RiotColors.TextSecondary)
            Text(
                redName,
                color = RiotColors.RedSide,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        // Buffs del baró i de l'Elder sota el nom de cada equip, només mentre es juga.
        if (stats != null && game.state != GameState.COMPLETED) {
            BuffsRow(stats, game.playingSeconds, horizontalPadding = 20.dp, compact = false)
        }
        game.winnerId?.let { winnerId ->
            val winnerName = when (winnerId) {
                game.blueTeamId -> blueName
                game.redTeamId -> redName
                else -> null
            }
            if (winnerName != null) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(RiotColors.Win.copy(alpha = 0.18f))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = RiotColors.Win, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.game_winner, winnerName), color = RiotColors.Win, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if (stats != null) {
            Spacer(Modifier.height(12.dp))
            // Gràfic d'or fins ara (en directe, l'últim punt és l'or actual) amb els objectius a sota.
            StatsBlock(
                stats,
                horizontalPadding = 20.dp,
                gold = GoldChartData(goldCurve(game.goldTimeline, game.playingSeconds, stats), goldMarkers(events), blueName, redName, onChartSwipe),
            )
        }
        // Draft i jugadors en una sola secció: en directe, l'estat actual (amb or actual, vida i
        // multikills); acabada, el final.
        if (draft != null || players != null) {
            HorizontalDivider(color = RiotColors.Divider, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
            DraftAndPlayersSection(draft, players, live = game.state != GameState.COMPLETED, stateKey = "game-${game.id}")
        }
        // Minimapa (només GRID): en directe, l'última lectura. En una partida acabada no surt al resum
        // (sí al detall de cada notificació de la cronologia, amb el mapa d'aquell moment).
        if (game.state != GameState.COMPLETED) {
            game.map?.let { map ->
                HorizontalDivider(color = RiotColors.Divider, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
                MapSection(map, players, showPlayers = true, stateKey = "map-${game.id}")
            }
        }
    }
}

/**
 * Draft i jugadors: una fila per posició (top → suport) amb el campió i el jugador de cada equip,
 * el blau a l'esquerra i el vermell a la dreta (vegeu [LineupRows]). Quan GRID ja dona les
 * estadístiques, cada fila mostra el nivell i el K/M/A i es pot ampliar per comparar els dos
 * jugadors. A sota, els bans en gris. En directe es va omplint; els buits són requadres buits.
 */
@Composable
private fun DraftAndPlayersSection(draft: Draft?, players: GamePlayers?, live: Boolean, stateKey: String) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Groups, contentDescription = null, tint = RiotColors.TextTertiary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(if (draft != null) R.string.draft_players_title else R.string.players_title),
                style = MaterialTheme.typography.titleSmall,
                color = RiotColors.TextPrimary,
            )
            if (draft != null && !draft.complete) {
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.draft_in_progress), style = MaterialTheme.typography.labelMedium, color = RiotColors.Gold)
            }
            Spacer(Modifier.weight(1f))
            if (!draft?.patch.isNullOrBlank()) {
                Text(stringResource(R.string.draft_patch, draft!!.patch), style = MaterialTheme.typography.labelMedium, color = RiotColors.TextTertiary)
            }
        }
        Spacer(Modifier.height(4.dp))
        val slots = if (draft != null) Draft.SLOTS else 0
        LineupRows(
            blue = lineup(draft?.blue?.picks.orEmpty(), players?.blue.orEmpty(), slots),
            red = lineup(draft?.red?.picks.orEmpty(), players?.red.orEmpty(), slots),
            live = live,
            stateKey = stateKey,
            horizontalPadding = 12.dp,
        )
        if (draft != null) {
            Spacer(Modifier.height(10.dp))
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(stringResource(R.string.draft_bans), style = MaterialTheme.typography.labelMedium, color = RiotColors.TextTertiary)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth()) {
                    DraftBans(draft.blue, alignEnd = false, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(16.dp))
                    DraftBans(draft.red, alignEnd = true, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DraftBans(team: DraftTeam, alignEnd: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp, if (alignEnd) Alignment.End else Alignment.Start),
    ) {
        for (index in 0 until maxOf(Draft.SLOTS, team.bans.size)) {
            val ban = team.bans.getOrNull(index)
            ChampionIcon(ban?.champion.orEmpty(), ban?.image.orEmpty(), size = 22.dp, greyed = true)
        }
    }
}

/**
 * Icona d'un campió o d'un objecte (Data Dragon), quadrada amb les cantonades arrodonides. Els bans
 * i els jugadors morts surten en gris ([greyed]). Si no hi ha nom (draft en curs) és un requadre
 * buit; si la imatge no carrega o no n'hi ha, les inicials.
 */
@Composable
internal fun ChampionIcon(champion: String, image: String, size: Dp, greyed: Boolean = false) {
    var failed by remember(image) { mutableStateOf(image.isBlank()) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.22f))
            .background(RiotColors.Chip),
        contentAlignment = Alignment.Center,
    ) {
        when {
            champion.isBlank() -> Unit
            failed -> Text(
                text = Formatters.initials(champion),
                color = RiotColors.TextSecondary,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.34f).sp,
                maxLines = 1,
            )
            else -> AsyncImage(
                model = image,
                contentDescription = champion,
                contentScale = ContentScale.Crop,
                colorFilter = if (greyed) GRAYSCALE else null,
                alpha = if (greyed) 0.7f else 1f,
                onError = { failed = true },
                // Les icones de Data Dragon porten un marc fosc dins la imatge: s'amplien i el
                // requadre arrodonit (clip) en retalla les vores.
                modifier = Modifier.fillMaxSize().scale(ICON_ZOOM),
            )
        }
    }
}

/** Ampliació de les icones per amagar-ne el marc fosc (≈6 % de cada costat). */
private const val ICON_ZOOM = 1.15f

private val GRAYSCALE = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** Punts i marques del gràfic d'or que va sota la fila «Or» de [StatsBlock], i els noms dels equips. */
private data class GoldChartData(
    val points: List<GoldPoint>,
    val markers: List<GoldMarker>,
    val blueName: String,
    val redName: String,
    /** Lliscament llarg i ràpid sobre el gràfic: rep el sentit (-1 cap a l'esquerra, 1 cap a la dreta). */
    val onSwipe: (Int) -> Unit = {},
)

/**
 * Bloc d'estadístiques blau contra vermell, compartit pel resum final i per les notificacions de la cronologia.
 * L'or va primer i, just a sota, el gràfic de diferència d'or ([gold]). Si no hi ha prou punts per
 * dibuixar-lo (partits importats, partides antigues), la barra blava/vermella amb la proporció d'or
 * de cada equip.
 */
@Composable
private fun StatsBlock(
    stats: GameStats,
    horizontalPadding: Dp,
    compact: Boolean = false,
    gold: GoldChartData? = null,
) {
    val rowPadding = if (compact) 4.dp else 7.dp
    GoldRow(stats, horizontalPadding, rowPadding, compact)
    if (gold != null && gold.points.size >= 2) {
        Spacer(Modifier.height(2.dp))
        GoldDiffChart(gold.points, gold.blueName, gold.redName, gold.markers, horizontalPadding, compact = compact, onSwipe = gold.onSwipe)
    } else {
        GoldBar(stats.blue.gold, stats.red.gold, horizontalPadding)
    }
    Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
    StatRow(CrossedSwords, stringResource(R.string.stat_kills), stats.blue.kills, stats.red.kills, horizontalPadding, rowPadding, compact, iconUrl = RiotIcons.KILLS)
    StatRow(Icons.Filled.Castle, stringResource(R.string.stat_towers), stats.blue.towers, stats.red.towers, horizontalPadding, rowPadding, compact, iconUrl = RiotIcons.TOWER)
    // Plaques (fins al minut 14) i larves: només amb GRID. Un «–» (i sense diferència) si se'n sap
    // la d'un sol equip.
    if (stats.hasPlates) {
        StatRow(Icons.Filled.Layers, stringResource(R.string.stat_plates), stats.blue.plates, stats.red.plates, horizontalPadding, rowPadding, compact)
    }
    // Els buffs del baró i de l'Elder van sota els noms dels equips (vegeu BuffsRow).
    if (stats.hasDragonTypes) {
        // Una icona per drac en lloc del número.
        DragonsRow(stats, stringResource(R.string.stat_dragons), Icons.Filled.Whatshot, horizontalPadding, rowPadding, compact)
    } else {
        // Notificacions antigues sense `dragonTypes`: només el número.
        StatRow(
            Icons.Filled.Whatshot, stringResource(R.string.stat_dragons), stats.blue.dragons, stats.red.dragons,
            horizontalPadding, rowPadding, compact, iconUrl = RiotIcons.DRAGON,
        )
    }
    if (stats.hasVoidGrubs) {
        StatRow(Icons.Filled.BugReport, stringResource(R.string.stat_voidgrubs), stats.blue.voidGrubs ?: 0, stats.red.voidGrubs ?: 0, horizontalPadding, rowPadding, compact, iconUrl = RiotIcons.VOIDGRUB)
    }
    StatRow(
        Icons.Filled.AutoAwesome, stringResource(R.string.stat_barons), stats.blue.barons, stats.red.barons,
        horizontalPadding, rowPadding, compact, iconUrl = RiotIcons.BARON,
    )
    StatRow(Icons.Filled.Shield, stringResource(R.string.stat_inhibitors), stats.blue.inhibitors, stats.red.inhibitors, horizontalPadding, rowPadding, compact, iconUrl = RiotIcons.INHIBITOR)
}

/**
 * Fila de l'or, com al marcador de la retransmissió: la icona de monedes a fora de cada xifra
 * (a l'esquerra de l'or del blau i a la dreta del vermell) i, al mig, la diferència en la mateixa
 * pastilla que a la taula de jugadors, amb la marca del color de l'equip que va davant.
 */
@Composable
private fun GoldRow(stats: GameStats, horizontalPadding: Dp, verticalPadding: Dp, compact: Boolean) {
    val valueStyle = (if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium).tabular()
    val iconSize = if (compact) 14.dp else 16.dp
    val goldName = stringResource(R.string.stat_gold)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            IconSlot(compact) { NamedIcon(goldName) { GoldCoinsIcon(iconSize) } }
            Spacer(Modifier.width(8.dp))
            Text(stats.blue.goldLabel, style = valueStyle, color = RiotColors.TextPrimary)
        }
        // La diferència, de la mateixa mida que l'or de cada equip.
        Difference(stats.blue.gold, stats.red.gold, textStyle = valueStyle, height = if (compact) 22.dp else 26.dp, format = ::goldDiffText)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text(stats.red.goldLabel, style = valueStyle, color = RiotColors.TextPrimary)
            Spacer(Modifier.width(8.dp))
            IconSlot(compact) { NamedIcon(goldName) { GoldCoinsIcon(iconSize) } }
        }
    }
}

/**
 * Icona de l'or: dues monedes apilades vistes de costat (una icona pròpia, de l'estil de la del
 * marcador de la retransmissió), d'un sol color com les altres icones de les estadístiques.
 *
 * Com que és d'un sol color, les vores (entre la cara i el gruix de cada moneda, i entre les dues
 * monedes) es fan buidant píxels amb `BlendMode.Clear` en una capa pròpia: així es veu el fons de
 * la targeta, sigui quin sigui.
 */
@Composable
internal fun GoldCoinsIcon(size: Dp, tint: Color = RiotColors.IconGold) {
    Canvas(Modifier.size(size).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val w = this.size.width
        val h = this.size.height
        val coinW = w * 0.78f
        val faceH = h * 0.36f   // cara de dalt (el·lipse)
        val rim = h * 0.2f      // gruix de la moneda
        val gap = (h * 0.07f).coerceAtLeast(1f)

        fun coin(left: Float, top: Float) {
            // Silueta buidada una mica més gran: separa aquesta moneda de la que té a sota.
            drawOval(Color.Black, Offset(left - gap, top - gap), Size(coinW + 2 * gap, faceH + 2 * gap), blendMode = BlendMode.Clear)
            drawRect(Color.Black, Offset(left - gap, top + faceH / 2), Size(coinW + 2 * gap, rim), blendMode = BlendMode.Clear)
            drawOval(Color.Black, Offset(left - gap, top + rim - gap), Size(coinW + 2 * gap, faceH + 2 * gap), blendMode = BlendMode.Clear)
            // Gruix (el·lipse de baix + rectangle) i, a sobre, la cara separada per una vora buida.
            drawOval(tint, Offset(left, top + rim), Size(coinW, faceH))
            drawRect(tint, Offset(left, top + faceH / 2), Size(coinW, rim))
            drawOval(Color.Black, Offset(left, top), Size(coinW, faceH), style = Stroke(gap * 2), blendMode = BlendMode.Clear)
            drawOval(tint, Offset(left + gap, top + gap), Size(coinW - 2 * gap, faceH - 2 * gap))
        }

        val bottomTop = h - faceH - rim
        coin(left = 0f, top = bottomTop)                            // moneda de baix, a l'esquerra
        coin(left = w - coinW, top = bottomTop - faceH * 0.8f)      // moneda de dalt, a la dreta
    }
}

/**
 * Estadístiques finals del joc segons els esdeveniments: les de la notificació "X wins the game"
 * i, si no n'hi ha, les de l'esdeveniment més recent que en tingui (la llista ve del més nou al més antic).
 */
internal fun finalStats(events: List<GameEvent>): GameStats? =
    events.firstOrNull { it.type == EventType.GAME_END && it.stats != null }?.stats
        ?: events.firstOrNull { it.stats != null }?.stats

/** Fracció de la barra que correspon a l'equip blau segons l'or (meitat i meitat si no hi ha dades). */
internal fun blueGoldFraction(blue: Int, red: Int): Float {
    val total = blue + red
    if (total <= 0) return 0.5f
    return (blue.toFloat() / total).coerceIn(0.02f, 0.98f)
}

@Composable
private fun GoldBar(blue: Int, red: Int, horizontalPadding: Dp) {
    val blueFraction = blueGoldFraction(blue, red)
    Row(
        Modifier
            .padding(horizontal = horizontalPadding)
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
    ) {
        Box(Modifier.weight(blueFraction).fillMaxHeight().background(RiotColors.BlueSide))
        Spacer(Modifier.width(2.dp))
        Box(Modifier.weight(1f - blueFraction).fillMaxHeight().background(RiotColors.RedSide))
    }
}

/**
 * Buffs actius del baró i de l'Elder, sota el nom de cada equip: els del blau a l'esquerra i els
 * del vermell a la dreta, un sota l'altre (primer el baró i després l'Elder). No ocupa lloc si cap
 * equip en té. [seconds] és el temps de joc de les estadístiques: en directe, l'actual
 * (s'actualitza amb cada lectura); a la cronologia, el de la notificació.
 */
@Composable
private fun BuffsRow(stats: GameStats, seconds: Int, horizontalPadding: Dp, compact: Boolean) {
    @Composable
    fun badges(team: TeamStats, end: Boolean) {
        val baron = team.baronBuffLeft(seconds)
        val elder = team.elderBuffLeft(seconds)
        if (baron > 0) {
            val powerPlay = team.baronPowerPlay
            var description = stringResource(R.string.buff_baron_left, Formatters.clock(baron))
            if (powerPlay != null) description += ". " + stringResource(R.string.buff_baron_power_play, powerPlayLabel(powerPlay))
            BuffBadge(baron, RiotColors.Baron, description, compact, value = powerPlay, end = end) { size ->
                RiotIcon(RiotIcons.BARON, Icons.Filled.Stars, size, tint = RiotColors.Baron)
            }
        }
        if (elder > 0) {
            BuffBadge(elder, RiotColors.Elder, stringResource(R.string.buff_elder_left, Formatters.clock(elder)), compact, end = end) { size ->
                DragonImage(DragonKind.ELDER, size)
            }
        }
    }
    val any = listOf(stats.blue, stats.red).any { it.baronBuffLeft(seconds) > 0 || it.elderBuffLeft(seconds) > 0 }
    if (!any) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = horizontalPadding, end = horizontalPadding, top = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.Start) {
            badges(stats.blue, end = false)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.End) {
            badges(stats.red, end = true)
        }
    }
}

/**
 * Pastilla del color del buff (lila per al baró, cian per a l'Elder) amb la icona de Riot del
 * monstre ([icon], que rep la mida) i el temps que queda («2:15»). Al baró, [value] és l'or que ha
 * generat fins ara («Baron power play», de GRID): surt al costat del temps, en daurat («+1.2k»).
 * Les del vermell ([end]) van en mirall: la icona a la dreta, cap a la vora del seu costat.
 */
@Composable
private fun BuffBadge(
    left: Int,
    color: Color,
    description: String,
    compact: Boolean,
    value: Int? = null,
    /** Pastilla del vermell: en mirall, amb la icona a la dreta (cap a la vora del seu costat). */
    end: Boolean = false,
    icon: @Composable (Dp) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(if (value != null) RoundedCornerShape(8.dp) else RoundedCornerShape(50))
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val iconSize = if (compact) 13.dp else 14.dp
        val time: @Composable () -> Unit = {
            Text(
                Formatters.clock(left).removePrefix("0"),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = color,
            )
        }
        val gold: @Composable () -> Unit = {
            if (value != null) {
                Text(
                    powerPlayLabel(value),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 11.sp),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = RiotColors.Gold,
                )
            }
        }
        // Blau: icona, temps, or. Vermell (en mirall): or, temps, icona.
        if (!end) {
            icon(iconSize)
            Spacer(Modifier.width(3.dp))
            time()
            if (value != null) Spacer(Modifier.width(5.dp))
            gold()
        } else {
            gold()
            if (value != null) Spacer(Modifier.width(5.dp))
            time()
            Spacer(Modifier.width(3.dp))
            icon(iconSize)
        }
    }
}

/**
 * Fila d'estadístiques dels equips, com les de la comparació de jugadors: la icona als dos laterals
 * (sense etiqueta; tocant-la surt una bombolla amb [label], vegeu [NamedIcon]), el valor de cada equip al costat de la
 * seva icona i, al mig, la diferència marcada cap a l'equip que va davant ([Difference]). El valor
 * del que va davant surt en negreta i el de l'altre, en gris. Un valor `null` surt com a «–» i
 * aleshores no hi ha diferència.
 */
@Composable
internal fun StatRow(
    icon: ImageVector,
    label: String,
    blue: Int?,
    red: Int?,
    horizontalPadding: Dp,
    verticalPadding: Dp,
    compact: Boolean,
    /** Indicador al costat del valor del blau (cap al centre), p. ex. el buff del baró. */
    blueBadge: (@Composable () -> Unit)? = null,
    redBadge: (@Composable () -> Unit)? = null,
    /** Icona de Riot de l'estadística (vegeu [RiotIcons]); si no n'hi ha o no arriba, [icon]. */
    iconUrl: String? = null,
) {
    val valueStyle = (if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium).tabular()
    val iconSize = if (compact) 14.dp else 16.dp
    val blueLeads = blue != null && red != null && blue > red
    val redLeads = blue != null && red != null && red > blue
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconSlot(compact) { NamedIcon(label) { RiotIcon(iconUrl, icon, if (iconUrl != null) iconSize + 2.dp else iconSize, contentDescription = label) } }
        Spacer(Modifier.width(8.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                blue?.toString() ?: "–",
                style = valueStyle,
                fontWeight = if (blueLeads) FontWeight.Bold else FontWeight.Normal,
                color = if (redLeads) RiotColors.TextSecondary else RiotColors.TextPrimary,
            )
            blueBadge?.let {
                Spacer(Modifier.width(8.dp))
                it()
            }
        }
        Box(contentAlignment = Alignment.Center, modifier = Modifier.width(TEAM_DIFF_WIDTH)) {
            Difference(blue, red, height = if (compact) 16.dp else 18.dp) { it.toString() }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            redBadge?.let {
                it()
                Spacer(Modifier.width(8.dp))
            }
            Text(
                red?.toString() ?: "–",
                style = valueStyle,
                fontWeight = if (redLeads) FontWeight.Bold else FontWeight.Normal,
                color = if (blueLeads) RiotColors.TextSecondary else RiotColors.TextPrimary,
                textAlign = TextAlign.End,
            )
        }
        Spacer(Modifier.width(8.dp))
        IconSlot(compact) { NamedIcon(label) { RiotIcon(iconUrl, icon, if (iconUrl != null) iconSize + 2.dp else iconSize) } }
    }
}

/**
 * Columna de la icona de les files d'estadístiques (equips i jugadors): d'amplada fixa i amb la
 * icona centrada, perquè les icones de mides diferents (les de Riot, una mica més grans, les de
 * Material, les monedes) quedin alineades en columna i els valors comencin tots al mateix lloc.
 */
internal fun statIconSlot(compact: Boolean): Dp = if (compact) 18.dp else 20.dp

@Composable
internal fun IconSlot(compact: Boolean, content: @Composable () -> Unit) {
    Box(Modifier.width(statIconSlot(compact)), contentAlignment = Alignment.Center) { content() }
}

/** Xifres d'amplada fixa (`tnum`): els números de files diferents queden alineats dígit a dígit. */
internal fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** Amplada fixa de la columna de la diferència a les files dels equips: així els valors queden alineats. */
internal val TEAM_DIFF_WIDTH = 48.dp

@Composable
private fun EventRow(
    event: GameEvent,
    goldTimeline: List<GoldPoint>,
    events: List<GameEvent>,
    onChartSwipe: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(event.id) { mutableStateOf(false) }
    val sideColor = when (event.side) {
        EventSide.BLUE -> RiotColors.BlueSide
        EventSide.RED -> RiotColors.RedSide
        null -> RiotColors.Gold
    }
    Column(modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = event.hasSummary) { expanded = !expanded }
                .padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = event.playingTime,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = RiotColors.TextSecondary,
                    modifier = Modifier.width(52.dp).padding(top = 6.dp),
                )
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(sideColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    // Objectius: la icona de Riot sobre el cercle del color de l'equip (vegeu eventIconUrl).
                    val url = eventIconUrl(event.type, event.text)
                    RiotIcon(
                        url = url,
                        fallback = { Icon(markerIcon(event.type, event.text), contentDescription = null, tint = sideColor, modifier = Modifier.size(16.dp)) },
                        size = 22.dp,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = event.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (event.type.isHighlight()) RiotColors.TextPrimary else RiotColors.TextPrimary.copy(alpha = 0.85f),
                    fontWeight = if (event.type.isHighlight()) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.weight(1f).padding(top = 5.dp),
                )
            }
        }
        // Fora de la fila (que té el sagnat del text): tan ampla com la targeta de detalls de la partida.
        AnimatedVisibility(visible = expanded && event.hasSummary) {
            event.stats?.let { stats -> EventStatsCard(event, stats, goldTimeline, events, onChartSwipe) }
        }
        HorizontalDivider(color = RiotColors.Divider.copy(alpha = 0.6f), modifier = Modifier.padding(start = 94.dp))
    }
}

/**
 * Estadístiques, gràfic d'or i jugadors del moment de la notificació. Té la mateixa amplada i els
 * mateixos marges que la targeta de detalls de la partida, i els jugadors surten igual que allà.
 * El gràfic d'or arriba fins a la notificació (els punts del joc fins aquell moment i l'or de la
 * notificació), amb els objectius fets fins llavors.
 */
@Composable
private fun EventStatsCard(
    event: GameEvent,
    stats: GameStats,
    goldTimeline: List<GoldPoint>,
    events: List<GameEvent>,
    onChartSwipe: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(RiotColors.Surface)
            .padding(vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                event.blueTeam.ifBlank { "BLUE" },
                color = RiotColors.BlueSide,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                event.playingTime,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = RiotColors.TextSecondary,
            )
            Text(
                event.redTeam.ifBlank { "RED" },
                color = RiotColors.RedSide,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        // Buffs actius en el moment de la notificació (també la de final de partida).
        BuffsRow(stats, event.playingSeconds, horizontalPadding = 20.dp, compact = true)
        Spacer(Modifier.height(6.dp))
        // Gràfic d'or fins a la notificació, amb els objectius fets fins llavors.
        StatsBlock(
            stats,
            horizontalPadding = 20.dp,
            compact = true,
            gold = GoldChartData(
                points = goldCurve(goldTimeline, event.playingSeconds, stats),
                markers = goldMarkers(events, until = event),
                blueName = event.blueTeam.ifBlank { "BLUE" },
                redName = event.redTeam.ifBlank { "RED" },
                onSwipe = onChartSwipe,
            ),
        )
        // Jugadors en el moment de la notificació, com al resum d'una partida en directe. La de
        // final de partida ja és l'estat final: sense or actual, vida ni multikills.
        event.players?.let { players ->
            HorizontalDivider(color = RiotColors.Divider, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            PlayersSection(
                players = players,
                live = event.type != EventType.GAME_END,
                stateKey = "event-${event.id}",
                horizontalPadding = 12.dp,
            )
        }
        // Minimapa en el moment de la notificació. El de final de partida, sense jugadors.
        event.map?.let { map ->
            HorizontalDivider(color = RiotColors.Divider, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            MapSection(
                map = map,
                players = event.players,
                showPlayers = event.type != EventType.GAME_END,
                stateKey = "event-map-${event.id}",
                compact = true,
            )
        }
    }
}

internal fun EventType.icon(): ImageVector = when (this) {
    EventType.DRAFT -> Icons.Filled.Groups
    EventType.GAME_START -> Icons.Filled.Flag
    EventType.GAME_END -> Icons.Filled.EmojiEvents
    EventType.KILL -> CrossedSwords
    EventType.FIRST_BLOOD -> Icons.Filled.WaterDrop
    EventType.MULTIKILL -> Icons.Filled.LocalFireDepartment
    EventType.TOWER, EventType.FIRST_TOWER -> Icons.Filled.Castle
    EventType.INHIBITOR -> Icons.Filled.Shield
    EventType.BARON, EventType.BARON_POWER_PLAY -> Icons.Filled.Stars
    EventType.DRAGON -> Icons.Filled.Whatshot
    EventType.ELDER, EventType.SOUL, EventType.SOUL_POINT -> Icons.Filled.AutoAwesome
    EventType.VOIDGRUBS -> Icons.Filled.BugReport
    EventType.HERALD -> Icons.Filled.Visibility
    EventType.PAUSE -> Icons.Filled.Pause
    EventType.UNPAUSE -> Icons.Filled.PlayArrow
    EventType.OTHER -> Icons.Filled.Info
}

private fun EventType.isHighlight(): Boolean = this in setOf(
    EventType.DRAFT, EventType.GAME_END, EventType.FIRST_BLOOD, EventType.MULTIKILL, EventType.BARON,
    EventType.SOUL, EventType.SOUL_POINT, EventType.ELDER, EventType.FIRST_TOWER,
)

/**
 * Icona d'una notificació a la cronologia i al gràfic d'or: la del tipus, excepte els dracs, el
 * punt d'ànima i l'ànima, que porten el símbol de l'element (del text: «GEN killed an ocean dragon.»).
 */
internal fun markerIcon(type: EventType, text: String): ImageVector {
    if (type == EventType.ELDER) return type.icon()
    if (type != EventType.DRAGON && type != EventType.SOUL && type != EventType.SOUL_POINT) return type.icon()
    val kind = DragonKind.from(dragonKindFromText(text))
    return if (kind == DragonKind.UNKNOWN) type.icon() else kind.glyph
}
