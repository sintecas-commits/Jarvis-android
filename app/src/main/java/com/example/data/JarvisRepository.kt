package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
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

class JarvisRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Jarvis data.")
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun <T> Flow<T>.handleSnapshotErrors(uid: String, path: String, op: OperationType): Flow<T> =
        catch { error ->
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

    // --- MESSAGES ---

    fun observeMessages(userId: String): Flow<List<JarvisMessage>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/messages"
        emitAll(
            userDoc(userId).collection("messages")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        JarvisMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(Long.MAX_VALUE / 1000, 0) }
                }
                .handleSnapshotErrors(userId, path, OperationType.LIST)
        )
    }

    suspend fun addMessage(
        userId: String,
        role: String,
        text: String,
        actionTag: String? = null,
        actionDetail: String? = null,
        hasAttachment: Boolean = false
    ): Result<String> {
        var docPath = "users/$userId/messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val trimmed = text.trim().take(8000)
            require(trimmed.isNotEmpty()) { "Message cannot be empty" }
            require(role == "user" || role == "model") { "Invalid message role" }

            val docRef = userDoc(uid).collection("messages").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "role" to role,
                "text" to trimmed,
                "actionTag" to actionTag?.trim()?.take(64)?.ifEmpty { null },
                "actionDetail" to actionDetail?.trim()?.take(300)?.ifEmpty { null },
                "hasAttachment" to hasAttachment,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearMessages(userId: String): Result<Unit> {
        val path = "users/$userId/messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val docs = userDoc(uid).collection("messages").get().await().documents
            docs.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- TASKS / DIRECTIVES ---

    fun observeTasks(userId: String): Flow<List<JarvisTask>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/tasks"
        emitAll(
            userDoc(userId).collection("tasks")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        JarvisTask::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareBy<JarvisTask> { it.completed }
                            .thenByDescending { it.createdAt ?: Timestamp(0, 0) }
                    )
                }
                .handleSnapshotErrors(userId, path, OperationType.LIST)
        )
    }

    suspend fun addTask(
        userId: String,
        title: String,
        notes: String? = null,
        priority: TaskPriority = TaskPriority.NORMAL
    ): Result<Unit> {
        var docPath = "users/$userId/tasks"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val cleanTitle = title.trim().take(200)
            require(cleanTitle.isNotEmpty()) { "Directive title cannot be empty" }
            val cleanNotes = notes?.trim()?.take(1000)?.ifEmpty { null }

            val docRef = userDoc(uid).collection("tasks").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "notes" to cleanNotes,
                "priority" to priority.name,
                "completed" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleTaskCompleted(userId: String, taskId: String, completed: Boolean): Result<Unit> {
        val docPath = "users/$userId/tasks/$taskId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(taskId.isNotBlank()) { "Task ID required" }
            userDoc(uid).collection("tasks").document(taskId)
                .update(
                    mapOf(
                        "completed" to completed,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteTask(userId: String, taskId: String): Result<Unit> {
        val docPath = "users/$userId/tasks/$taskId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(taskId.isNotBlank()) { "Task ID required" }
            userDoc(uid).collection("tasks").document(taskId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- MEMORIES ---

    fun observeMemories(userId: String): Flow<List<JarvisMemory>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/memories"
        emitAll(
            userDoc(userId).collection("memories")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        JarvisMemory::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<JarvisMemory> { it.pinned }
                            .thenByDescending { it.createdAt ?: Timestamp(0, 0) }
                    )
                }
                .handleSnapshotErrors(userId, path, OperationType.LIST)
        )
    }

    suspend fun addMemory(
        userId: String,
        content: String,
        category: MemoryCategory = MemoryCategory.PERSONAL,
        pinned: Boolean = false
    ): Result<Unit> {
        var docPath = "users/$userId/memories"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val cleanContent = content.trim().take(500)
            require(cleanContent.isNotEmpty()) { "Memory content cannot be empty" }

            val docRef = userDoc(uid).collection("memories").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "category" to category.name,
                "content" to cleanContent,
                "pinned" to pinned,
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

    suspend fun toggleMemoryPinned(userId: String, memoryId: String, pinned: Boolean): Result<Unit> {
        val docPath = "users/$userId/memories/$memoryId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(memoryId.isNotBlank()) { "Memory ID required" }
            userDoc(uid).collection("memories").document(memoryId)
                .update(
                    mapOf(
                        "pinned" to pinned,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> {
        val docPath = "users/$userId/memories/$memoryId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(memoryId.isNotBlank()) { "Memory ID required" }
            userDoc(uid).collection("memories").document(memoryId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- ROUTINES ---

    fun observeRoutines(userId: String): Flow<List<JarvisRoutine>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/routines"
        emitAll(
            userDoc(userId).collection("routines")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        JarvisRoutine::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.runCount }
                }
                .handleSnapshotErrors(userId, path, OperationType.LIST)
        )
    }

    suspend fun addRoutine(
        userId: String,
        name: String,
        triggerPhrase: String,
        category: RoutineCategory,
        steps: List<String>
    ): Result<Unit> {
        var docPath = "users/$userId/routines"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val cleanName = name.trim().take(80)
            val cleanTrigger = triggerPhrase.trim().take(80)
            val cleanSteps = steps.map { it.trim().take(300) }.filter { it.isNotEmpty() }.take(10)
            require(cleanName.isNotEmpty()) { "Routine name required" }
            require(cleanTrigger.isNotEmpty()) { "Trigger phrase required" }
            require(cleanSteps.isNotEmpty()) { "At least one step is required" }

            val docRef = userDoc(uid).collection("routines").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "name" to cleanName,
                "triggerPhrase" to cleanTrigger,
                "category" to category.name,
                "steps" to cleanSteps,
                "runCount" to 0L,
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

    suspend fun incrementRoutineRunCount(userId: String, routineId: String): Result<Unit> {
        val docPath = "users/$userId/routines/$routineId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(routineId.isNotBlank()) { "Routine ID required" }
            userDoc(uid).collection("routines").document(routineId)
                .update(
                    mapOf(
                        "runCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteRoutine(userId: String, routineId: String): Result<Unit> {
        val docPath = "users/$userId/routines/$routineId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(routineId.isNotBlank()) { "Routine ID required" }
            userDoc(uid).collection("routines").document(routineId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun seedStarterRoutinesIfEmpty(userId: String) {
        val path = "users/$userId/routines"
        try {
            val uid = requireUserId()
            if (uid != userId) return
            val existing = userDoc(uid).collection("routines").limit(1).get().await()
            if (!existing.isEmpty) return

            val starters = listOf(
                Triple("Morning Briefing", "Good morning Jarvis", RoutineCategory.BRIEFING) to listOf(
                    "Review all pending high-priority directives",
                    "Report battery, memory, and connectivity telemetry",
                    "Suggest the top 2 focus priorities for today"
                ),
                Triple("Stark Network Audit", "Audit my network", RoutineCategory.SECURITY) to listOf(
                    "Inspect active local network interface, gateway, and DNS",
                    "Check common IoT and local AI ports on gateway/host",
                    "Summarize any exposed ports or security recommendations"
                ),
                Triple("Deep Focus Sprint", "Start focus mode", RoutineCategory.FOCUS) to listOf(
                    "Set a 25-minute Pomodoro timer",
                    "Review my active project memories",
                    "Confirm acoustic focus guard is active"
                )
            )
            starters.forEach { (meta, steps) ->
                addRoutine(
                    userId = uid,
                    name = meta.first,
                    triggerPhrase = meta.second,
                    category = meta.third,
                    steps = steps
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
        }
    }
}
