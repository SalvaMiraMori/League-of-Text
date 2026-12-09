package com.leagueoftext.app.ui.match

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.leagueoftext.app.ui.theme.RiotColors
import kotlinx.coroutines.delay

/** Temps que la bombolla del nom es queda oberta si no es toca res. */
private const val NAME_POPUP_MILLIS = 2500L

/**
 * Bombolla de nom oberta ara mateix (només n'hi pot haver una): la clau de la [NamedIcon] que la
 * mostra. En tocar una altra icona, la clau canvia i la bombolla anterior es tanca sola.
 */
private object OpenNamePopup {
    var key by mutableStateOf<Any?>(null)

    /** Última bombolla tancada tocant fora i quan (per no tornar-la a obrir amb el mateix toc). */
    var dismissedKey: Any? = null
    var dismissedAt = 0L
}

/** Un toc fora que tanca la bombolla i acaba sobre la mateixa icona arriba en aquest temps. */
private const val SAME_TAP_MILLIS = 400L

/**
 * Icona que, en tocar-la, mostra una bombolla amb el seu nom ([name]) just a sobre, de l'estil de
 * les del gràfic d'or. Serveix per a les icones sense etiqueta (estadístiques dels equips i dels
 * jugadors, objectes). Només hi ha una bombolla oberta alhora: tocant una altra icona, es tanca
 * l'anterior i s'obre la nova amb el mateix toc. Es tanca també tocant fora, tornant a tocar la
 * icona o al cap d'uns segons.
 *
 * La bombolla no és `focusable`: així el toc fora no es queda a la bombolla (abans, el primer toc
 * només la tancava i calia tornar a tocar la icona nova). Quan el toc que la tanca és sobre la
 * mateixa icona, no es torna a obrir ([SAME_TAP_MILLIS]).
 */
@Composable
internal fun NamedIcon(name: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val key = remember { Any() }
    val shown = OpenNamePopup.key === key
    // Si la icona desapareix amb la bombolla oberta, es tanca.
    DisposableEffect(key) {
        onDispose { if (OpenNamePopup.key === key) OpenNamePopup.key = null }
    }
    Box(
        modifier = modifier.clickable(
            enabled = name.isNotBlank(),
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            role = Role.Button,
            onClickLabel = name,
        ) {
            val justDismissed = OpenNamePopup.dismissedKey === key &&
                SystemClock.uptimeMillis() - OpenNamePopup.dismissedAt < SAME_TAP_MILLIS
            OpenNamePopup.key = if (shown || justDismissed) null else key
        },
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (shown) {
            LaunchedEffect(Unit) {
                delay(NAME_POPUP_MILLIS)
                if (OpenNamePopup.key === key) OpenNamePopup.key = null
            }
            val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
            Popup(
                popupPositionProvider = remember(gap) { AboveAnchor(gap) },
                onDismissRequest = {
                    if (OpenNamePopup.key === key) {
                        OpenNamePopup.key = null
                        OpenNamePopup.dismissedKey = key
                        OpenNamePopup.dismissedAt = SystemClock.uptimeMillis()
                    }
                },
                properties = PopupProperties(focusable = false, dismissOnClickOutside = true),
            ) {
                Text(
                    name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = RiotColors.TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .widthIn(max = 220.dp)
                        .shadow(6.dp, RoundedCornerShape(10.dp))
                        .clip(RoundedCornerShape(10.dp))
                        .background(RiotColors.SurfaceHigh)
                        .border(1.dp, RiotColors.Divider, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * Bombolla centrada sobre la icona i separada [gap] px; si no hi cap a sobre, va a sota. Mai surt
 * de la pantalla pels costats.
 */
private class AboveAnchor(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val left = anchorBounds.center.x - popupContentSize.width / 2
        val above = anchorBounds.top - popupContentSize.height - gap
        val top = if (above >= 0) above else anchorBounds.bottom + gap
        return IntOffset(left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)), top)
    }
}
