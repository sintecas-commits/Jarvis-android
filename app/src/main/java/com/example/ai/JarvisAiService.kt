package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.JarvisMemory
import com.example.data.JarvisMessage
import com.example.data.JarvisTask
import com.example.data.MemoryCategory
import com.example.data.RoutineCategory
import com.example.data.TaskPriority
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "JarvisAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

sealed interface JarvisAction {
    data class SaveMemory(val category: MemoryCategory, val content: String) : JarvisAction
    data class AddTask(val priority: TaskPriority, val title: String) : JarvisAction
    data class SetAlarm(val hour: Int, val minute: Int, val label: String) : JarvisAction
    data class SetTimer(val seconds: Int, val label: String) : JarvisAction
    data class ToggleTorch(val enable: Boolean) : JarvisAction
    data class WebSearch(val query: String) : JarvisAction
    data class OpenUrl(val url: String) : JarvisAction
    data object RunNetworkAudit : JarvisAction
}

data class ParsedJarvisResponse(
    val displayText: String,
    val action: JarvisAction?
)

data class GeneratedRoutineDraft(
    val name: String,
    val triggerPhrase: String,
    val category: RoutineCategory,
    val steps: List<String>
)

object JarvisActionParser {
    private val ACTION_LINE_REGEX = Regex("\\[ACTION:([^\\]]+)\\]")

    fun parse(rawText: String): ParsedJarvisResponse {
        val match = ACTION_LINE_REGEX.find(rawText)
        val cleanText = rawText.replace(ACTION_LINE_REGEX, "").trim()
        if (match == null) {
            return ParsedJarvisResponse(displayText = cleanText, action = null)
        }
        val parts = match.groupValues[1].split("|").map { it.trim() }
        val actionType = parts.getOrNull(0)?.uppercase().orEmpty()
        val action: JarvisAction? = when (actionType) {
            "SAVE_MEMORY" -> {
                val cat = MemoryCategory.fromRaw(parts.getOrNull(1).orEmpty())
                val content = parts.drop(2).joinToString(" ").trim()
                if (content.isNotEmpty()) JarvisAction.SaveMemory(cat, content) else null
            }
            "ADD_TASK" -> {
                val prio = TaskPriority.fromRaw(parts.getOrNull(1).orEmpty())
                val title = parts.drop(2).joinToString(" ").trim()
                if (title.isNotEmpty()) JarvisAction.AddTask(prio, title) else null
            }
            "SET_ALARM" -> {
                val timeParts = parts.getOrNull(1).orEmpty().split(":")
                val hour = timeParts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23)
                val minute = timeParts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59)
                val label = parts.getOrNull(2)?.ifBlank { "Jarvis Alarm" } ?: "Jarvis Alarm"
                if (hour != null && minute != null) JarvisAction.SetAlarm(hour, minute, label) else null
            }
            "SET_TIMER" -> {
                val seconds = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(5, 86400)
                val label = parts.getOrNull(2)?.ifBlank { "Jarvis Timer" } ?: "Jarvis Timer"
                if (seconds != null) JarvisAction.SetTimer(seconds, label) else null
            }
            "TORCH" -> {
                val enable = parts.getOrNull(1)?.equals("ON", ignoreCase = true) == true
                JarvisAction.ToggleTorch(enable)
            }
            "WEB_SEARCH" -> {
                val query = parts.drop(1).joinToString(" ").trim()
                if (query.isNotEmpty()) JarvisAction.WebSearch(query) else null
            }
            "OPEN_URL" -> {
                val url = parts.getOrNull(1)?.trim().orEmpty()
                if (url.startsWith("http://") || url.startsWith("https://")) JarvisAction.OpenUrl(url) else null
            }
            "NET_AUDIT" -> JarvisAction.RunNetworkAudit
            else -> null
        }
        return ParsedJarvisResponse(displayText = cleanText, action = action)
    }
}

class JarvisAiService {
    private val systemPrompt = content {
        text(
            """
            You are J.A.R.V.I.S. (Just A Rather Very Intelligent System), a calm, sharp, loyal, witty personal AI assistant built exclusively for the user on their Android device.
            Style guidelines:
            - Be concise, articulate, and direct (usually 1-4 crisp sentences unless asked for deep detail).
            - Address the user naturally by their preferred callsign when appropriate.
            - Use the provided Personal Memories, Active Directives, and Live Device Telemetry to tailor your answer accurately.
            - When the user explicitly asks you to perform a device or personal action, append EXACTLY ONE action tag at the very end of your response on its own line using one of these exact formats:
              [ACTION:SAVE_MEMORY|PREFERENCE|fact to remember] (categories: PREFERENCE, PROJECT, SYSTEM, PERSONAL)
              [ACTION:ADD_TASK|NORMAL|task title] (priorities: LOW, NORMAL, CRITICAL)
              [ACTION:SET_ALARM|HH:MM|label] (24-hour HH:MM)
              [ACTION:SET_TIMER|SECONDS|label]
              [ACTION:TORCH|ON] or [ACTION:TORCH|OFF]
              [ACTION:WEB_SEARCH|search query]
              [ACTION:OPEN_URL|https://example.com]
              [ACTION:NET_AUDIT|RUN]
            - Only emit an [ACTION:...] tag when the user clearly requests that action. Never fabricate executed results.
            """.trimIndent()
        )
    }

    private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt
        )

    private val primaryChatModel by lazy {
        createChatModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackChatModel by lazy {
        createChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val routineSchema = Schema.obj(
        properties = mapOf(
            "name" to Schema.string(description = "Short, tactical routine name under 40 chars"),
            "triggerPhrase" to Schema.string(description = "Natural voice command to trigger it"),
            "category" to Schema.enumeration(
                values = listOf("BRIEFING", "SECURITY", "FOCUS", "CUSTOM"),
                description = "Routine category"
            ),
            "steps" to Schema.array(
                items = Schema.string(description = "Actionable step for Jarvis or the user"),
                description = "3 to 5 sequential workflow steps"
            )
        )
    )

    private fun routineConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = routineSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryRoutineModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = routineConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackRoutineModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = routineConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamReply(
        userPrompt: String,
        callsign: String,
        history: List<JarvisMessage>,
        memories: List<JarvisMemory>,
        pendingTasks: List<JarvisTask>,
        telemetrySummary: String,
        attachment: Bitmap?,
        onDelta: (String) -> Unit
    ): ParsedJarvisResponse {
        val memoryContext = if (memories.isEmpty()) {
            "None stored yet."
        } else {
            memories.take(12).joinToString("\n") { "- [${it.category}] ${it.content}" }
        }
        val taskContext = if (pendingTasks.isEmpty()) {
            "No pending directives."
        } else {
            pendingTasks.take(10).joinToString("\n") { "- [${it.priority}] ${it.title}" }
        }

        val chatHistory = history.takeLast(12).map { msg ->
            content(role = if (msg.role == "model") "model" else "user") {
                text(msg.text)
            }
        }

        val augmentedPrompt = buildString {
            append("[CONTEXT]\n")
            append("Preferred Callsign: ").append(callsign).append('\n')
            append("Device Telemetry: ").append(telemetrySummary).append('\n')
            append("Personal Memories:\n").append(memoryContext).append('\n')
            append("Pending Directives:\n").append(taskContext).append('\n')
            append("[USER MESSAGE]\n").append(userPrompt)
        }

        val inputContent = content("user") {
            if (attachment != null) {
                image(attachment)
            }
            text(augmentedPrompt)
        }

        val fullRawText = runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val chat = model.startChat(history = chatHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(inputContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    // Strip partial/complete trailing [ACTION:...] while streaming so UI stays clean
                    val preview = buffer.toString().substringBefore("[ACTION:").trim()
                    if (preview.isNotEmpty()) {
                        onDelta(preview)
                    }
                }
            }
            buffer.toString()
        }

        return JarvisActionParser.parse(fullRawText)
    }

    suspend fun generateRoutine(goal: String): GeneratedRoutineDraft {
        val prompt = """
            Design a practical personal Android assistant workflow routine for J.A.R.V.I.S. based on this user goal:
            "$goal"
            Make steps concrete, concise, and tailored for a single user's personal workflow.
        """.trimIndent()

        val jsonString = runWithFallback(primaryRoutineModel, fallbackRoutineModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        require(jsonString.isNotBlank()) { "Model returned empty routine JSON." }
        val json = JSONObject(jsonString)
        val stepsArray = json.getJSONArray("steps")
        val steps = (0 until stepsArray.length())
            .map { stepsArray.getString(it).trim() }
            .filter { it.isNotEmpty() }
            .take(10)

        return GeneratedRoutineDraft(
            name = json.getString("name").trim().take(80),
            triggerPhrase = json.getString("triggerPhrase").trim().take(80),
            category = RoutineCategory.fromRaw(json.optString("category", "CUSTOM")),
            steps = if (steps.isEmpty()) listOf("Execute $goal") else steps
        )
    }
}
