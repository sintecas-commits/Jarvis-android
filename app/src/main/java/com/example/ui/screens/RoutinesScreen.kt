package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.JarvisRoutine
import com.example.data.RoutineCategory
import com.example.data.UiState
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanContainer
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.HudOutline
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.PanelSurface
import com.example.ui.theme.StarkAmber
import com.example.ui.theme.StarkAmberContainer

@Composable
fun RoutinesScreen(
    routinesState: UiState<List<JarvisRoutine>>,
    isGeneratingRoutine: Boolean,
    onGenerateRoutine: (String) -> Unit,
    onAddRoutine: (String, String, RoutineCategory, List<String>) -> Unit,
    onRunRoutine: (JarvisRoutine) -> Unit,
    onDeleteRoutine: (String) -> Unit
) {
    var goalInput by remember { mutableStateOf("") }
    var showCustomDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCustomDialog = true },
                containerColor = ArcCyan,
                contentColor = ObsidianVoid,
                modifier = Modifier.testTag("add_routine_fab")
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = "Create custom routine")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "ai_architect") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(DeepSlate)
                        .border(1.dp, ArcCyan.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = StarkAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "AI WORKFLOW ARCHITECT",
                            style = MaterialTheme.typography.labelMedium,
                            color = StarkAmber
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Describe a recurring workflow and Jarvis will synthesize a structured multi-step routine.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = goalInput,
                        onValueChange = { goalInput = it },
                        placeholder = { Text("e.g., Nightly security & tomorrow prep") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("routine_goal_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val goal = goalInput.trim()
                            if (goal.isNotEmpty()) {
                                goalInput = ""
                                onGenerateRoutine(goal)
                            }
                        },
                        enabled = goalInput.isNotBlank() && !isGeneratingRoutine,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ArcCyan,
                            contentColor = ObsidianVoid
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("synthesize_routine_button")
                    ) {
                        if (isGeneratingRoutine) {
                            CircularProgressIndicator(
                                color = ObsidianVoid,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Synthesizing…")
                        } else {
                            Text("Synthesize Routine")
                        }
                    }
                }
            }

            when (routinesState) {
                UiState.Loading -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = ArcCyan)
                        }
                    }
                }
                is UiState.Error -> {
                    item(key = "error") {
                        Text(
                            text = routinesState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                is UiState.Success -> {
                    items(routinesState.data, key = { it.id }) { routine ->
                        RoutineCard(
                            routine = routine,
                            onRun = { onRunRoutine(routine) },
                            onDelete = { onDeleteRoutine(routine.id) }
                        )
                    }
                }
            }
        }
    }

    if (showCustomDialog) {
        AddRoutineDialog(
            onDismiss = { showCustomDialog = false },
            onConfirm = { name, trigger, category, steps ->
                onAddRoutine(name, trigger, category, steps)
                showCustomDialog = false
            }
        )
    }
}

@Composable
private fun RoutineCard(
    routine: JarvisRoutine,
    onRun: () -> Unit,
    onDelete: () -> Unit
) {
    val cat = RoutineCategory.fromRaw(routine.category)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(DeepSlate)
            .border(1.dp, HudOutline, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = if (cat == RoutineCategory.SECURITY) StarkAmberContainer else ArcCyanContainer,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = cat.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (cat == RoutineCategory.SECURITY) StarkAmber else ArcCyan,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "RUNS: ${routine.runCount}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = onDelete,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Delete routine",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = routine.name,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Trigger: \"${routine.triggerPhrase}\"",
            style = MaterialTheme.typography.bodySmall,
            color = ArcCyan
        )

        Spacer(modifier = Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            routine.steps.forEachIndexed { idx, step ->
                Text(
                    text = "${idx + 1}. $step",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = onRun,
            colors = ButtonDefaults.buttonColors(
                containerColor = PanelSurface,
                contentColor = ArcCyan
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .border(1.dp, ArcCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Execute Protocol")
        }
    }
}

@Composable
private fun AddRoutineDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, RoutineCategory, List<String>) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var trigger by remember { mutableStateOf("") }
    var stepsText by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(RoutineCategory.CUSTOM) }

    val parsedSteps = remember(stepsText) {
        stepsText.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(10)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DeepSlate,
        title = { Text("Create Custom Routine", color = ArcCyan) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 80) name = it },
                    label = { Text("Routine Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = trigger,
                    onValueChange = { if (it.length <= 80) trigger = it },
                    label = { Text("Trigger Phrase") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = stepsText,
                    onValueChange = { stepsText = it },
                    label = { Text("Steps (one per line)") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoutineCategory.entries.forEach { cat ->
                        val selected = category == cat
                        Surface(
                            color = if (selected) ArcCyanContainer else PanelSurface,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .border(1.dp, if (selected) ArcCyan else HudOutline, RoundedCornerShape(8.dp))
                                .clickable { category = cat }
                        ) {
                            Text(
                                text = cat.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) ArcCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), trigger.trim(), category, parsedSteps) },
                enabled = name.trim().isNotEmpty() && trigger.trim().isNotEmpty() && parsedSteps.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = ArcCyan, contentColor = ObsidianVoid)
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
