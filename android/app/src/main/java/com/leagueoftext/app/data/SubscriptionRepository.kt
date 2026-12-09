package com.leagueoftext.app.data

import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Partits, equips i competicions que segueix l'usuari.
 *
 * * Es desen al dispositiu, de manera que es poden seguir sense iniciar sessió.
 * * Cada partit, equip i competició és un *topic* de FCM: seguir-lo vol dir subscriure-s'hi. El
 *   partit fa servir el seu id; l'equip, `team-<id>`; la competició, `competition-<id>`. El backend
 *   envia cada avís un sol cop a tots tres (condició de FCM), de manera que si se segueix un partit i
 *   també un dels equips no arriba dues vegades (vegeu `backend/src/leagueoftext/messaging.py`).
 * * Amb la sessió iniciada, cada llista es sincronitza a `Users/{uid}` (`subscribedMatches`,
 *   `subscribedTeams` i `subscribedCompetitions`) amb `arrayUnion` / `arrayRemove`.
 */
class SubscriptionRepository(
    private val prefs: SharedPreferences,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val scope: CoroutineScope,
) {
    private val messaging: FirebaseMessaging get() = FirebaseMessaging.getInstance()

    /** Una llista de coses seguides (partits, equips o competicions) i com es tradueixen a *topics*. */
    private inner class Followed(
        private val prefsKey: String,
        val field: String,
        private val topicOf: (String) -> String,
    ) {
        val ids = MutableStateFlow(prefs.getStringSet(prefsKey, null)?.toSet() ?: emptySet())

        fun toggle(id: String) = if (id in ids.value) unsubscribe(id) else subscribe(id)

        fun subscribe(id: String) {
            store { it + id }
            scope.launch {
                runCatching { messaging.subscribeToTopic(topicOf(id)).await() }
                    .onFailure { Log.w(TAG, "No s'ha pogut subscriure a ${topicOf(id)}", it) }
                syncRemote(id, add = true)
            }
        }

        fun unsubscribe(id: String) {
            store { it - id }
            scope.launch {
                runCatching { messaging.unsubscribeFromTopic(topicOf(id)).await() }
                    .onFailure { Log.w(TAG, "No s'ha pogut donar de baixa de ${topicOf(id)}", it) }
                syncRemote(id, add = false)
            }
        }

        /** Uneix la llista local amb la del compte (document ja llegit) i hi afegeix el que hi falta. */
        suspend fun merge(uid: String, doc: DocumentSnapshot) {
            val remote = (doc.get(field) as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet()
            val merged = remote + ids.value
            store { merged }
            (merged - remote).takeIf { it.isNotEmpty() }?.let { missing ->
                db.collection(USERS).document(uid)
                    .set(
                        mapOf(field to FieldValue.arrayUnion(*missing.toTypedArray()), UPDATED to FieldValue.serverTimestamp()),
                        SetOptions.merge(),
                    ).await()
            }
        }

        fun resubscribe() {
            val current = ids.value
            scope.launch {
                current.forEach { id ->
                    runCatching { messaging.subscribeToTopic(topicOf(id)).await() }
                        .onFailure { Log.w(TAG, "No s'ha pogut subscriure a ${topicOf(id)}", it) }
                }
            }
        }

        private suspend fun syncRemote(id: String, add: Boolean) {
            val uid = auth.currentUser?.uid ?: return
            val change = if (add) FieldValue.arrayUnion(id) else FieldValue.arrayRemove(id)
            runCatching {
                db.collection(USERS).document(uid)
                    .set(mapOf(field to change, UPDATED to FieldValue.serverTimestamp()), SetOptions.merge())
                    .await()
            }.onFailure { Log.w(TAG, "No s'ha pogut desar la subscripció al compte", it) }
        }

        private fun store(transform: (Set<String>) -> Set<String>) {
            ids.update(transform)
            prefs.edit { putStringSet(prefsKey, HashSet(ids.value)) }
        }
    }

    private val matches = Followed(KEY_MATCHES, FIELD_MATCHES) { it }
    private val teamList = Followed(KEY_TEAMS, FIELD_TEAMS) { teamTopic(it) }
    private val competitionList = Followed(KEY_COMPETITIONS, FIELD_COMPETITIONS) { competitionTopic(it) }
    private val all = listOf(matches, teamList, competitionList)

    /** Partits seguits. */
    val subscriptions: StateFlow<Set<String>> = matches.ids.asStateFlow()

    /** Equips seguits (ids de l'equip). */
    val teams: StateFlow<Set<String>> = teamList.ids.asStateFlow()

    /** Competicions seguides (ids de la competició, p. ex. `worlds-2026`). */
    val competitions: StateFlow<Set<String>> = competitionList.ids.asStateFlow()

    fun isSubscribed(matchId: String): Boolean = matchId in subscriptions.value

    fun toggle(matchId: String) = matches.toggle(matchId)

    fun subscribe(matchId: String) = matches.subscribe(matchId)

    fun unsubscribe(matchId: String) = matches.unsubscribe(matchId)

    fun toggleTeam(teamId: String) = teamList.toggle(teamId)

    fun toggleCompetition(competitionId: String) = competitionList.toggle(competitionId)

    /** En iniciar sessió: uneix les llistes locals amb les del compte i les deixa iguals. */
    fun onSignedIn() {
        val uid = auth.currentUser?.uid ?: return
        scope.launch {
            runCatching {
                val doc = db.collection(USERS).document(uid).get().await()
                all.forEach { it.merge(uid, doc) }
                resubscribeAll()
            }.onFailure { Log.w(TAG, "No s'han pogut sincronitzar les subscripcions", it) }
        }
    }

    /** Torna a subscriure tots els topics (p. ex. quan FCM genera un token nou). */
    fun resubscribeAll() = all.forEach { it.resubscribe() }

    companion object {
        private const val TAG = "Subscriptions"
        private const val KEY_MATCHES = "subscribed_matches"
        private const val KEY_TEAMS = "subscribed_teams"
        private const val KEY_COMPETITIONS = "subscribed_competitions"
        private const val USERS = "Users"
        private const val FIELD_MATCHES = "subscribedMatches"
        private const val FIELD_TEAMS = "subscribedTeams"
        private const val FIELD_COMPETITIONS = "subscribedCompetitions"
        private const val UPDATED = "updatedAt"

        /** Caràcters que FCM no admet en un *topic* (el backend fa el mateix canvi). */
        private val TOPIC_CHARS = Regex("[^a-zA-Z0-9\\-_.~%]")

        fun teamTopic(teamId: String): String = "team-" + teamId.replace(TOPIC_CHARS, "_")

        fun competitionTopic(competitionId: String): String = "competition-" + competitionId.replace(TOPIC_CHARS, "_")
    }
}
