package com.leagueoftext.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/** Distància mínima que cal lliscar el dit perquè canviï la pestanya. */
private val SwipeDistance = 64.dp

/** Velocitat (per segon) a partir de la qual un lliscament ràpid i curt també canvia la pestanya. */
private val FlingVelocity = 600.dp

/** D'on entra el contingut de la pestanya nova, en fracció de l'amplada. */
private const val EnterShift = 0.25f

/**
 * Canvi de pestanya lliscant el dit en horitzontal (com a Riot Mobile).
 *
 * - [gestures] va al contenidor que ha de reconèixer el gest (la llista sencera). Els elements
 *   que ja es desplacen en horitzontal (p. ex. la fila de lligues) tenen preferència.
 * - [content] va a cada element que canvia amb la pestanya: segueix el dit mentre es llisca i,
 *   en canviar de pestanya, el contingut nou entra pel costat que toca.
 *
 * Lliscar cap a l'esquerra porta a la pestanya següent; cap a la dreta, a l'anterior.
 */
@Stable
class TabSwipe internal constructor(private val scope: CoroutineScope) {

    /** Desplaçament del contingut, en fracció de l'amplada (-1..1). */
    private val offset = Animatable(0f)

    internal var selected = 0
    internal var count = 0
    internal var onSelect: (Int) -> Unit = {}

    /** Pestanya demanada per l'usuari (tocant-la o lliscant), per animar només aquests canvis. */
    internal var requested: Int? = null

    val content: Modifier = Modifier.graphicsLayer {
        val shift = offset.value
        translationX = shift * size.width
        alpha = 1f - min(abs(shift) * 1.5f, 0.6f)
    }

    val gestures: Modifier = Modifier.pointerInput(Unit) {
        val distance = SwipeDistance.toPx()
        val flingVelocity = FlingVelocity.toPx()
        val tracker = VelocityTracker()
        var drag = 0f
        detectHorizontalDragGestures(
            onDragStart = {
                drag = 0f
                tracker.resetTracking()
            },
            onDragCancel = { settleBack() },
            onDragEnd = {
                val velocity = tracker.calculateVelocity().x
                val target = targetFor(drag)
                val far = abs(drag) > distance
                val fling = abs(velocity) > flingVelocity && sign(velocity) == sign(drag)
                if (target != null && (far || fling)) select(target) else settleBack()
            },
        ) { change, amount ->
            change.consume()
            tracker.addPosition(change.uptimeMillis, change.position)
            drag += amount
            // Si no hi ha pestanya en aquella direcció, el contingut gairebé no es mou.
            val resistance = if (targetFor(drag) != null) 0.5f else 0.12f
            val width = size.width.toFloat().coerceAtLeast(1f)
            scope.launch { offset.snapTo(drag * resistance / width) }
        }
    }

    /** Canvia a la pestanya [index] amb l'animació de lliscament. */
    fun select(index: Int) {
        if (index == selected) return settleBack()
        requested = index
        onSelect(index)
    }

    private fun targetFor(drag: Float): Int? {
        if (drag == 0f) return null
        val target = if (drag < 0) selected + 1 else selected - 1
        return target.takeIf { it in 0 until count }
    }

    private fun settleBack() {
        scope.launch { offset.animateTo(0f, spring()) }
    }

    internal suspend fun slideIn(direction: Int) {
        offset.snapTo(direction * EnterShift)
        offset.animateTo(0f, tween(durationMillis = 240, easing = FastOutSlowInEasing))
    }
}

@Composable
fun rememberTabSwipe(selected: Int, count: Int, onSelect: (Int) -> Unit): TabSwipe {
    val scope = rememberCoroutineScope()
    val swipe = remember { TabSwipe(scope) }
    SideEffect {
        swipe.selected = selected
        swipe.count = count
        swipe.onSelect = onSelect
    }
    val previous = remember { intArrayOf(selected) }
    LaunchedEffect(selected) {
        val from = previous[0]
        previous[0] = selected
        // Els canvis automàtics (la pestanya per defecte en carregar) no s'animen.
        if (swipe.requested == selected && from != selected) {
            swipe.requested = null
            swipe.slideIn((selected - from).sign)
        }
    }
    return swipe
}
