package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Authenticated Firestore repository bound strictly to the provisioned named database
 * (R.string.firestore_database_id). Enforces fail-fast UID checks, rule-aligned bounds,
 * ServerTimestampBehavior.ESTIMATE reads, and structured handleFirestoreError logging.
 */
class CloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireSignedInUser(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user Firestore access." }
        return uid
    }

    fun observeProfile(userId: String): Flow<UserProfileDoc?> = flow {
        val uid = requireSignedInUser(userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfileDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else {
                        null
                    }
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.GET, path)
                }
        )
    }

    fun observeMacros(userId: String): Flow<List<AutomationMacroDoc>> = flow {
        val uid = requireSignedInUser(userId)
        val path = "users/$uid/macros"
        emitAll(
            db.collection("users").document(uid).collection("macros")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(AutomationMacroDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                }
        )
    }

    fun observeGestureMacros(userId: String): Flow<List<GestureMacroDoc>> = flow {
        val uid = requireSignedInUser(userId)
        val path = "users/$uid/gestureMacros"
        emitAll(
            db.collection("users").document(uid).collection("gestureMacros")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(GestureMacroDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                }
        )
    }

    fun observeAuditLogs(userId: String): Flow<List<CloudAuditLogDoc>> = flow {
        val uid = requireSignedInUser(userId)
        val path = "users/$uid/auditLogs"
        emitAll(
            db.collection("users").document(uid).collection("auditLogs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CloudAuditLogDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    handleFlowError(error, uid, OperationType.LIST, path)
                }
        )
    }

    suspend fun syncUserPreferences(
        userId: String,
        displayName: String,
        config: ServerConfig
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireSignedInUser(userId)
            val cleanName = displayName.trim().ifBlank { "Remote MCP Operator" }.take(80)
            val cleanKeywords = config.privacy.customKeywords
                .map { it.trim().take(80) }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(30)
            val validTokenOpt = when (config.tokenOptimization) {
                TokenOptimizationLevel.AGGRESSIVE -> "AGGRESSIVE"
                TokenOptimizationLevel.DETAILED -> "DETAILED"
                TokenOptimizationLevel.BALANCED -> "BALANCED"
            }

            val docRef = db.collection("users").document(uid)
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val updatePayload = mapOf<String, Any>(
                    "displayName" to cleanName,
                    "privacyEnabled" to config.privacy.enabled,
                    "restoreOnType" to config.privacy.restoreOnType,
                    "readOnlyMode" to config.readOnlyMode,
                    "tokenOptimization" to validTokenOpt,
                    "customKeywords" to cleanKeywords,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            } else {
                val createPayload = mapOf<String, Any>(
                    "userId" to uid,
                    "displayName" to cleanName,
                    "privacyEnabled" to config.privacy.enabled,
                    "restoreOnType" to config.privacy.restoreOnType,
                    "readOnlyMode" to config.readOnlyMode,
                    "tokenOptimization" to validTokenOpt,
                    "customKeywords" to cleanKeywords,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun createMacro(
        userId: String,
        title: String,
        prompt: String,
        provider: AiProvider,
        category: String = "automation"
    ): Result<Unit> {
        var docPath = "users/$userId/macros"
        return try {
            val uid = requireSignedInUser(userId)
            val cleanTitle = title.trim().take(80)
            val cleanPrompt = prompt.trim().take(500)
            require(cleanTitle.isNotEmpty()) { "Macro title cannot be empty." }
            require(cleanPrompt.isNotEmpty()) { "Macro prompt cannot be empty." }
            val safeCategory = if (category in setOf("automation", "inspection", "system", "custom")) {
                category
            } else {
                "custom"
            }

            val docRef = db.collection("users").document(uid).collection("macros").document()
            docPath = docRef.path
            val payload = mapOf<String, Any>(
                "userId" to uid,
                "title" to cleanTitle,
                "prompt" to cleanPrompt,
                "provider" to provider.id,
                "category" to safeCategory,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMacro(userId: String, macroId: String): Result<Unit> {
        val docPath = "users/$userId/macros/$macroId"
        return try {
            val uid = requireSignedInUser(userId)
            require(macroId.isNotBlank()) { "Macro ID must not be blank." }
            db.collection("users").document(uid).collection("macros").document(macroId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertGestureMacro(userId: String, macro: GestureMacro): Result<Unit> {
        val macroId = GestureMacroCodec.sanitizeMacroId(macro.id)
        val docPath = "users/$userId/gestureMacros/$macroId"
        return try {
            val uid = requireSignedInUser(userId)
            val cleanName = macro.name.trim().take(80)
            require(cleanName.isNotEmpty()) { "Gesture macro name cannot be empty." }
            val boundedSteps = macro.steps.take(GestureMacroCodec.MAX_STEPS)
            require(boundedSteps.isNotEmpty()) { "Gesture macro must contain at least one step." }
            val encodedSteps = GestureMacroCodec.encodeStepsJson(boundedSteps)
            require(encodedSteps.length in 2..12_000) { "Gesture macro steps exceed cloud storage size limit." }

            val cleanDesc = macro.description.trim().take(300)
            val cleanPkg = macro.targetPackage.trim().take(120)
            val cleanTags = GestureMacroCodec.sanitizeTags(macro.tags)
            val cleanVoicePhrase = GestureMacroCodec.sanitizeVoicePhrase(macro.voiceTriggerPhrase)
            val totalDur = macro.totalDurationMs.coerceIn(0L, 300_000L)
            val repeats = macro.repeatCount.coerceIn(1, 10)
            val speed = macro.speedMultiplier.toDouble().coerceIn(0.25, 3.0)

            val docRef = db.collection("users").document(uid).collection("gestureMacros").document(macroId)
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val updatePayload = mapOf<String, Any>(
                    "name" to cleanName,
                    "description" to cleanDesc,
                    "targetPackage" to cleanPkg,
                    "tags" to cleanTags,
                    "voiceTriggerPhrase" to cleanVoicePhrase,
                    "stepsJson" to encodedSteps,
                    "stepCount" to boundedSteps.size,
                    "totalDurationMs" to totalDur,
                    "repeatCount" to repeats,
                    "speedMultiplier" to speed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            } else {
                val createPayload = mapOf<String, Any>(
                    "userId" to uid,
                    "name" to cleanName,
                    "description" to cleanDesc,
                    "targetPackage" to cleanPkg,
                    "tags" to cleanTags,
                    "voiceTriggerPhrase" to cleanVoicePhrase,
                    "stepsJson" to encodedSteps,
                    "stepCount" to boundedSteps.size,
                    "totalDurationMs" to totalDur,
                    "repeatCount" to repeats,
                    "speedMultiplier" to speed,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteGestureMacro(userId: String, macroId: String): Result<Unit> {
        val docPath = "users/$userId/gestureMacros/$macroId"
        return try {
            val uid = requireSignedInUser(userId)
            require(macroId.isNotBlank()) { "Gesture macro ID must not be blank." }
            db.collection("users").document(uid).collection("gestureMacros").document(macroId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun appendAuditLog(userId: String, entry: AuditLogEntry): Result<Unit> {
        var docPath = "users/$userId/auditLogs"
        return try {
            val uid = requireSignedInUser(userId)
            val docRef = db.collection("users").document(uid).collection("auditLogs").document()
            docPath = docRef.path

            val rawMap = mapOf<String, Any?>(
                "userId" to uid,
                "source" to entry.source.trim().ifBlank { "MCP" }.take(60),
                "method" to entry.method.trim().ifBlank { "tools/call" }.take(60),
                "toolName" to entry.toolName?.trim()?.take(60)?.ifBlank { null },
                "requestSummary" to entry.requestSummary.take(300),
                "responseSummary" to entry.responseSummary.take(500),
                "durationMs" to entry.durationMs.coerceIn(0L, 600_000L),
                "succeeded" to entry.success,
                "piiRedactions" to entry.piiRedactions.coerceIn(0, 10_000),
                "tokensSaved" to entry.estimatedTokensSaved.coerceIn(0, 1_000_000),
                "createdAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            val payload = rawMap.filterValues { it != null } as Map<String, Any>
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearAuditLogs(userId: String, logIds: List<String>): Result<Unit> {
        val path = "users/$userId/auditLogs"
        return try {
            val uid = requireSignedInUser(userId)
            val batch = db.batch()
            logIds.take(50).filter { it.isNotBlank() }.forEach { id ->
                val ref = db.collection("users").document(uid).collection("auditLogs").document(id)
                batch.delete(ref)
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun handleFlowError(
        error: Throwable,
        uid: String,
        op: OperationType,
        path: String
    ): Nothing {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
        throw error
    }
}
