package com.leagueoftext.app.ui.match

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import coil.compose.AsyncImage
import com.leagueoftext.app.data.EventType
import com.leagueoftext.app.data.dragonKindFromText
import com.leagueoftext.app.ui.theme.RiotColors

/**
 * Icones de Riot, del mirall dels fitxers del client de CommunityDragon (Data Dragon no en té):
 * les dels objectius, del minimapa del joc, i la de les kills, de l'historial de partides del
 * client. L'or i el CS fan servir icones pròpies (vectorials): les de Riot de l'historial
 * (`icon_gold.png`, 1,3 KiB, i `icon_minions.png`, 2 KiB) són massa petites i es veurien
 * borroses ampliades. Les que no tenen equivalent (plaques, nivell, visió…) continuen amb les de
 * Material. Totes les pròpies van amb el daurat de les icones del client ([RiotColors.IconGold]).
 */
internal object RiotIcons {
    private const val BASE = "https://raw.communitydragon.org/latest/game/assets/ux/minimap/icons"
    private const val MATCH_HISTORY = "https://raw.communitydragon.org/latest/plugins/rcp-fe-lol-match-history/global/default"

    fun url(name: String) = "$BASE/$name.png"

    /** Espases creuades de les kills (historial de partides). */
    val KILLS = "$MATCH_HISTORY/kills.png"

    /**
     * Part de la mida de la icona que ocupa la imatge. Les del minimapa ja porten marge transparent
     * al voltant; la de les kills no, i a la mateixa mida es veia més gran que el baró, l'Elder o
     * les torres: es redueix perquè quedi igual.
     */
    fun scale(url: String?): Float = if (url == KILLS) KILLS_SCALE else 1f

    private const val KILLS_SCALE = 0.72f

    val DRAGON = url("dragon")
    val BARON = url("baron")
    val VOIDGRUB = url("grub")
    val HERALD = url("riftherald")
    val TOWER = url("tower")
    val INHIBITOR = url("inhibitor")
    val NEXUS = url("nexus")

    /**
     * Cranc del riu: no és a la carpeta del minimapa. És la icona rodona del personatge
     * (`characters/sru_crab/hud`), que al mapa queda com les altres.
     */
    const val SCUTTLER = "https://raw.communitydragon.org/latest/game/assets/characters/sru_crab/hud/crab_circle_0.png"

    /** Totes les icones d'objectius que poden sortir al gràfic d'or (vegeu [eventIconUrl]). */
    val CHART: List<String> get() = DragonKind.entries.map { it.iconUrl } + listOf(BARON, TOWER, INHIBITOR)
}

/**
 * Icona de Riot d'una notificació, o `null` si no en té (primera sang, pauses, draft…): les kills, el drac del seu
 * element (del text) per als dracs, el punt d'ànima i l'ànima; l'Elder, el baró, les larves, el
 * herald, la torre, l'inhibidor i, al final de la partida, el nexe.
 */
internal fun eventIconUrl(type: EventType, text: String): String? = when (type) {
    EventType.DRAGON, EventType.SOUL, EventType.SOUL_POINT ->
        DragonKind.from(dragonKindFromText(text)).takeIf { it != DragonKind.UNKNOWN }?.iconUrl
    EventType.ELDER -> DragonKind.ELDER.iconUrl
    EventType.KILL -> RiotIcons.KILLS
    EventType.BARON, EventType.BARON_POWER_PLAY -> RiotIcons.BARON
    EventType.VOIDGRUBS -> RiotIcons.VOIDGRUB
    EventType.HERALD -> RiotIcons.HERALD
    EventType.TOWER, EventType.FIRST_TOWER -> RiotIcons.TOWER
    EventType.INHIBITOR -> RiotIcons.INHIBITOR
    EventType.GAME_END -> RiotIcons.NEXUS
    else -> null
}

/**
 * Icona de Riot ([url]) carregada amb Coil. Mentre no ha arribat, si falla (p. ex. sense xarxa la
 * primera vegada) o si no n'hi ha ([url] `null`), es mostra [fallback]: la icona de Material de
 * sempre, del color [tint].
 */
@Composable
internal fun RiotIcon(
    url: String?,
    fallback: @Composable () -> Unit,
    size: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (!loaded) fallback()
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                onSuccess = { loaded = true },
                onError = { loaded = false },
                // Centrada i reduïda si la imatge no porta marge (vegeu RiotIcons.scale).
                modifier = Modifier.size(size * RiotIcons.scale(url)),
            )
        }
    }
}

/** [RiotIcon] amb una icona de Material d'un sol color com a alternativa. */
@Composable
internal fun RiotIcon(
    url: String?,
    fallback: ImageVector,
    size: Dp,
    modifier: Modifier = Modifier,
    tint: Color = RiotColors.IconGold,
    contentDescription: String? = null,
) {
    RiotIcon(
        url = url,
        fallback = { Icon(fallback, contentDescription = null, tint = tint, modifier = Modifier.fillMaxSize()) },
        size = size,
        modifier = modifier,
        contentDescription = contentDescription,
    )
}

/**
 * Espases creuades, la icona de les kills (com la del marcador del client de LoL). Pròpia, per al
 * gràfic d'or (s'hi pinta del color de l'equip) i per quan la de Riot ([RiotIcons.KILLS]) no arriba.
 * Cada peça és un camí a part perquè les dues espases no es buidin on es creuen.
 */
internal val CrossedSwords: ImageVector by lazy {
    ImageVector.Builder("CrossedSwords", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) { moveTo(6.81f, 15.64f); lineTo(17.55f, 4.89f); lineTo(19.89f, 4.11f); lineTo(19.11f, 6.45f); lineTo(8.36f, 17.19f); close() }
        path(fill = SolidColor(Color.Black)) { moveTo(4.26f, 14.93f); lineTo(5.18f, 14.01f); lineTo(9.99f, 18.82f); lineTo(9.07f, 19.74f); close() }
        path(fill = SolidColor(Color.Black)) { moveTo(3.77f, 19.1f); lineTo(6.1f, 16.77f); lineTo(7.23f, 17.9f); lineTo(4.9f, 20.23f); close() }
        path(fill = SolidColor(Color.Black)) { moveTo(2.21f, 19.81f); lineTo(3.34f, 18.68f); lineTo(5.32f, 20.66f); lineTo(4.19f, 21.79f); close() }
        path(fill = SolidColor(Color.Black)) { moveTo(17.19f, 15.64f); lineTo(6.45f, 4.89f); lineTo(4.11f, 4.11f); lineTo(4.89f, 6.45f); lineTo(15.64f, 17.19f); close() }
        path(fill = SolidColor(Color.Black)) { moveTo(19.74f, 14.93f); lineTo(18.82f, 14.01f); lineTo(14.01f, 18.82f); lineTo(14.93f, 19.74f); close() }
        path(fill = SolidColor(Color.Black)) { moveTo(20.23f, 19.1f); lineTo(17.9f, 16.77f); lineTo(16.77f, 17.9f); lineTo(19.1f, 20.23f); close() }
        path(fill = SolidColor(Color.Black)) { moveTo(21.79f, 19.81f); lineTo(20.66f, 18.68f); lineTo(18.68f, 20.66f); lineTo(19.81f, 21.79f); close() }
    }.build()
}
