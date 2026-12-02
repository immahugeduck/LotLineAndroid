package com.lotlines.app.ui.studio

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lotlines.app.R
import com.lotlines.app.ai.RenderStyle
import com.lotlines.app.data.ChatEntry
import com.lotlines.app.data.SavedProject
import com.lotlines.app.export.ExportFormat
import com.lotlines.app.export.shareExportBytes
import com.lotlines.app.model.ViewMode
import com.lotlines.app.model.checkPlan
import com.lotlines.app.model.computeRooms
import com.lotlines.app.model.takeoffQuantities
import com.lotlines.app.ui.theme.LotLinesPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ArchBotSheet(
    state: StudioUiState,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onResetChat: () -> Unit,
    onTracePhoto: (android.net.Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }

    val sqFt = remember(state.walls) { computeRooms(state.walls).sumOf { it.area } }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onTracePhoto(uri)
        }
    }

    LaunchedEffect(state.chatMessages.size, state.archBusy) {
        val target = state.chatMessages.size + if (state.archBusy) 1 else 0
        if (target > 0) {
            listState.animateScrollToItem((target - 1).coerceAtLeast(0))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LotLinesPalette.Surface,
        contentColor = LotLinesPalette.Fg,
        scrimColor = Color.Black.copy(alpha = 0.6f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.arch_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = LotLinesPalette.Fg
                        )
                        Surface(
                            color = LotLinesPalette.Surface2,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, LotLinesPalette.Border)
                        ) {
                            Text(
                                text = "$sqFt sq ft",
                                style = MaterialTheme.typography.labelSmall,
                                color = LotLinesPalette.Muted,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.arch_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = LotLinesPalette.Muted
                    )
                }

                TextButton(
                    onClick = onResetChat,
                    enabled = !state.archBusy,
                    modifier = Modifier.testTag("arch_new_chat_button")
                ) {
                    Text(stringResource(R.string.arch_new_chat), color = LotLinesPalette.Muted)
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("arch_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = LotLinesPalette.Muted
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = LotLinesPalette.Border
            )

            // Messages
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 6.dp)
            ) {
                items(state.chatMessages, key = { it.id }) { msg ->
                    ArchMessageBubble(
                        entry = msg,
                        busy = state.archBusy,
                        onRetry = { prompt -> onSend(prompt) }
                    )
                }

                if (state.archBusy) {
                    item(key = "arch_busy_row") {
                        Surface(
                            color = LotLinesPalette.Surface2,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, LotLinesPalette.Border)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = LotLinesPalette.Accent
                                )
                                Text(
                                    text = state.archStatus,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LotLinesPalette.Muted
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick prompts + From photo
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val quickPrompts = listOf(
                    "Read my plan" to "Read my current plan and summarize rooms, areas, doors, and windows.",
                    "Check plan" to "Check my plan for IRC room sizes, egress windows, circulation, and door placement.",
                    "Raise to 3D" to "Raise this plan to 3D view.",
                    "3-bed ranch" to "Design a 1,500 sq ft 3-bedroom, 2-bath ranch house with an open living and kitchen.",
                    "Cabin" to "Design a cozy 700 sq ft 1-bedroom weekend cabin with an open kitchen/living area and bath."
                )
                for ((label, prompt) in quickPrompts) {
                    Surface(
                        color = LotLinesPalette.Surface2,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, LotLinesPalette.Border),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = !state.archBusy) { onSend(prompt) }
                            .testTag("arch_chip_${label.lowercase().replace(" ", "_")}")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = LotLinesPalette.Fg,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }

                Surface(
                    color = LotLinesPalette.Surface2,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, LotLinesPalette.Window),
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(enabled = !state.archBusy) {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .testTag("arch_from_photo_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = LotLinesPalette.Accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.arch_from_photo),
                            style = MaterialTheme.typography.labelLarge,
                            color = LotLinesPalette.Fg
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Input bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.arch_input_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LotLinesPalette.Faint
                        )
                    },
                    singleLine = true,
                    enabled = !state.archBusy,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            val txt = draft.trim()
                            if (txt.isNotEmpty() && !state.archBusy) {
                                onSend(txt)
                                draft = ""
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LotLinesPalette.Accent,
                        unfocusedBorderColor = LotLinesPalette.Border,
                        focusedContainerColor = LotLinesPalette.Bg,
                        unfocusedContainerColor = LotLinesPalette.Bg,
                        focusedTextColor = LotLinesPalette.Fg,
                        unfocusedTextColor = LotLinesPalette.Fg,
                        cursorColor = LotLinesPalette.Accent
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("arch_prompt_input")
                )

                if (state.archBusy) {
                    Button(
                        onClick = onStop,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LotLinesPalette.Danger,
                            contentColor = LotLinesPalette.Fg
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("arch_stop_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = stringResource(R.string.arch_stop),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    Button(
                        onClick = {
                            val txt = draft.trim()
                            if (txt.isNotEmpty()) {
                                onSend(txt)
                                draft = ""
                            }
                        },
                        enabled = draft.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LotLinesPalette.Accent,
                            contentColor = LotLinesPalette.AccentFg,
                            disabledContainerColor = LotLinesPalette.Surface2,
                            disabledContentColor = LotLinesPalette.Faint
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("arch_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.arch_send),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchMessageBubble(
    entry: ChatEntry,
    busy: Boolean,
    onRetry: (String) -> Unit
) {
    var changesExpanded by remember(entry.id) { mutableStateOf(true) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (entry.isUser) Alignment.End else Alignment.Start
    ) {
        val bg = when {
            entry.isUser -> LotLinesPalette.Accent
            entry.isError -> LotLinesPalette.Danger.copy(alpha = 0.16f)
            else -> LotLinesPalette.Surface2
        }
        val borderColor = when {
            entry.isUser -> LotLinesPalette.Accent
            entry.isError -> LotLinesPalette.Danger.copy(alpha = 0.55f)
            else -> LotLinesPalette.Border
        }
        val textColor = if (entry.isUser) LotLinesPalette.AccentFg else LotLinesPalette.Fg

        Surface(
            color = bg,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.fillMaxWidth(if (entry.isUser) 0.85f else 0.96f)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = entry.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor
                )

                if (entry.changes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = LotLinesPalette.Bg,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, LotLinesPalette.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { changesExpanded = !changesExpanded },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${stringResource(R.string.arch_changes_heading)} (${entry.changes.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LotLinesPalette.Accent
                                )
                                Icon(
                                    imageVector = if (changesExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = LotLinesPalette.Muted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (changesExpanded) {
                                Spacer(modifier = Modifier.height(6.dp))
                                for (change in entry.changes) {
                                    Text(
                                        text = "• $change",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LotLinesPalette.Muted,
                                        modifier = Modifier.padding(vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (entry.isError && !entry.retryPrompt.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onRetry(entry.retryPrompt) },
                        enabled = !busy,
                        border = BorderStroke(1.dp, LotLinesPalette.Danger),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("arch_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = LotLinesPalette.Fg,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.arch_try_again),
                            style = MaterialTheme.typography.labelLarge,
                            color = LotLinesPalette.Fg
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsSheet(
    state: StudioUiState,
    onCreate: (String) -> Unit,
    onOpen: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var newName by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var editingName by remember { mutableStateOf("") }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

    val sorted = remember(state.projects) {
        state.projects.sortedByDescending { it.updatedAt }
    }
    val dateFmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LotLinesPalette.Surface,
        contentColor = LotLinesPalette.Fg,
        scrimColor = Color.Black.copy(alpha = 0.6f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            SheetHeader(
                title = stringResource(R.string.projects_title),
                subtitle = stringResource(R.string.projects_subtitle),
                onDismiss = onDismiss,
                closeTag = "projects_close_button"
            )

            Spacer(modifier = Modifier.height(10.dp))

            // New project row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.projects_new_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LotLinesPalette.Faint
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LotLinesPalette.Accent,
                        unfocusedBorderColor = LotLinesPalette.Border,
                        focusedContainerColor = LotLinesPalette.Bg,
                        unfocusedContainerColor = LotLinesPalette.Bg,
                        focusedTextColor = LotLinesPalette.Fg,
                        unfocusedTextColor = LotLinesPalette.Fg
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("projects_new_input")
                )
                Button(
                    onClick = {
                        onCreate(newName)
                        newName = ""
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LotLinesPalette.Accent,
                        contentColor = LotLinesPalette.AccentFg
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .heightIn(min = 50.dp)
                        .testTag("projects_create_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.projects_new_btn))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(sorted, key = { it.id }) { proj ->
                    ProjectRowItem(
                        project = proj,
                        isCurrent = proj.id == state.currentProjectId,
                        isEditing = editingId == proj.id,
                        editingText = editingName,
                        isConfirmDelete = confirmDeleteId == proj.id,
                        formattedDate = dateFmt.format(Date(proj.updatedAt)),
                        onOpen = { onOpen(proj.id) },
                        onStartEdit = {
                            editingId = proj.id
                            editingName = proj.name
                            confirmDeleteId = null
                        },
                        onEditChange = { editingName = it },
                        onCommitEdit = {
                            onRename(proj.id, editingName)
                            editingId = null
                        },
                        onCancelEdit = { editingId = null },
                        onDeleteTap = {
                            if (confirmDeleteId == proj.id) {
                                onDelete(proj.id)
                                confirmDeleteId = null
                            } else {
                                confirmDeleteId = proj.id
                                editingId = null
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectRowItem(
    project: SavedProject,
    isCurrent: Boolean,
    isEditing: Boolean,
    editingText: String,
    isConfirmDelete: Boolean,
    formattedDate: String,
    onOpen: () -> Unit,
    onStartEdit: () -> Unit,
    onEditChange: (String) -> Unit,
    onCommitEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onDeleteTap: () -> Unit
) {
    Surface(
        color = if (isCurrent) LotLinesPalette.Surface2 else LotLinesPalette.Bg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (isCurrent) LotLinesPalette.Accent else LotLinesPalette.Border),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = !isEditing, onClick = onOpen)
            .testTag("project_item_${project.id}")
    ) {
        if (isEditing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = editingText,
                    onValueChange = onEditChange,
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LotLinesPalette.Accent,
                        unfocusedBorderColor = LotLinesPalette.Border,
                        focusedTextColor = LotLinesPalette.Fg,
                        unfocusedTextColor = LotLinesPalette.Fg
                    )
                )
                IconButton(onClick = onCommitEdit) {
                    Icon(Icons.Default.Check, contentDescription = stringResource(R.string.action_save), tint = LotLinesPalette.Success)
                }
                IconButton(onClick = onCancelEdit) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_cancel), tint = LotLinesPalette.Muted)
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = if (isCurrent) LotLinesPalette.Accent else LotLinesPalette.Faint,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = project.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = LotLinesPalette.Fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isCurrent) {
                            Text(
                                text = "OPEN",
                                style = MaterialTheme.typography.labelSmall,
                                color = LotLinesPalette.AccentFg,
                                modifier = Modifier
                                    .background(LotLinesPalette.Accent, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = "${project.sqFt} sq ft · $formattedDate",
                        style = MaterialTheme.typography.labelSmall,
                        color = LotLinesPalette.Muted
                    )
                }

                IconButton(onClick = onStartEdit) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Rename ${project.name}",
                        tint = LotLinesPalette.Muted,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (isConfirmDelete) {
                    TextButton(
                        onClick = onDeleteTap,
                        modifier = Modifier.testTag("project_confirm_delete_${project.id}")
                    ) {
                        Text("Delete?", color = LotLinesPalette.Danger, style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    IconButton(
                        onClick = onDeleteTap,
                        modifier = Modifier.testTag("project_delete_${project.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete ${project.name}",
                            tint = LotLinesPalette.Faint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(
    state: StudioUiState,
    onGenerateBytes: suspend (ExportFormat) -> Pair<String, ByteArray>,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busyFormat by remember { mutableStateOf<ExportFormat?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val grouped = remember {
        ExportFormat.entries.groupBy { it.category }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LotLinesPalette.Surface,
        contentColor = LotLinesPalette.Fg,
        scrimColor = Color.Black.copy(alpha = 0.6f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
        ) {
            SheetHeader(
                title = stringResource(R.string.export_title),
                subtitle = stringResource(R.string.export_subtitle),
                onDismiss = onDismiss,
                closeTag = "export_close_button"
            )

            if (state.walls.isEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = LotLinesPalette.Bg,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, LotLinesPalette.Border)
                ) {
                    Text(
                        text = stringResource(R.string.spec_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LotLinesPalette.Muted,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (errorMsg != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorMsg!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = LotLinesPalette.Danger
                )
            }

            for ((category, formats) in grouped) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = category.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = LotLinesPalette.Muted,
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (format in formats) {
                        val isWorking = busyFormat == format
                        Surface(
                            color = LotLinesPalette.Bg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, LotLinesPalette.Border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = busyFormat == null && state.walls.isNotEmpty()) {
                                    errorMsg = null
                                    busyFormat = format
                                    scope.launch {
                                        try {
                                            val (fileName, bytes) = onGenerateBytes(format)
                                            val intent = withContext(Dispatchers.IO) {
                                                shareExportBytes(context, bytes, fileName, format.mime)
                                            }
                                            context.startActivity(intent)
                                            onToast("Exported $fileName")
                                        } catch (e: Exception) {
                                            errorMsg = e.message ?: "Export failed."
                                        } finally {
                                            busyFormat = null
                                        }
                                    }
                                }
                                .testTag("export_format_${format.ext}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = format.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = LotLinesPalette.Fg
                                    )
                                    Text(
                                        text = format.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LotLinesPalette.Muted
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                if (isWorking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = LotLinesPalette.Accent
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = "Export ${format.title}",
                                        tint = LotLinesPalette.Accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PhotorealRenderSheet(
    state: StudioUiState,
    onSelectStyle: (RenderStyle) -> Unit,
    onRender: () -> Unit,
    onSwitchTo3D: () -> Unit,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LotLinesPalette.Surface,
        contentColor = LotLinesPalette.Fg,
        scrimColor = Color.Black.copy(alpha = 0.6f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            SheetHeader(
                title = stringResource(R.string.render_title),
                subtitle = stringResource(R.string.render_subtitle),
                onDismiss = onDismiss,
                closeTag = "render_close_button"
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (state.viewMode != ViewMode.THREE_D) {
                OutlinedButton(
                    onClick = {
                        onSwitchTo3D()
                        onDismiss()
                    },
                    border = BorderStroke(1.dp, LotLinesPalette.Border),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("render_open_3d_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ViewInAr,
                        contentDescription = null,
                        tint = LotLinesPalette.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.render_open_3d),
                        color = LotLinesPalette.Fg
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            Text(
                text = "ARCHITECTURAL STYLE",
                style = MaterialTheme.typography.labelSmall,
                color = LotLinesPalette.Muted
            )
            Spacer(modifier = Modifier.height(6.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (style in RenderStyle.entries) {
                    val selected = state.renderStyle == style
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectStyle(style) },
                        label = { Text(style.label, style = MaterialTheme.typography.labelLarge) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LotLinesPalette.Accent,
                            selectedLabelColor = LotLinesPalette.AccentFg,
                            containerColor = LotLinesPalette.Bg,
                            labelColor = LotLinesPalette.Fg
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = LotLinesPalette.Border,
                            selectedBorderColor = LotLinesPalette.Accent
                        ),
                        modifier = Modifier.testTag("render_style_${style.id}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = onRender,
                enabled = state.renderState !is RenderUiState.Loading && state.walls.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LotLinesPalette.Accent,
                    contentColor = LotLinesPalette.AccentFg,
                    disabledContainerColor = LotLinesPalette.Surface2,
                    disabledContentColor = LotLinesPalette.Faint
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("render_generate_button")
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.renderState is RenderUiState.Loading) {
                        stringResource(R.string.render_busy)
                    } else {
                        stringResource(R.string.render_go)
                    }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            when (val rs = state.renderState) {
                is RenderUiState.Idle -> Unit
                is RenderUiState.Loading -> {
                    Surface(
                        color = LotLinesPalette.Bg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, LotLinesPalette.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = LotLinesPalette.Accent,
                                strokeWidth = 2.5.dp
                            )
                            Text(
                                text = stringResource(R.string.render_busy),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LotLinesPalette.Muted
                            )
                        }
                    }
                }
                is RenderUiState.Error -> {
                    Surface(
                        color = LotLinesPalette.Danger.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, LotLinesPalette.Danger.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = LotLinesPalette.Danger,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = rs.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = LotLinesPalette.Fg
                            )
                        }
                    }
                }
                is RenderUiState.Success -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, LotLinesPalette.Border, RoundedCornerShape(12.dp))
                            .background(LotLinesPalette.Bg)
                    ) {
                        Image(
                            bitmap = rs.bitmap.asImageBitmap(),
                            contentDescription = "AI-generated architectural preview (${rs.style.label})",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(4f / 3f)
                        )
                        Surface(
                            color = LotLinesPalette.Bg.copy(alpha = 0.82f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, LotLinesPalette.Border),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.render_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = LotLinesPalette.Accent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val bytes = withContext(Dispatchers.Default) {
                                    ByteArrayOutputStream().use { bos ->
                                        rs.bitmap.compress(Bitmap.CompressFormat.PNG, 95, bos)
                                        bos.toByteArray()
                                    }
                                }
                                val name = "${state.projectName.lowercase().replace(Regex("[^a-z0-9]+"), "-")}-${rs.style.id}.png"
                                val intent = withContext(Dispatchers.IO) {
                                    shareExportBytes(context, bytes, name, "image/png")
                                }
                                context.startActivity(intent)
                                onToast("Ready to share render")
                            }
                        },
                        border = BorderStroke(1.dp, LotLinesPalette.Border),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("render_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            tint = LotLinesPalette.Accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Share render (PNG)", color = LotLinesPalette.Fg)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TakeoffCheckSheet(
    state: StudioUiState,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val q = remember(state.walls) { takeoffQuantities(state.walls) }
    val notes = remember(state.walls, state.roomLabels) { checkPlan(state.walls, state.roomLabels) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LotLinesPalette.Surface,
        contentColor = LotLinesPalette.Fg,
        scrimColor = Color.Black.copy(alpha = 0.6f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            SheetHeader(
                title = stringResource(R.string.takeoff_title),
                subtitle = stringResource(R.string.takeoff_subtitle),
                onDismiss = onDismiss,
                closeTag = "takeoff_close_button"
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "MATERIAL TAKE-OFF",
                style = MaterialTheme.typography.labelSmall,
                color = LotLinesPalette.Muted
            )
            Spacer(modifier = Modifier.height(8.dp))

            val metrics = listOf(
                "Floor Area" to "${q.floorSf} sq ft",
                "Exterior 2×6 Wall" to "${q.exteriorWallLf} LF",
                "Interior 2×4 Wall" to "${q.interiorWallLf} LF",
                "Exterior Doors" to "${q.exteriorDoors}",
                "Interior Doors" to "${q.interiorDoors}",
                "Windows" to "${q.windows}"
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (rowItems in metrics.chunked(2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for ((label, value) in rowItems) {
                            Surface(
                                color = LotLinesPalette.Bg,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, LotLinesPalette.Border),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = LotLinesPalette.Muted
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = value,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = LotLinesPalette.Fg
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "IRC SCREENING CHECK",
                style = MaterialTheme.typography.labelSmall,
                color = LotLinesPalette.Muted
            )
            Spacer(modifier = Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (note in notes) {
                    val icon = if (note.isWarning) Icons.Default.WarningAmber else Icons.Default.CheckCircle
                    val tint = if (note.isWarning) Color(0xFFD69E4E) else LotLinesPalette.Success
                    Surface(
                        color = LotLinesPalette.Bg,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, LotLinesPalette.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = note.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = LotLinesPalette.Fg
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    closeTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = LotLinesPalette.Fg
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = LotLinesPalette.Muted
            )
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag(closeTag)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.action_close),
                tint = LotLinesPalette.Muted
            )
        }
    }
}
