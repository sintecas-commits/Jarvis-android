package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class TaskPriority(val label: String) {
    LOW("Low"),
    NORMAL("Normal"),
    CRITICAL("Critical");

    companion object {
        fun fromRaw(raw: String): TaskPriority =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

enum class MemoryCategory(val label: String) {
    PREFERENCE("Preference"),
    PROJECT("Project"),
    SYSTEM("System"),
    PERSONAL("Personal");

    companion object {
        fun fromRaw(raw: String): MemoryCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PERSONAL
    }
}

enum class RoutineCategory(val label: String) {
    BRIEFING("Briefing"),
    SECURITY("Security"),
    FOCUS("Focus"),
    CUSTOM("Custom");

    companion object {
        fun fromRaw(raw: String): RoutineCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CUSTOM
    }
}

@Keep
@IgnoreExtraProperties
data class JarvisMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user",
    val text: String = "",
    val actionTag: String? = null,
    val actionDetail: String? = null,
    val hasAttachment: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class JarvisTask(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val notes: String? = null,
    val priority: String = TaskPriority.NORMAL.name,
    val completed: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class JarvisMemory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = MemoryCategory.PERSONAL.name,
    val content: String = "",
    val pinned: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class JarvisRoutine(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val triggerPhrase: String = "",
    val category: String = RoutineCategory.CUSTOM.name,
    val steps: List<String> = emptyList(),
    val runCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
