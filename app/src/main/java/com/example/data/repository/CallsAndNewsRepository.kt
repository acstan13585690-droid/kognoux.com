package com.example.data.repository

import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.model.BlockedUser
import com.example.data.model.CallRecord
import com.example.data.model.CallStatus
import com.example.data.model.CallType
import com.example.data.model.DownloadItem
import com.example.data.model.NewsBucket
import com.example.data.model.NewsPost
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CallsAndNewsRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private suspend fun <T> safeCall(
        op: OperationType,
        path: String,
        block: suspend () -> T,
    ): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, op, path)
        Result.failure(e)
    }

    private fun <T> Flow<T>.logAndRethrow(uid: String, op: OperationType, path: String): Flow<T> =
        this.catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            val toLog = fsError ?: (error as? Exception)
            if (toLog != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(toLog, op, path)
            }
            throw error
        }

    // --- Calls & WebRTC Signaling ---

    fun observeCalls(uid: String): Flow<List<CallRecord>> = flow {
        val path = "calls"
        emitAll(
            db.collection(path)
                .whereArrayContains("participantUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CallRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun startCall(
        callerName: String,
        callerPhotoUrl: String,
        calleeId: String,
        calleeName: String,
        calleePhotoUrl: String,
        type: CallType,
    ): Result<String> {
        val uid = requireUserId()
        val ref = db.collection("calls").document()
        return safeCall(OperationType.CREATE, ref.path) {
            ref.set(
                mapOf(
                    "callerId" to uid,
                    "callerName" to callerName.take(80),
                    "callerPhotoUrl" to callerPhotoUrl.take(600),
                    "calleeId" to calleeId.take(128),
                    "calleeName" to calleeName.take(80),
                    "calleePhotoUrl" to calleePhotoUrl.take(600),
                    "participantUids" to listOf(uid, calleeId),
                    "type" to type.name,
                    "status" to CallStatus.RINGING.name,
                    "durationSeconds" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            ref.id
        }
    }

    suspend fun updateCallStatus(
        callId: String,
        status: CallStatus,
        durationSeconds: Long = 0L,
    ): Result<Unit> {
        requireUserId()
        val path = "calls/$callId"
        return safeCall(OperationType.UPDATE, path) {
            db.collection("calls").document(callId).update(
                mapOf(
                    "status" to status.name,
                    "durationSeconds" to durationSeconds.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun saveSdpOffer(callId: String, sdpOffer: String): Result<Unit> {
        requireUserId()
        val path = "calls/$callId"
        return safeCall(OperationType.UPDATE, path) {
            db.collection("calls").document(callId).update(
                mapOf(
                    "sdpOffer" to sdpOffer.take(32_000),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun saveSdpAnswer(callId: String, sdpAnswer: String): Result<Unit> {
        requireUserId()
        val path = "calls/$callId"
        return safeCall(OperationType.UPDATE, path) {
            db.collection("calls").document(callId).update(
                mapOf(
                    "sdpAnswer" to sdpAnswer.take(32_000),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun addIceCandidate(
        callId: String,
        participantUids: List<String>,
        sdpMid: String?,
        sdpMLineIndex: Int,
        candidate: String,
    ): Result<Unit> {
        val uid = requireUserId()
        val ref = db.collection("calls").document(callId).collection("candidates").document()
        return safeCall(OperationType.CREATE, ref.path) {
            ref.set(
                mapOf(
                    "senderId" to uid,
                    "participantUids" to participantUids,
                    "sdpMid" to sdpMid.orEmpty().take(64),
                    "sdpMLineIndex" to sdpMLineIndex.coerceAtLeast(0).toLong(),
                    "candidate" to candidate.take(2000),
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    fun observeIceCandidates(callId: String, uid: String): Flow<List<IceCandidatePayload>> = flow {
        val path = "calls/$callId/candidates"
        emitAll(
            db.collection("calls").document(callId).collection("candidates")
                .whereArrayContains("participantUids", uid)
                .snapshots()
                .map { snap ->
                    snap.documents.mapNotNull { doc ->
                        val cand = doc.getString("candidate").orEmpty()
                        val sender = doc.getString("senderId").orEmpty()
                        if (cand.isBlank() || sender.isBlank()) null
                        else IceCandidatePayload(
                            id = doc.id,
                            senderId = sender,
                            sdpMid = doc.getString("sdpMid").orEmpty(),
                            sdpMLineIndex = (doc.getLong("sdpMLineIndex") ?: 0L).toInt(),
                            candidate = cand,
                        )
                    }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun cleanupStaleRingingCalls(uid: String, maxAgeMillis: Long = 65_000L): Result<Unit> {
        return safeCall(OperationType.UPDATE, "calls") {
            val cutoff = System.currentTimeMillis() - maxAgeMillis
            val snap = db.collection("calls")
                .whereArrayContains("participantUids", uid)
                .get()
                .await()
            snap.documents.forEach { doc ->
                val status = doc.getString("status")
                val createdMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                if (status == CallStatus.RINGING.name && createdMs in 1 until cutoff) {
                    runCatching {
                        doc.reference.update(
                            mapOf(
                                "status" to CallStatus.MISSED.name,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            )
                        ).await()
                    }
                }
            }
        }
    }

    data class IceCandidatePayload(
        val id: String,
        val senderId: String,
        val sdpMid: String,
        val sdpMLineIndex: Int,
        val candidate: String,
    )

    // --- News Feed ---

    fun observeNewsPosts(uid: String): Flow<List<NewsPost>> = flow {
        val path = "news_posts"
        emitAll(
            db.collection(path)
                .limit(100)
                .snapshots()
                .map { snap ->
                    snap.toObjects(NewsPost::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun publishNewsPost(
        authorName: String,
        title: String,
        summary: String,
        category: String,
        bucket: NewsBucket,
        imageUrl: String = "",
        articleUrl: String = "",
    ): Result<String> {
        val uid = requireUserId()
        val safeTitle = title.trim().take(160)
        require(safeTitle.isNotEmpty()) { "Headline is required." }
        val validCategory = category.takeIf {
            it in listOf("Technology", "Sports", "Lifestyle", "World", "General")
        } ?: "General"
        val ref = db.collection("news_posts").document()
        return safeCall(OperationType.CREATE, ref.path) {
            ref.set(
                mapOf(
                    "authorId" to uid,
                    "authorName" to authorName.take(80).ifBlank { "Member" },
                    "category" to validCategory,
                    "feedBucket" to bucket.name,
                    "title" to safeTitle,
                    "summary" to summary.trim().take(1000),
                    "imageUrl" to imageUrl.take(600),
                    "articleUrl" to articleUrl.take(600),
                    "viewCount" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            ref.id
        }
    }

    suspend fun incrementNewsView(postId: String): Result<Unit> {
        requireUserId()
        return safeCall(OperationType.UPDATE, "news_posts/$postId") {
            db.collection("news_posts").document(postId).update(
                mapOf(
                    "viewCount" to FieldValue.increment(1),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    // --- Blocked Users ---

    fun observeBlockedUsers(uid: String): Flow<List<BlockedUser>> = flow {
        val path = "users/$uid/blocked"
        emitAll(
            db.collection("users").document(uid).collection("blocked")
                .snapshots()
                .map { snap -> snap.toObjects(BlockedUser::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun blockUser(targetId: String, displayName: String, photoUrl: String): Result<Unit> {
        val uid = requireUserId()
        val path = "users/$uid/blocked/$targetId"
        return safeCall(OperationType.CREATE, path) {
            db.document(path).set(
                mapOf(
                    "blockedUserId" to targetId,
                    "displayName" to displayName.take(80).ifBlank { "User" },
                    "photoUrl" to photoUrl.take(600),
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun unblockUser(targetId: String): Result<Unit> {
        val uid = requireUserId()
        val path = "users/$uid/blocked/$targetId"
        return safeCall(OperationType.DELETE, path) {
            db.document(path).delete().await()
        }
    }

    // --- Reports ---

    suspend fun submitReport(targetId: String, targetType: String, reason: String): Result<Unit> {
        val uid = requireUserId()
        val safeReason = reason.trim().take(500)
        require(safeReason.isNotEmpty()) { "Please enter a reason." }
        val ref = db.collection("reports").document()
        return safeCall(OperationType.CREATE, ref.path) {
            ref.set(
                mapOf(
                    "reporterId" to uid,
                    "targetId" to targetId.take(128),
                    "targetType" to targetType.takeIf { it in listOf("USER", "GROUP", "CHANNEL") }.orEmpty().ifBlank { "USER" },
                    "reason" to safeReason,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    // --- Downloads metadata ---

    fun observeDownloads(uid: String): Flow<List<DownloadItem>> = flow {
        val path = "users/$uid/downloads"
        emitAll(
            db.collection("users").document(uid).collection("downloads")
                .snapshots()
                .map { snap ->
                    snap.toObjects(DownloadItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .logAndRethrow(uid, OperationType.LIST, path)
        )
    }

    suspend fun recordDownload(fileName: String, fileUrl: String, mimeType: String, sizeBytes: Long): Result<Unit> {
        val uid = requireUserId()
        val ref = db.collection("users").document(uid).collection("downloads").document()
        return safeCall(OperationType.CREATE, ref.path) {
            ref.set(
                mapOf(
                    "fileName" to fileName.take(180).ifBlank { "download" },
                    "fileUrl" to fileUrl.take(600),
                    "mimeType" to mimeType.take(100).ifBlank { "application/octet-stream" },
                    "sizeBytes" to sizeBytes.coerceAtLeast(0L),
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            ).await()
        }
    }

    suspend fun deleteDownloadRecord(downloadId: String): Result<Unit> {
        val uid = requireUserId()
        return safeCall(OperationType.DELETE, "users/$uid/downloads/$downloadId") {
            db.collection("users").document(uid).collection("downloads").document(downloadId).delete().await()
        }
    }
}
