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
 * Competicions, de només lectura (les calcula el backend):
 *
 * * `Competitions/{id}`: dades, fases i classificació de cada fase.
 * * `Competitions/{id}/Teams/{teamId}`: estadístiques de cada equip i dels seus jugadors.
 * * Els partits d'una competició són els `Matches` amb `competitionId` (sense `orderBy`, perquè
 *   no calgui cap índex compost: s'ordenen aquí).
 */
class CompetitionRepository(private val db: FirebaseFirestore, scope: CoroutineScope) {

    private val competitions = db.collection(COMPETITIONS)

    /** Totes les competicions (una sola escolta compartida per les pantalles). */
    val all: StateFlow<Feed<List<Competition>>> = competitions.observe()
        .map { snapshot ->
            Feed(snapshot.documents.mapNotNull { doc -> doc.data?.let { CompetitionParsers.competition(doc.id, it) } })
        }
        .retryWhen { cause, attempt ->
            Log.w(TAG, "Error del listener de competicions (intent $attempt)", cause)
            emit(Feed(emptyList(), error = cause))
            delay(1_000L shl attempt.coerceAtMost(5).toInt())
            true
        }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), Feed(emptyList(), loading = true))

    fun competition(id: String): Flow<Competition?> =
        competitions.document(id).observe()
            .map { doc -> doc.data?.let { CompetitionParsers.competition(doc.id, it) } }
            .catch { error ->
                Log.w(TAG, "Error llegint la competició $id", error)
                emit(null)
            }
            .flowOn(Dispatchers.Default)

    /** Estadístiques de tots els equips de la competició. */
    fun teams(id: String): Flow<List<TeamCompetitionStats>> =
        competitions.document(id).collection(TEAMS).observe()
            .map { snapshot -> snapshot.documents.mapNotNull { doc -> doc.data?.let(CompetitionParsers::teamStats) } }
            .catch { error ->
                Log.w(TAG, "Error llegint els equips de $id", error)
                emit(emptyList())
            }
            .flowOn(Dispatchers.Default)

    fun team(id: String, teamId: String): Flow<TeamCompetitionStats?> =
        competitions.document(id).collection(TEAMS).document(teamId).observe()
            .map { doc -> doc.data?.let(CompetitionParsers::teamStats) }
            .catch { error ->
                Log.w(TAG, "Error llegint l'equip $teamId de $id", error)
                emit(null)
            }
            .flowOn(Dispatchers.Default)

    /** Partits de la competició, per ordre cronològic. */
    fun matches(id: String): Flow<List<Match>> =
        matchesQuery(id).observe()
            .map { snapshot -> snapshot.documents.mapNotNull { FirestoreParsers.match(it) }.sortedBy { it.startTime } }
            .catch { error ->
                Log.w(TAG, "Error llegint els partits de $id", error)
                emit(emptyList())
            }
            .flowOn(Dispatchers.Default)

    /** Estirar per refrescar a la llista de competicions. */
    suspend fun refreshAll() = fetchFromServer({ competitions.get(Source.SERVER).await() })

    /** Estirar per refrescar dins d'una competició. */
    suspend fun refresh(id: String) = fetchFromServer(
        { competitions.document(id).get(Source.SERVER).await() },
        { competitions.document(id).collection(TEAMS).get(Source.SERVER).await() },
        { matchesQuery(id).get(Source.SERVER).await() },
    )

    private fun matchesQuery(id: String) = db.collection(MATCHES).whereEqualTo(COMPETITION_ID, id)

    private suspend fun fetchFromServer(vararg requests: suspend () -> Any?) {
        try {
            withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                coroutineScope { requests.map { request -> async { request() } }.awaitAll() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Error refrescant les competicions", e)
        }
    }

    private companion object {
        const val TAG = "CompetitionRepository"
        const val COMPETITIONS = "Competitions"
        const val TEAMS = "Teams"
        const val MATCHES = "Matches"
        const val COMPETITION_ID = "competitionId"
        const val REFRESH_TIMEOUT_MS = 10_000L
    }
}
