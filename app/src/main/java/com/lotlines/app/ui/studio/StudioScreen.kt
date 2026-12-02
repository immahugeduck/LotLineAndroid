package com.lotlines.app.ui.studio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixOff
import androidx.compose.material.icons.filled.BorderStyle
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Window
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lotlines.app.R
import com.lotlines.app.export.ExportFormat
import com.lotlines.app.export.shareExportBytes
import com.lotlines.app.model.CameraMode
import com.lotlines.app.model.Tool
import com.lotlines.app.model.ViewMode
import com.lotlines.app.model.assignRoomLabels
import com.lotlines.app.model.computeRooms
import com.lotlines.app.model.feetLabel
import com.lotlines.app.model.roomSpan
import com.lotlines.app.model.structuralSchedule
import com.lotlines.app.ui.canvas.BlueprintCanvas
import com.lotlines.app.ui.scene3d.House3DView
import com.lotlines.app.ui.theme.LotLinesPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StudioScreen(
    viewModel: StudioViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menuExpanded by remember { mutableStateOf(false) }

    val rooms = remember(state.walls) { computeRooms(state.walls) }
    val schedule = remember(state.walls, rooms, state.roomLabels) { structuralSchedule(state.walls, rooms, state.roomLabels) }
    val totalArea = schedule?.area ?: 0
    val labelOwner = remember(rooms, state.roomLabels) { assignRoomLabels(rooms, state.roomLabels) }

    BackHandler(enabled = state.activeSheet != ActiveSheet.NONE || state.specOpen || state.cameraMode == CameraMode.WALK) {
        when {
            state.activeSheet != ActiveSheet.NONE -> viewModel.closeSheet()
            state.specOpen -> viewModel.closeSpecCard()
            state.cameraMode == CameraMode.WALK -> viewModel.setCameraMode(CameraMode.ORBIT)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(LotLinesPalette.Bg)
    ) {
        val isWide = maxWidth >= 700.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Top App Bar
            StudioTopBar(
                state = state,
                menuExpanded = menuExpanded,
                onMenuExpandedChange = { menuExpanded = it },
                onOpenProjects = { viewModel.openSheet(ActiveSheet.PROJECTS) },
                onSetViewMode = viewModel::setViewMode,
                onToggleWalk = viewModel::toggleWalkMode,
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onOpenExport = { viewModel.openSheet(ActiveSheet.EXPORT) },
                onOpenRender = { viewModel.openSheet(ActiveSheet.RENDER) },
                onOpenTakeoff = { viewModel.openSheet(ActiveSheet.TAKEOFF) },
                onLoadCottage = viewModel::loadSampleCottage,
                onLoadCabin = viewModel::loadSampleCabin,
                onClearLot = viewModel::clearLot,
                onSavePrintPng = {
                    if (state.walls.isEmpty()) {
                        viewModel.showToast("Draw some walls first")
                    } else {
                        scope.launch {
                            try {
                                val (fileName, bytes) = viewModel.generateExportBytes(ExportFormat.PNG)
                                val intent = withContext(Dispatchers.IO) {
                                    shareExportBytes(context, bytes, fileName, ExportFormat.PNG.mime)
                                }
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                viewModel.showToast(e.message ?: "Could not export PNG")
                            }
                        }
                    }
                },
                onShowTips = { viewModel.setHintsOff(false) }
            )

            // Main workspace: Wide (left tool rail + viewport) vs Compact (viewport + bottom dock)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (isWide) {
                    StudioToolRail(
                        state = state,
                        onSelectTool = viewModel::setTool,
                        onSetViewMode = viewModel::setViewMode,
                        onToggleWalk = viewModel::toggleWalkMode,
                        onOpenArch = { viewModel.openSheet(ActiveSheet.ARCH) }
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    if (state.viewMode == ViewMode.BLUEPRINT) {
                        BlueprintCanvas(
                            walls = state.walls,
                            roomLabels = state.roomLabels,
                            tool = state.tool,
                            panMode = state.panMode,
                            fitNonce = state.fitNonce,
                            hintsOff = state.hintsOff,
                            canUndo = state.undoStack.isNotEmpty(),
                            canRedo = state.redoStack.isNotEmpty(),
                            onSetPanMode = viewModel::setPanMode,
                            onPaintPath = viewModel::paintPath,
                            onTrimWall = viewModel::trimWall,
                            onErasePath = viewModel::erasePath,
                            onPlaceOpening = viewModel::placeOpening,
                            onFlipDoor = viewModel::flipDoor,
                            onMoveParts = viewModel::moveParts,
                            onUndo = viewModel::undo,
                            onRedo = viewModel::redo,
                            onDismissHints = { viewModel.setHintsOff(true) },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        House3DView(
                            walls = state.walls,
                            cameraMode = state.cameraMode,
                            onExitWalk = { viewModel.setCameraMode(CameraMode.ORBIT) },
                            onCameraSnapshotProviderChanged = viewModel::register3DSnapshotProvider,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Top-left area & rooms pill
                    Surface(
                        color = LotLinesPalette.Surface.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, LotLinesPalette.Border),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { viewModel.toggleSpecCard() }
                            .testTag("area_spec_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "$totalArea sq ft",
                                style = MaterialTheme.typography.labelMedium,
                                color = LotLinesPalette.Fg
                            )
                            Text(
                                text = "·",
                                style = MaterialTheme.typography.labelMedium,
                                color = LotLinesPalette.Faint
                            )
                            Text(
                                text = "${rooms.size} ${if (rooms.size == 1) "room" else "rooms"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = LotLinesPalette.Muted
                            )
                            Text(
                                text = stringResource(R.string.action_spec),
                                style = MaterialTheme.typography.labelSmall,
                                color = LotLinesPalette.Accent
                            )
                        }
                    }

                    // Floating Spec / Schedule Card
                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.specOpen,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                    ) {
                        SpecScheduleCard(
                            schedule = schedule,
                            rooms = rooms,
                            roomLabels = state.roomLabels,
                            labelOwner = labelOwner,
                            onRenameRoom = viewModel::renameRoom,
                            onOpenTakeoff = { viewModel.openSheet(ActiveSheet.TAKEOFF) },
                            onClose = viewModel::closeSpecCard
                        )
                    }

                    // Floating Toast Banner
                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.toast != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
                    ) {
                        Surface(
                            color = LotLinesPalette.Surface.copy(alpha = 0.96f),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, LotLinesPalette.Accent.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = state.toast.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = LotLinesPalette.Fg,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }

            // Bottom Drafting Dock for Compact screens
            if (!isWide) {
                StudioBottomDock(
                    state = state,
                    onSelectTool = viewModel::setTool,
                    onSetViewMode = viewModel::setViewMode,
                    onToggleWalk = viewModel::toggleWalkMode,
                    onOpenArch = { viewModel.openSheet(ActiveSheet.ARCH) }
                )
            }
        }
    }

    // Active Modal Bottom Sheets
    when (state.activeSheet) {
        ActiveSheet.NONE -> Unit
        ActiveSheet.ARCH -> ArchBotSheet(
            state = state,
            onSend = viewModel::sendArchPrompt,
            onStop = viewModel::stopArch,
            onResetChat = viewModel::resetArchChat,
            onTracePhoto = viewModel::traceSketchFromUri,
            onDismiss = viewModel::closeSheet
        )
        ActiveSheet.PROJECTS -> ProjectsSheet(
            state = state,
            onCreate = viewModel::createProject,
            onOpen = viewModel::openProject,
            onRename = viewModel::renameProject,
            onDelete = viewModel::deleteProject,
            onDismiss = viewModel::closeSheet
        )
        ActiveSheet.EXPORT -> ExportSheet(
            state = state,
            onGenerateBytes = viewModel::generateExportBytes,
            onToast = viewModel::showToast,
            onDismiss = viewModel::closeSheet
        )
        ActiveSheet.RENDER -> PhotorealRenderSheet(
            state = state,
            onSelectStyle = viewModel::setRenderStyle,
            onRender = viewModel::generatePhotorealRender,
            onSwitchTo3D = { viewModel.setViewMode(ViewMode.THREE_D) },
            onToast = viewModel::showToast,
            onDismiss = viewModel::closeSheet
        )
        ActiveSheet.TAKEOFF -> TakeoffCheckSheet(
            state = state,
            onDismiss = viewModel::closeSheet
        )
    }
}

@Composable
private fun StudioTopBar(
    state: StudioUiState,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onOpenProjects: () -> Unit,
    onSetViewMode: (ViewMode) -> Unit,
    onToggleWalk: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenRender: () -> Unit,
    onOpenTakeoff: () -> Unit,
    onLoadCottage: () -> Unit,
    onLoadCabin: () -> Unit,
    onClearLot: () -> Unit,
    onSavePrintPng: () -> Unit,
    onShowTips: () -> Unit
) {
    Surface(
        color = LotLinesPalette.Bg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.brand_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = LotLinesPalette.Fg
                )

                // Project selector pill
                Surface(
                    color = LotLinesPalette.Surface,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, LotLinesPalette.Border),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(min = 64.dp, max = 160.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenProjects)
                        .testTag("project_selector_button")
                ) {
                    Text(
                        text = state.projectName,
                        style = MaterialTheme.typography.labelLarge,
                        color = LotLinesPalette.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                // Plan / 3D segmented switch
                Surface(
                    color = LotLinesPalette.Surface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, LotLinesPalette.Border)
                ) {
                    Row(modifier = Modifier.padding(2.dp)) {
                        ModeChip(
                            label = stringResource(R.string.mode_plan),
                            selected = state.viewMode == ViewMode.BLUEPRINT,
                            onClick = { onSetViewMode(ViewMode.BLUEPRINT) },
                            tag = "mode_plan_button"
                        )
                        ModeChip(
                            label = stringResource(R.string.mode_3d),
                            selected = state.viewMode == ViewMode.THREE_D,
                            onClick = { onSetViewMode(ViewMode.THREE_D) },
                            tag = "mode_3d_button"
                        )
                    }
                }

                if (state.viewMode == ViewMode.THREE_D) {
                    IconButton(
                        onClick = onToggleWalk,
                        modifier = Modifier.testTag("topbar_walk_button")
                    ) {
                        Icon(
                            imageVector = if (state.cameraMode == CameraMode.WALK) {
                                Icons.Default.ViewInAr
                            } else {
                                Icons.Default.DirectionsWalk
                            },
                            contentDescription = if (state.cameraMode == CameraMode.WALK) {
                                stringResource(R.string.camera_orbit)
                            } else {
                                stringResource(R.string.camera_walk)
                            },
                            tint = if (state.cameraMode == CameraMode.WALK) LotLinesPalette.Accent else LotLinesPalette.Muted
                        )
                    }
                } else {
                    IconButton(
                        onClick = onUndo,
                        enabled = state.undoStack.isNotEmpty(),
                        modifier = Modifier.testTag("topbar_undo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.action_undo),
                            tint = if (state.undoStack.isNotEmpty()) LotLinesPalette.Fg else LotLinesPalette.Faint
                        )
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = state.redoStack.isNotEmpty(),
                        modifier = Modifier.testTag("topbar_redo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = stringResource(R.string.action_redo),
                            tint = if (state.redoStack.isNotEmpty()) LotLinesPalette.Fg else LotLinesPalette.Faint
                        )
                    }
                }

                // Overflow menu
                Box {
                    IconButton(
                        onClick = { onMenuExpandedChange(true) },
                        modifier = Modifier.testTag("topbar_more_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.action_more),
                            tint = LotLinesPalette.Fg
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { onMenuExpandedChange(false) },
                        containerColor = LotLinesPalette.Surface
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_projects), color = LotLinesPalette.Fg) },
                            leadingIcon = { Icon(Icons.Default.FolderOpen, null, tint = LotLinesPalette.Muted) },
                            onClick = { onMenuExpandedChange(false); onOpenProjects() },
                            modifier = Modifier.testTag("menu_projects")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_export), color = LotLinesPalette.Fg) },
                            leadingIcon = { Icon(Icons.Default.Download, null, tint = LotLinesPalette.Muted) },
                            onClick = { onMenuExpandedChange(false); onOpenExport() },
                            modifier = Modifier.testTag("menu_export")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_render), color = LotLinesPalette.Fg) },
                            leadingIcon = { Icon(Icons.Default.AutoAwesome, null, tint = LotLinesPalette.Accent) },
                            onClick = { onMenuExpandedChange(false); onOpenRender() },
                            modifier = Modifier.testTag("menu_render")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_takeoff), color = LotLinesPalette.Fg) },
                            leadingIcon = { Icon(Icons.Default.Calculate, null, tint = LotLinesPalette.Muted) },
                            onClick = { onMenuExpandedChange(false); onOpenTakeoff() },
                            modifier = Modifier.testTag("menu_takeoff")
                        )
                        HorizontalDivider(color = LotLinesPalette.Border)
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_sample_cottage), color = LotLinesPalette.Fg) },
                            leadingIcon = { Icon(Icons.Default.Home, null, tint = LotLinesPalette.Muted) },
                            onClick = { onMenuExpandedChange(false); onLoadCottage() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_sample_cabin), color = LotLinesPalette.Fg) },
                            leadingIcon = { Icon(Icons.Default.Home, null, tint = LotLinesPalette.Muted) },
                            onClick = { onMenuExpandedChange(false); onLoadCabin() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_save_print), color = LotLinesPalette.Fg) },
                            leadingIcon = { Icon(Icons.Default.Print, null, tint = LotLinesPalette.Muted) },
                            onClick = { onMenuExpandedChange(false); onSavePrintPng() }
                        )
                        if (state.hintsOff) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_show_tips), color = LotLinesPalette.Fg) },
                                leadingIcon = { Icon(Icons.Default.Info, null, tint = LotLinesPalette.Muted) },
                                onClick = { onMenuExpandedChange(false); onShowTips() }
                            )
                        }
                        HorizontalDivider(color = LotLinesPalette.Border)
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_clear_lot), color = LotLinesPalette.Danger) },
                            leadingIcon = { Icon(Icons.Default.DeleteSweep, null, tint = LotLinesPalette.Danger) },
                            onClick = { onMenuExpandedChange(false); onClearLot() }
                        )
                    }
                }
            }
            HorizontalDivider(color = LotLinesPalette.Border)
        }
    }
}

@Composable
private fun ModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        color = if (selected) LotLinesPalette.Accent else LotLinesPalette.Surface,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) LotLinesPalette.AccentFg else LotLinesPalette.Muted,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun StudioBottomDock(
    state: StudioUiState,
    onSelectTool: (Tool) -> Unit,
    onSetViewMode: (ViewMode) -> Unit,
    onToggleWalk: () -> Unit,
    onOpenArch: () -> Unit
) {
    Surface(
        color = LotLinesPalette.Bg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            HorizontalDivider(color = LotLinesPalette.Border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.viewMode == ViewMode.BLUEPRINT) {
                    DockToolButton(
                        icon = Icons.Default.BorderStyle,
                        label = stringResource(R.string.tool_wall),
                        selected = state.tool == Tool.WALL,
                        onClick = { onSelectTool(Tool.WALL) },
                        tag = "tool_wall_button"
                    )
                    DockToolButton(
                        icon = Icons.Default.DoorFront,
                        label = stringResource(R.string.tool_door),
                        selected = state.tool == Tool.DOOR,
                        onClick = { onSelectTool(Tool.DOOR) },
                        tag = "tool_door_button"
                    )
                    DockToolButton(
                        icon = Icons.Default.Window,
                        label = stringResource(R.string.tool_window),
                        selected = state.tool == Tool.WINDOW,
                        onClick = { onSelectTool(Tool.WINDOW) },
                        tag = "tool_window_button"
                    )
                    DockToolButton(
                        icon = Icons.Default.AutoFixOff,
                        label = stringResource(R.string.tool_erase),
                        selected = state.tool == Tool.ERASE,
                        onClick = { onSelectTool(Tool.ERASE) },
                        tag = "tool_erase_button"
                    )
                    DockToolButton(
                        icon = Icons.Default.PanTool,
                        label = stringResource(R.string.tool_pan),
                        selected = state.tool == Tool.PAN,
                        onClick = { onSelectTool(Tool.PAN) },
                        tag = "tool_pan_button"
                    )
                } else {
                    DockToolButton(
                        icon = Icons.Default.GridOn,
                        label = stringResource(R.string.mode_plan),
                        selected = false,
                        onClick = { onSetViewMode(ViewMode.BLUEPRINT) },
                        tag = "dock_plan_button"
                    )
                    DockToolButton(
                        icon = if (state.cameraMode == CameraMode.WALK) {
                            Icons.Default.ViewInAr
                        } else {
                            Icons.Default.DirectionsWalk
                        },
                        label = if (state.cameraMode == CameraMode.WALK) {
                            stringResource(R.string.camera_orbit)
                        } else {
                            stringResource(R.string.camera_walk)
                        },
                        selected = state.cameraMode == CameraMode.WALK,
                        onClick = onToggleWalk,
                        tag = "dock_walk_button"
                    )
                }

                // Arch AI button
                DockToolButton(
                    icon = Icons.Default.Architecture,
                    label = stringResource(R.string.action_arch),
                    selected = state.activeSheet == ActiveSheet.ARCH,
                    accent = true,
                    onClick = onOpenArch,
                    tag = "tool_arch_button"
                )
            }
        }
    }
}

@Composable
private fun StudioToolRail(
    state: StudioUiState,
    onSelectTool: (Tool) -> Unit,
    onSetViewMode: (ViewMode) -> Unit,
    onToggleWalk: () -> Unit,
    onOpenArch: () -> Unit
) {
    Surface(
        color = LotLinesPalette.Bg,
        modifier = Modifier
            .fillMaxHeight()
            .width(76.dp)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.viewMode == ViewMode.BLUEPRINT) {
                    DockToolButton(Icons.Default.BorderStyle, stringResource(R.string.tool_wall), state.tool == Tool.WALL, onClick = { onSelectTool(Tool.WALL) }, tag = "tool_wall_button")
                    DockToolButton(Icons.Default.DoorFront, stringResource(R.string.tool_door), state.tool == Tool.DOOR, onClick = { onSelectTool(Tool.DOOR) }, tag = "tool_door_button")
                    DockToolButton(Icons.Default.Window, stringResource(R.string.tool_window), state.tool == Tool.WINDOW, onClick = { onSelectTool(Tool.WINDOW) }, tag = "tool_window_button")
                    DockToolButton(Icons.Default.AutoFixOff, stringResource(R.string.tool_erase), state.tool == Tool.ERASE, onClick = { onSelectTool(Tool.ERASE) }, tag = "tool_erase_button")
                    DockToolButton(Icons.Default.PanTool, stringResource(R.string.tool_pan), state.tool == Tool.PAN, onClick = { onSelectTool(Tool.PAN) }, tag = "tool_pan_button")
                } else {
                    DockToolButton(Icons.Default.GridOn, stringResource(R.string.mode_plan), false, onClick = { onSetViewMode(ViewMode.BLUEPRINT) }, tag = "dock_plan_button")
                    DockToolButton(
                        icon = if (state.cameraMode == CameraMode.WALK) Icons.Default.ViewInAr else Icons.Default.DirectionsWalk,
                        label = if (state.cameraMode == CameraMode.WALK) stringResource(R.string.camera_orbit) else stringResource(R.string.camera_walk),
                        selected = state.cameraMode == CameraMode.WALK,
                        onClick = onToggleWalk,
                        tag = "dock_walk_button"
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                DockToolButton(
                    icon = Icons.Default.Architecture,
                    label = stringResource(R.string.action_arch),
                    selected = state.activeSheet == ActiveSheet.ARCH,
                    accent = true,
                    onClick = onOpenArch,
                    tag = "tool_arch_button"
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(LotLinesPalette.Border)
            )
        }
    }
}

@Composable
private fun DockToolButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accent: Boolean = false,
    onClick: () -> Unit,
    tag: String
) {
    val bg = when {
        selected -> LotLinesPalette.Accent
        accent -> LotLinesPalette.Surface2
        else -> LotLinesPalette.Bg
    }
    val border = when {
        selected -> LotLinesPalette.Accent
        accent -> LotLinesPalette.Accent.copy(alpha = 0.55f)
        else -> LotLinesPalette.Bg
    }
    val fg = when {
        selected -> LotLinesPalette.AccentFg
        accent -> LotLinesPalette.Accent
        else -> LotLinesPalette.Muted
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .widthIn(min = 52.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SpecScheduleCard(
    schedule: com.lotlines.app.model.Schedule?,
    rooms: List<com.lotlines.app.model.Room>,
    roomLabels: List<com.lotlines.app.model.RoomLabel>,
    labelOwner: Map<Int, Int>,
    onRenameRoom: (Int, String) -> Unit,
    onOpenTakeoff: () -> Unit,
    onClose: () -> Unit
) {
    var editingRoomId by remember { mutableStateOf<Int?>(null) }
    var draftName by remember { mutableStateOf("") }

    Surface(
        color = LotLinesPalette.Surface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, LotLinesPalette.Border),
        modifier = Modifier
            .widthIn(min = 240.dp, max = 300.dp)
            .heightIn(max = 400.dp)
            .testTag("spec_schedule_card")
    ) {
        Column(
            modifier = Modifier
                .padding(14.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.spec_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = LotLinesPalette.Fg
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = LotLinesPalette.Muted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (schedule == null || (schedule.exteriorFt == 0 && schedule.interiorFt == 0 && schedule.openFt == 0)) {
                Text(
                    text = stringResource(R.string.spec_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = LotLinesPalette.Muted
                )
            } else {
                SpecStatRow("Footprint", "${feetLabel(schedule.width)} × ${feetLabel(schedule.depth)}")
                SpecStatRow("2×6 Exterior", "${schedule.exteriorFt} LF")
                SpecStatRow("2×4 Interior", "${schedule.interiorFt} LF")
                SpecStatRow("Openings", "${schedule.doors} doors · ${schedule.windows} windows")

                if (rooms.isNotEmpty()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = LotLinesPalette.Border
                    )
                    Text(
                        text = "ROOMS",
                        style = MaterialTheme.typography.labelSmall,
                        color = LotLinesPalette.Muted
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    for (room in rooms) {
                        val labelIdx = labelOwner[room.id]
                        val currentName = if (labelIdx != null) roomLabels.getOrNull(labelIdx)?.name else null
                        val (rw, rd, isRect) = roomSpan(room)
                        val dimStr = if (isRect) {
                            "${feetLabel(rw)} × ${feetLabel(rd)} · ${room.area} sf"
                        } else {
                            "${room.area} sq ft"
                        }

                        if (editingRoomId == room.id) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                OutlinedTextField(
                                    value = draftName,
                                    onValueChange = { draftName = it },
                                    singleLine = true,
                                    placeholder = { Text("Room name", style = MaterialTheme.typography.bodySmall) },
                                    modifier = Modifier.weight(1f),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = LotLinesPalette.Accent,
                                        unfocusedBorderColor = LotLinesPalette.Border,
                                        focusedTextColor = LotLinesPalette.Fg,
                                        unfocusedTextColor = LotLinesPalette.Fg
                                    )
                                )
                                IconButton(
                                    onClick = {
                                        onRenameRoom(room.id, draftName)
                                        editingRoomId = null
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.Check, stringResource(R.string.action_save), tint = LotLinesPalette.Success)
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = currentName ?: "Room ${room.id + 1}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = LotLinesPalette.Fg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = dimStr,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LotLinesPalette.Muted
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingRoomId = room.id
                                        draftName = currentName.orEmpty()
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Rename room",
                                        tint = LotLinesPalette.Muted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = LotLinesPalette.Surface2,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, LotLinesPalette.Border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenTakeoff)
                        .testTag("spec_takeoff_link")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Calculate,
                            contentDescription = null,
                            tint = LotLinesPalette.Accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_takeoff),
                            style = MaterialTheme.typography.labelLarge,
                            color = LotLinesPalette.Fg
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecStatRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = LotLinesPalette.Muted)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = LotLinesPalette.Fg)
    }
}
