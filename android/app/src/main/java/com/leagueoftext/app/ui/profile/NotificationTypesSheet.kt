package com.leagueoftext.app.ui.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Castle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.leagueoftext.app.R
import com.leagueoftext.app.data.NotificationCategory
import com.leagueoftext.app.data.NotificationLevel
import com.leagueoftext.app.ui.match.CrossedSwords
import com.leagueoftext.app.ui.match.RiotIcon
import com.leagueoftext.app.ui.match.RiotIcons
import com.leagueoftext.app.ui.theme.RiotColors

/** Nivells que es poden triar directament (el personalitzat surt sol en tocar els grups). */
private val PRESETS = listOf(NotificationLevel.RESULTS, NotificationLevel.MAJOR, NotificationLevel.ALL)

/**
 * Full inferior del Perfil per triar quins avisos arriben dels partits seguits: tres nivells
 * predefinits a dalt i, a sota, cada grup amb el seu interruptor. Tocar un grup passa a
 * «Personalitzat» si la combinació no coincideix amb cap nivell.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotificationTypesSheet(
    categories: Set<NotificationCategory>,
    onLevel: (NotificationLevel) -> Unit,
    onCategory: (NotificationCategory, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val level = NotificationLevel.of(categories)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RiotColors.Surface,
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        ) {
            Text(
                stringResource(R.string.notification_types_title),
                style = MaterialTheme.typography.titleLarge,
                color = RiotColors.TextPrimary,
            )
            Text(
                stringResource(R.string.notification_types_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = RiotColors.TextSecondary,
            )
            Spacer(Modifier.height(12.dp))

            PRESETS.forEach { preset ->
                LevelRow(preset, selected = preset == level) { onLevel(preset) }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = RiotColors.Divider)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.notification_customize),
                    style = MaterialTheme.typography.titleMedium,
                    color = RiotColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (level == NotificationLevel.CUSTOM) {
                    Text(
                        stringResource(R.string.notification_level_custom),
                        style = MaterialTheme.typography.labelMedium,
                        color = RiotColors.Gold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(RiotColors.Gold.copy(alpha = 0.15f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))

            NotificationCategory.entries.forEach { category ->
                CategoryRow(category, checked = category in categories) { onCategory(category, it) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun LevelRow(level: NotificationLevel, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) RiotColors.Gold.copy(alpha = 0.10f) else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null, // la fila sencera és la zona tàctil
            colors = RadioButtonDefaults.colors(selectedColor = RiotColors.Gold, unselectedColor = RiotColors.TextTertiary),
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(stringResource(level.labelRes()), style = MaterialTheme.typography.titleSmall, color = RiotColors.TextPrimary)
            level.descriptionRes()?.let {
                Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = RiotColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun CategoryRow(category: NotificationCategory, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Icona de Riot quan n'hi ha (la mateixa de la cronologia), amb la de Material com a alternativa.
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            RiotIcon(url = category.iconUrl(), fallback = category.icon(), size = 24.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(category.labelRes()), style = MaterialTheme.typography.titleSmall, color = RiotColors.TextPrimary)
            Text(stringResource(category.descriptionRes()), style = MaterialTheme.typography.bodySmall, color = RiotColors.TextSecondary)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = RiotColors.Gold,
                uncheckedThumbColor = RiotColors.TextSecondary,
                uncheckedTrackColor = RiotColors.Chip,
                uncheckedBorderColor = RiotColors.Divider,
            ),
        )
    }
}

@StringRes
internal fun NotificationLevel.labelRes(): Int = when (this) {
    NotificationLevel.RESULTS -> R.string.notification_level_results
    NotificationLevel.MAJOR -> R.string.notification_level_major
    NotificationLevel.ALL -> R.string.notification_level_all
    NotificationLevel.CUSTOM -> R.string.notification_level_custom
}

@StringRes
private fun NotificationLevel.descriptionRes(): Int? = when (this) {
    NotificationLevel.RESULTS -> R.string.notification_level_results_desc
    NotificationLevel.MAJOR -> R.string.notification_level_major_desc
    NotificationLevel.ALL -> R.string.notification_level_all_desc
    NotificationLevel.CUSTOM -> null
}

@StringRes
private fun NotificationCategory.labelRes(): Int = when (this) {
    NotificationCategory.RESULTS -> R.string.notification_category_results
    NotificationCategory.DRAFT -> R.string.notification_category_draft
    NotificationCategory.HIGHLIGHT_KILLS -> R.string.notification_category_highlight_kills
    NotificationCategory.KILLS -> R.string.notification_category_kills
    NotificationCategory.BARON_ELDER -> R.string.notification_category_baron_elder
    NotificationCategory.DRAGONS -> R.string.notification_category_dragons
    NotificationCategory.STRUCTURES -> R.string.notification_category_structures
    NotificationCategory.EARLY_OBJECTIVES -> R.string.notification_category_early
    NotificationCategory.PAUSES -> R.string.notification_category_pauses
}

@StringRes
private fun NotificationCategory.descriptionRes(): Int = when (this) {
    NotificationCategory.RESULTS -> R.string.notification_category_results_desc
    NotificationCategory.DRAFT -> R.string.notification_category_draft_desc
    NotificationCategory.HIGHLIGHT_KILLS -> R.string.notification_category_highlight_kills_desc
    NotificationCategory.KILLS -> R.string.notification_category_kills_desc
    NotificationCategory.BARON_ELDER -> R.string.notification_category_baron_elder_desc
    NotificationCategory.DRAGONS -> R.string.notification_category_dragons_desc
    NotificationCategory.STRUCTURES -> R.string.notification_category_structures_desc
    NotificationCategory.EARLY_OBJECTIVES -> R.string.notification_category_early_desc
    NotificationCategory.PAUSES -> R.string.notification_category_pauses_desc
}

private fun NotificationCategory.iconUrl(): String? = when (this) {
    NotificationCategory.RESULTS -> RiotIcons.NEXUS
    NotificationCategory.KILLS -> RiotIcons.KILLS
    NotificationCategory.BARON_ELDER -> RiotIcons.BARON
    NotificationCategory.DRAGONS -> RiotIcons.DRAGON
    NotificationCategory.STRUCTURES -> RiotIcons.TOWER
    NotificationCategory.EARLY_OBJECTIVES -> RiotIcons.VOIDGRUB
    NotificationCategory.DRAFT, NotificationCategory.HIGHLIGHT_KILLS, NotificationCategory.PAUSES -> null
}

/** Les mateixes icones de Material que la cronologia (`EventType.icon()`). */
private fun NotificationCategory.icon(): ImageVector = when (this) {
    NotificationCategory.RESULTS -> Icons.Filled.EmojiEvents
    NotificationCategory.DRAFT -> Icons.Filled.Groups
    NotificationCategory.HIGHLIGHT_KILLS -> Icons.Filled.LocalFireDepartment
    NotificationCategory.KILLS -> CrossedSwords
    NotificationCategory.BARON_ELDER -> Icons.Filled.Stars
    NotificationCategory.DRAGONS -> Icons.Filled.Whatshot
    NotificationCategory.STRUCTURES -> Icons.Filled.Castle
    NotificationCategory.EARLY_OBJECTIVES -> Icons.Filled.BugReport
    NotificationCategory.PAUSES -> Icons.Filled.Pause
}
