package com.intercom.app.webrtc

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Firestore signaling structure:
 *
 * groups/{groupId}/
 *   members/{userId}  → { name, isMuted, joinedAt }
 *   calls/{smallerId}_{largerId}/
 *     offer           → { sdp, type }
 *     answer          → { sdp, type }
 *     callerCandidates/{id} → ICE candidate
 *     calleeCandidates/{id} → ICE candidate
 */
class SignalingClient(
    private val groupId: String,
    val userId: String
) {
    private val db = FirebaseFirestore.getInstance()
    private val groupRef get() = db.collection("groups").document(groupId)
    private val listeners = mutableListOf<ListenerRegistration>()

    // Canonical call doc — smaller userId always first for consistency
    fun callDocId(otherUserId: String) =
        if (userId < otherUserId) "${userId}_${otherUserId}"
        else "${otherUserId}_${userId}"

    fun isCaller(otherUserId: String) = userId < otherUserId

    private fun callRef(otherUserId: String) =
        groupRef.collection("calls").document(callDocId(otherUserId))

    // ── Offer ─────────────────────────────────────────────────────────────

    suspend fun sendOffer(otherUserId: String, sdp: String) {
        callRef(otherUserId)
            .set(mapOf("offer" to mapOf("sdp" to sdp, "type" to "offer")))
            .await()
    }

    fun listenForOffer(otherUserId: String): Flow<String> = callbackFlow {
        val reg = callRef(otherUserId).addSnapshotListener { snap, _ ->
            val sdp = (snap?.get("offer") as? Map<*, *>)?.get("sdp") as? String
            if (sdp != null) trySend(sdp)
        }
        listeners.add(reg)
        awaitClose { reg.remove() }
    }

    // ── Answer ────────────────────────────────────────────────────────────

    suspend fun sendAnswer(otherUserId: String, sdp: String) {
        callRef(otherUserId)
            .update(mapOf("answer" to mapOf("sdp" to sdp, "type" to "answer")))
            .await()
    }

    fun listenForAnswer(otherUserId: String): Flow<String> = callbackFlow {
        val reg = callRef(otherUserId).addSnapshotListener { snap, _ ->
            val sdp = (snap?.get("answer") as? Map<*, *>)?.get("sdp") as? String
            if (sdp != null) trySend(sdp)
        }
        listeners.add(reg)
        awaitClose { reg.remove() }
    }

    // ── ICE Candidates ────────────────────────────────────────────────────

    suspend fun sendIceCandidate(otherUserId: String, candidate: Map<String, Any?>) {
        val collection = if (isCaller(otherUserId)) "callerCandidates" else "calleeCandidates"
        callRef(otherUserId).collection(collection).add(candidate).await()
    }

    fun listenForIceCandidates(otherUserId: String): Flow<Map<String, Any?>> = callbackFlow {
        // Each side listens to the OTHER side's candidates
        val collection = if (isCaller(otherUserId)) "calleeCandidates" else "callerCandidates"
        val reg = callRef(otherUserId).collection(collection)
            .addSnapshotListener { snap, _ ->
                snap?.documentChanges?.forEach { change ->
                    @Suppress("UNCHECKED_CAST")
                    val data = change.document.data as? Map<String, Any?>
                    if (data != null) trySend(data)
                }
            }
        listeners.add(reg)
        awaitClose { reg.remove() }
    }

    // ── Presence ──────────────────────────────────────────────────────────

    suspend fun joinGroup(displayName: String): Long {
        val joinedAt = System.currentTimeMillis()
        groupRef.collection("members").document(userId).set(
            mapOf("name" to displayName, "isMuted" to true, "joinedAt" to joinedAt)
        ).await()
        return joinedAt
    }

    suspend fun leaveGroup() {
        groupRef.collection("members").document(userId).delete().await()
    }

    suspend fun updateMuteState(isMuted: Boolean) {
        groupRef.collection("members").document(userId)
            .update("isMuted", isMuted).await()
    }

    fun listenForMembers(): Flow<List<Map<String, Any?>>> = callbackFlow {
        val reg = groupRef.collection("members")
            .addSnapshotListener { snap, _ ->
                val members = snap?.documents?.mapNotNull { doc ->
                    doc.data?.toMutableMap()?.apply { put("id", doc.id) }
                } ?: emptyList()
                trySend(members)
            }
        listeners.add(reg)
        awaitClose { reg.remove() }
    }

    /** Emits userId of each member who joins AFTER us */
    fun listenForNewMembers(myJoinedAt: Long): Flow<String> = callbackFlow {
        val reg = groupRef.collection("members")
            .addSnapshotListener { snap, _ ->
                snap?.documentChanges?.forEach { change ->
                    val memberId = change.document.id
                    val theirJoinedAt = change.document.getLong("joinedAt") ?: 0L
                    if (memberId != userId && theirJoinedAt > myJoinedAt) {
                        trySend(memberId)
                    }
                }
            }
        listeners.add(reg)
        awaitClose { reg.remove() }
    }

    /** Get all members already in group when we join */
    suspend fun getExistingMembers(): List<String> =
        groupRef.collection("members").get().await()
            .documents.map { it.id }.filter { it != userId }

    fun cleanup() {
        listeners.forEach { it.remove() }
        listeners.clear()
    }
}