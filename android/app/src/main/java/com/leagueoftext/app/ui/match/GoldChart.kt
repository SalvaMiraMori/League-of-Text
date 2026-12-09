package com.leagueoftext.app.ui.match

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.sign
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import com.leagueoftext.app.data.goldDiffAt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.leagueoftext.app.ui.Formatters
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.leagueoftext.app.R
import com.leagueoftext.app.data.EventSide
import com.leagueoftext.app.data.GOLD_KILL_TYPES
import com.leagueoftext.app.data.GOLD_MARKER_TYPES
import com.leagueoftext.app.data.GoldMarker
import com.leagueoftext.app.data.GoldPoint
import com.leagueoftext.app.data.goldDiffLabel
import com.leagueoftext.app.ui.theme.RiotColors
import kotlin.math.abs
import kotlin.math.ceil

/** Diferència per sota de la qual es considera que els equips van igualats. */
private const val EVEN_GOLD = 100

/**
 * Gràfic de la diferència d'or entre els dos equips al llarg de la partida. Va just sota la fila
 * «Or» de les estadístiques, al lloc on hi havia la barra blava i vermella: les xifres d'or ja són
 * a la fila, i el gràfic mostra com han evolucionat.
 *
 * La línia del zero és al mig: per sobre, la zona blava (va davant el blau), i per sota, la
 * vermella. Sota l'eix de temps, les marques dels objectius ([markers]): una fila per al blau i
 * una per al vermell, amb la mateixa icona que a la cronologia. Calen almenys 2 punts; amb menys
 * (partits importats, notificacions antigues) no es dibuixa res i es mostra la barra.
 */
@Composable
internal fun GoldDiffChart(
    points: List<GoldPoint>,
    blueName: String,
    redName: String,
    markers: List<GoldMarker>,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onSwipe: (Int) -> Unit = {},
) {
    if (points.size < 2) return
    val last = points.last().diff
    val leader = when {
        abs(last) < EVEN_GOLD -> null
        last > 0 -> blueName
        else -> redName
    }
    // Per a l'accessibilitat: «Diferència d'or: GEN +2.3k» (o «Igualat»).
    val summary = leader?.let { "$it +${goldDiffLabel(last)}" } ?: stringResource(R.string.gold_diff_even)
    val description = "${stringResource(R.string.gold_diff_title)}: $summary"
    Box(modifier.fillMaxWidth().padding(horizontal = horizontalPadding)) {
        GoldCanvas(points, markers, blueName, redName, chartHeight = if (compact) 64.dp else 96.dp, description = description, onSwipe = onSwipe)
    }
}

/** Mides de la zona de l'eix de temps i de les files de marques, sota el gràfic. */
private val AXIS_HEIGHT = 16.dp
private val MARKER_ROW = 18.dp
private val MARKER_ICON = 14.dp

/** Les kills són moltes: icona més petita perquè els objectius (dracs, baró, torres…) destaquin. */
private val KILL_ICON = 10.dp

/**
 * Lliscament sobre el gràfic que canvia de pestanya: més llarg i més ràpid que el de la resta de la
 * pantalla (64 dp i 600 dp/s a `TabSwipe`), perquè recórrer el gràfic amb el dit no ho faci sense voler.
 */
private val SWIPE_DISTANCE = 96.dp
private val SWIPE_VELOCITY = 1_000.dp

/** Distància horitzontal màxima entre el dit i el centre d'una icona perquè compti com a tocada. */
private val MARKER_TOUCH = 14.dp

/**
 * On comença el gràfic dins del Canvas: a sota de la fila de marques del blau, si n'hi ha. Així les
 * icones del blau queden tocant la zona blava (a dalt) i les del vermell, la vermella (a baix).
 */
private fun chartTop(hasMarkers: Boolean): Dp = if (hasMarkers) MARKER_ROW + 4.dp else 0.dp

/** Una marca col·locada al Canvas: centre horitzontal i part de dalt de la icona, en píxels. */
private class MarkerSlot(val marker: GoldMarker, val centerX: Float, val top: Float)

/** Marques tocades i on obrir la bombolla (centre i part de dalt de la icona, en píxels). */
private class MarkerSelection(val markers: List<GoldMarker>, val x: Float, val y: Float)

/**
 * On va cada marca: les del blau en una fila a sobre del gràfic (al costat de la zona blava) i les
 * del vermell en una fila a sota de l'eix de temps (al costat de la vermella) i, en horitzontal,
 * al seu moment de la partida. Es fa servir per dibuixar-les i per saber quina s'ha tocat.
 */
private fun Density.markerSlots(markers: List<GoldMarker>, start: Int, end: Int, width: Float, chartHeight: Dp): List<MarkerSlot> {
    val iconSize = MARKER_ICON.toPx()
    val blueTop = 2.dp.toPx()
    val redTop = (chartTop(true) + chartHeight + AXIS_HEIGHT + 2.dp).toPx()
    return markers
        .filter { it.seconds in start..end }
        .map { marker ->
            val x = (marker.seconds - start).toFloat() / (end - start) * width
            val centerX = x.coerceIn(iconSize / 2, width - iconSize / 2)
            val rowTop = if (marker.side == EventSide.BLUE) blueTop else redTop
            MarkerSlot(marker, centerX, rowTop)
        }
}

/**
 * Marques que hi ha sota el dit: la més propera de la fila tocada i les que s'hi solapen (p. ex.
 * una torre i un inhibidor de la mateixa lectura), perquè la bombolla les mostri totes.
 */
private fun Density.touchedMarkers(slots: List<MarkerSlot>, tap: Offset): MarkerSelection? {
    val row = slots.filter { tap.y >= it.top - 2.dp.toPx() && tap.y < it.top + MARKER_ROW.toPx() }
    val nearest = row.minByOrNull { abs(it.centerX - tap.x) } ?: return null
    if (abs(nearest.centerX - tap.x) > MARKER_TOUCH.toPx()) return null
    val together = row.filter { abs(it.centerX - nearest.centerX) <= MARKER_ICON.toPx() }
    return MarkerSelection(together.map { it.marker }, nearest.centerX, nearest.top)
}

@Composable
private fun GoldCanvas(
    points: List<GoldPoint>,
    markers: List<GoldMarker>,
    blueName: String,
    redName: String,
    chartHeight: Dp,
    description: String,
    onSwipe: (Int) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    // Mateixes icones que a la cronologia (la llista de tipus és fixa: l'ordre de les crides no canvia).
    // Els dracs, amb el símbol del seu element (vegeu markerIcon).
    val painters = (GOLD_MARKER_TYPES.map { it.icon() } + DragonKind.entries.map { it.glyph })
        .distinct()
        .associateWith { rememberVectorPainter(it) }
    // Icones de Riot dels objectius (dracs, baró, torres, inhibidors); mentre no s'han baixat (o si
    // fallen), la icona de Material del color de l'equip.
    // Mida fixa: el painter no es dibuixa fins que la imatge ha arribat, i sense mida Coil l'esperaria.
    val context = LocalContext.current
    val riotPainters = RiotIcons.CHART.distinct().associateWith { url ->
        rememberAsyncImagePainter(
            remember(url) { ImageRequest.Builder(context).data(url).size(RIOT_ICON_PX).build() },
        )
    }
    val labelStyle = TextStyle(fontSize = 10.sp, color = RiotColors.TextTertiary)
    val hasMarkers = markers.isNotEmpty()
    val totalHeight = chartTop(hasMarkers) + chartHeight + AXIS_HEIGHT + if (hasMarkers) MARKER_ROW + 4.dp else 0.dp
    val start = points.first().seconds
    val end = maxOf(points.last().seconds, start + 60)
    var selection by remember { mutableStateOf<MarkerSelection?>(null) }
    /** Posició horitzontal del dit sobre el gràfic (px) mentre el manté a sobre; `null` si no. */
    var scrubX by remember { mutableStateOf<Float?>(null) }
    var width by remember { mutableIntStateOf(0) }
    fun secondsAt(x: Float) = start + ((x / width.coerceAtLeast(1)) * (end - start)).roundToInt()

    Box {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(totalHeight)
                .onSizeChanged { width = it.width }
                .semantics { contentDescription = description }
                .pointerInput(markers, start, end) {
                    // Tocar una icona obre (o tanca) la bombolla amb el que ha passat.
                    detectTapGestures { tap ->
                        val slots = markerSlots(markers, start, end, size.width.toFloat(), chartHeight)
                        val touched = touchedMarkers(slots, tap)
                        selection = if (touched == null || touched.markers == selection?.markers) null else touched
                    }
                }
                .pointerInput(hasMarkers) {
                    // Dit sobre el gràfic: bombolla amb el temps i la diferència d'or en aquell punt,
                    // que segueix el dit i desapareix en aixecar-lo.
                    val slop = viewConfiguration.touchSlop
                    // Un lliscament prou llarg i ràpid, en canvi, canvia de pestanya en aixecar el dit.
                    val swipeDistance = SWIPE_DISTANCE.toPx()
                    val swipeVelocity = SWIPE_VELOCITY.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val top = chartTop(hasMarkers).toPx()
                        if (down.position.y < top || down.position.y > top + chartHeight.toPx()) return@awaitEachGesture
                        selection = null
                        scrubX = down.position.x.coerceIn(0f, size.width.toFloat())
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var total = Offset.Zero
                        var horizontal = false
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                tracker.addPosition(change.uptimeMillis, change.position)
                                if (!change.pressed) {
                                    // Dit aixecat: si ha estat un lliscament llarg i ràpid, canvia de pestanya.
                                    val velocity = tracker.calculateVelocity().x
                                    val far = abs(total.x) > swipeDistance
                                    val fast = abs(velocity) > swipeVelocity && sign(velocity) == sign(total.x)
                                    if (horizontal && far && fast) currentOnSwipe(sign(total.x).toInt())
                                    break
                                }
                                total += change.position - change.previousPosition
                                if (!horizontal) {
                                    // Moviment vertical: és un desplaçament de la pàgina, no del dit pel gràfic.
                                    if (abs(total.y) > slop && abs(total.y) >= abs(total.x)) break
                                    if (abs(total.x) > slop) horizontal = true
                                }
                                // En horitzontal el gest és del gràfic: el lliscament de pestanyes no el veu.
                                if (horizontal) change.consume()
                                scrubX = change.position.x.coerceIn(0f, size.width.toFloat())
                            }
                        } finally {
                            scrubX = null
                        }
                    }
                },
        ) {
            val chartH = chartHeight.toPx()
            val mid = chartH / 2
            val yMax = goldScale(points.maxOf { abs(it.diff) })
            fun x(seconds: Int) = (seconds - start).toFloat() / (end - start) * size.width
            fun y(diff: Int) = mid - diff.toFloat() / yMax * mid

            // Gràfic i eix de temps, a sota de la fila de marques del blau.
            translate(top = chartTop(hasMarkers).toPx()) {
                // Fons: línies a ±la meitat de l'escala i la del zero.
                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                for (level in listOf(yMax / 2, -yMax / 2)) {
                    drawLine(RiotColors.Divider, Offset(0f, y(level)), Offset(size.width, y(level)), 1.dp.toPx(), pathEffect = dash)
                }
                drawLine(RiotColors.TextTertiary.copy(alpha = 0.6f), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())

                // Corba: àrea fins al zero i línia, blaves per sobre del zero i vermelles per sota.
                val line = Path().apply {
                    points.forEachIndexed { index, point ->
                        if (index == 0) moveTo(x(point.seconds), y(point.diff)) else lineTo(x(point.seconds), y(point.diff))
                    }
                }
                val area = Path().apply {
                    moveTo(x(points.first().seconds), mid)
                    points.forEach { point -> lineTo(x(point.seconds), y(point.diff)) }
                    lineTo(x(points.last().seconds), mid)
                    close()
                }
                val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                clipRect(bottom = mid) {
                    drawPath(area, RiotColors.BlueSide.copy(alpha = 0.22f))
                    drawPath(line, RiotColors.BlueSide, style = stroke)
                }
                clipRect(top = mid, bottom = chartH) {
                    drawPath(area, RiotColors.RedSide.copy(alpha = 0.22f))
                    drawPath(line, RiotColors.RedSide, style = stroke)
                }
                val lastPoint = points.last()
                drawCircle(
                    color = if (lastPoint.diff >= 0) RiotColors.BlueSide else RiotColors.RedSide,
                    radius = 3.5.dp.toPx(),
                    center = Offset(x(lastPoint.seconds), y(lastPoint.diff)),
                )

                // Escala: "+3k" a dalt (blau) i a baix (vermell), a l'esquerra.
                val scale = "+${goldDiffLabel(yMax)}"
                drawText(measurer, scale, topLeft = Offset(2.dp.toPx(), 0f), style = labelStyle.copy(color = RiotColors.BlueSide.copy(alpha = 0.7f)))
                val bottomLabel = measurer.measure(scale, labelStyle)
                drawText(bottomLabel, color = RiotColors.RedSide.copy(alpha = 0.7f), topLeft = Offset(2.dp.toPx(), chartH - bottomLabel.size.height))

                // Eix de temps: una marca cada 5 o 10 minuts.
                val stepMinutes = if (end - start <= 20 * 60) 5 else 10
                var minute = ceil(start / 60.0 / stepMinutes).toInt() * stepMinutes
                while (minute * 60 <= end) {
                    val label = measurer.measure(minute.toString(), labelStyle)
                    val left = (x(minute * 60) - label.size.width / 2f).coerceIn(0f, size.width - label.size.width)
                    drawText(label, topLeft = Offset(left, chartH + 2.dp.toPx()))
                    minute += stepMinutes
                }

                // Dit sobre el gràfic: línia vertical i punt a la corba en aquell moment.
                scrubX?.let { fingerX ->
                    val diff = goldDiffAt(points, secondsAt(fingerX)) ?: 0
                    drawLine(RiotColors.TextSecondary, Offset(fingerX, 0f), Offset(fingerX, chartH), 1.dp.toPx())
                    drawCircle(RiotColors.Surface, radius = 5.dp.toPx(), center = Offset(fingerX, y(diff)))
                    drawCircle(goldColor(diff), radius = 3.5.dp.toPx(), center = Offset(fingerX, y(diff)))
                }
            }

            // Objectius: fila del blau a sobre del gràfic i fila del vermell sota l'eix de temps. La marca tocada,
            // amb un fons rodó perquè es vegi a quina correspon la bombolla.
            // Les kills es dibuixen primer i més petites: si coincideixen amb un objectiu, queden a sota.
            val rowCenter = MARKER_ICON.toPx() / 2
            val selected = selection?.markers.orEmpty()
            val slots = markerSlots(markers, start, end, size.width, chartHeight)
                .sortedBy { if (it.marker.type in GOLD_KILL_TYPES) 0 else 1 }
            for (slot in slots) {
                val painter = painters[markerIcon(slot.marker.type, slot.marker.text)] ?: continue
                val color = if (slot.marker.side == EventSide.BLUE) RiotColors.BlueSide else RiotColors.RedSide
                val iconSize = (if (slot.marker.type in GOLD_KILL_TYPES) KILL_ICON else MARKER_ICON).toPx()
                val center = Offset(slot.centerX, slot.top + rowCenter)
                if (slot.marker in selected) {
                    drawCircle(color.copy(alpha = 0.25f), radius = MARKER_ICON.toPx() * 0.75f, center = center)
                }
                val riotPainter = eventIconUrl(slot.marker.type, slot.marker.text)?.let { riotPainters[it] }
                if (riotPainter != null && riotPainter.state is AsyncImagePainter.State.Success) {
                    // En color, amb un cercle suau del color de l'equip al darrere (el de la icona tocada ja hi és).
                    if (slot.marker !in selected) drawCircle(color.copy(alpha = 0.18f), radius = iconSize * 0.62f, center = center)
                    val riotSize = iconSize * 1.15f
                    translate(left = center.x - riotSize / 2, top = center.y - riotSize / 2) {
                        with(riotPainter) { draw(Size(riotSize, riotSize)) }
                    }
                    continue
                }
                translate(left = center.x - iconSize / 2, top = center.y - iconSize / 2) {
                    with(painter) { draw(Size(iconSize, iconSize), colorFilter = ColorFilter.tint(color)) }
                }
            }
        }
        scrubX?.let { fingerX ->
            val seconds = secondsAt(fingerX)
            ScrubPopup(fingerX, seconds, goldDiffAt(points, seconds) ?: 0, blueName, redName)
        }
        selection?.let { current ->
            MarkerPopup(current, points, blueName, redName, onDismiss = { selection = null })
        }
    }
}

/** Blau si va davant el blau, vermell si va davant el vermell, gris si van igualats. */
private fun goldColor(diff: Int) = when {
    abs(diff) < EVEN_GOLD -> RiotColors.TextSecondary
    diff > 0 -> RiotColors.BlueSide
    else -> RiotColors.RedSide
}

/** Qui va davant i per quant («GEN +2.3k»), del color de l'equip, o «Igualat». */
@Composable
private fun GoldLeaderText(diff: Int, blueName: String, redName: String) {
    val text = when {
        abs(diff) < EVEN_GOLD -> stringResource(R.string.gold_diff_even)
        diff > 0 -> "$blueName +${goldDiffLabel(diff)}"
        else -> "$redName +${goldDiffLabel(diff)}"
    }
    Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = goldColor(diff))
}

/**
 * Posició d'una bombolla: centrada en horitzontal a [x] i just a sobre de [y] (coordenades dins
 * del gràfic, en px), sense sortir de la pantalla.
 */
private class AbovePosition(private val x: Float, private val y: Float, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val left = anchorBounds.left + x.roundToInt() - popupContentSize.width / 2
        val top = anchorBounds.top + y.roundToInt() - popupContentSize.height - gap
        return IntOffset(
            left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)),
            top.coerceAtLeast(0),
        )
    }
}

/** Fons comú de les bombolles del gràfic. */
private fun Modifier.bubble(): Modifier = this
    .shadow(6.dp, RoundedCornerShape(10.dp))
    .clip(RoundedCornerShape(10.dp))
    .background(RiotColors.SurfaceHigh)
    .border(1.dp, RiotColors.Divider, RoundedCornerShape(10.dp))

/**
 * Bombolla mentre el dit és sobre el gràfic: el temps de partida i la diferència d'or en aquell
 * punt. Va a sobre del gràfic (no sota el dit) i no agafa el focus, perquè el gest continuï.
 */
@Composable
private fun ScrubPopup(x: Float, seconds: Int, diff: Int, blueName: String, redName: String) {
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    Popup(popupPositionProvider = AbovePosition(x, 0f, gap), properties = PopupProperties(focusable = false)) {
        Row(
            modifier = Modifier.bubble().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                Formatters.clock(seconds),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = RiotColors.TextSecondary,
            )
            Spacer(Modifier.width(8.dp))
            GoldLeaderText(diff, blueName, redName)
        }
    }
}

/**
 * Bombolla sobre la icona tocada: una línia per esdeveniment amb el minut, el text de la
 * notificació i, a sota, la diferència d'or en aquell moment («GEN +2.3k»). Es col·loca centrada sobre la
 * icona sense sortir de la pantalla, i es tanca tocant fora o la mateixa icona.
 */
@Composable
private fun MarkerPopup(
    selection: MarkerSelection,
    points: List<GoldPoint>,
    blueName: String,
    redName: String,
    onDismiss: () -> Unit,
) {
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    val position = remember(selection) { AbovePosition(selection.x, selection.y, gap) }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        // IntrinsicSize.Max: la bombolla fa l'amplada de la línia més llarga (fins a 260 dp), i
        // la diferència d'or es pot centrar respecte a tota la bombolla.
        Column(
            modifier = Modifier
                .widthIn(max = 260.dp)
                .width(IntrinsicSize.Max)
                .bubble()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Els esdeveniments del mateix moment comparteixen la diferència d'or: surt un sol cop,
            // centrada, sota el grup.
            for ((seconds, group) in selection.markers.groupBy { it.seconds }.toSortedMap()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    for (marker in group) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            Text(
                                Formatters.clock(marker.seconds),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = RiotColors.TextSecondary,
                                modifier = Modifier.padding(top = 1.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                marker.text.ifBlank { marker.type.name.lowercase() },
                                style = MaterialTheme.typography.bodySmall,
                                color = RiotColors.TextPrimary,
                            )
                        }
                    }
                    goldDiffAt(points, seconds)?.let { diff ->
                        Spacer(Modifier.height(4.dp))
                        GoldLeaderText(diff, blueName, redName)
                    }
                }
            }
        }
    }
}

/** Escala vertical del gràfic: la diferència màxima arrodonida cap amunt (mínim 1.000 d'or). */
internal fun goldScale(maxDiff: Int): Int {
    val step = when {
        maxDiff <= 5_000 -> 1_000
        maxDiff <= 10_000 -> 2_000
        else -> 5_000
    }
    return maxOf(1_000, ceil(maxDiff.toDouble() / step).toInt() * step)
}

/** Mida (px) a què es baixen les icones de Riot dels objectius per al gràfic. */
private const val RIOT_ICON_PX = 96
