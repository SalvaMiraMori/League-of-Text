package com.leagueoftext.app.data

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Equips (pestanya «Equips»), de només lectura (els calcula el backend):
 *
 * * `Teams/{teamId}`: dades, colors, regió, balanç, plantilla i competicions de cada equip.
 * * Els partits d'un equip són els `Matches` amb `teamIds` que el contenen (`array-contains`, sense
 *   `orderBy`, perquè no calgui cap índex compost: s'ordenen aquí).
 */
class TeamRepository(private val db: FirebaseFirestore, scope: CoroutineScope) {

    private val teams = db.collection(TEAMS)

    /** Tots els equips (una sola escolta compartida per la pestanya Equips i Seguint). */
    val all: StateFlow<Feed<List<TeamProfile>>> = teams.observe()
        .map { snapshot -> Feed(snapshot.documents.mapNotNull { doc -> doc.data?.let { TeamParsers.profile(doc.id, it) } }) }
        .retryWhen { cause, attempt ->
            Log.w(TAG, "Error del listener d'equips (intent $attempt)", cause)
            emit(Feed(emptyList(), error = cause))
            delay(1_000L shl attempt.coerceAtMost(5).toInt())
            true
        }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), Feed(emptyList(), loading = true))

    fun team(id: String): Flow<TeamProfile?> =
        teams.document(id).observe()
            .map { doc -> doc.data?.let { TeamParsers.profile(doc.id, it) } }
            .catch { error ->
                Log.w(TAG, "Error llegint l'equip $id", error)
                emit(null)
            }
            .flowOn(Dispatchers.Default)

    /**
     * Tots els partits de l'equip (jugats, en directe i pendents), per ordre cronològic. [ids]: l'id
     * de l'equip i els seus àlies ([TeamProfile.ids]).
     */
    fun matches(ids: List<String>): Flow<List<Match>> =
        matchesQuery(ids).observe()
            .map { snapshot -> snapshot.documents.mapNotNull { FirestoreParsers.match(it) }.sortedBy { it.startTime } }
            .catch { error ->
                Log.w(TAG, "Error llegint els partits de l'equip $ids", error)
                emit(emptyList())
            }
            .flowOn(Dispatchers.Default)

    /** Estirar per refrescar a la llista d'equips. */
    suspend fun refreshAll() = fetchFromServer({ teams.get(Source.SERVER).await() })

    /** Estirar per refrescar a la pàgina d'un equip. */
    suspend fun refresh(ids: List<String>) = fetchFromServer(
        { teams.document(ids.first()).get(Source.SERVER).await() },
        { matchesQuery(ids).get(Source.SERVER).await() },
    )

    /** `array-contains` amb un sol id; `array-contains-any` (com a molt 30) amb els àlies. */
    private fun matchesQuery(ids: List<String>) =
        if (ids.size == 1) db.collection(MATCHES).whereArrayContains(TEAM_IDS, ids.first())
        else db.collection(MATCHES).whereArrayContainsAny(TEAM_IDS, ids.take(MAX_IDS))

    private suspend fun fetchFromServer(vararg requests: suspend () -> Any?) {
        try {
            withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                coroutineScope { requests.map { request -> async { request() } }.awaitAll() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Error refrescant els equips", e)
        }
    }

    private companion object {
        const val TAG = "TeamRepository"
        const val TEAMS = "Teams"
        const val MATCHES = "Matches"
        const val TEAM_IDS = "teamIds"
        const val REFRESH_TIMEOUT_MS = 10_000L
        /** Límit de valors d'`array-contains-any`. */
        const val MAX_IDS = 30
    }
}
