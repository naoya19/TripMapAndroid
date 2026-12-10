package com.patipan.tripmap.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.*
import com.patipan.tripmap.AppDiagnostics
import com.patipan.tripmap.data.SurfaceKind
import com.patipan.tripmap.data.TripEntity
import com.patipan.tripmap.data.TripWithPoints
import com.patipan.tripmap.share.*
import com.patipan.tripmap.share.safeFileName
import com.patipan.tripmap.tracking.*
import com.patipan.tripmap.update.UpdateChecker
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs
import kotlin.math.floor

// ════════════════════════════════════════════════════════════
//  ROOT
// ════════════════════════════════════════════════════════════

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripMapRoot(
    viewModel: TripViewModel,
    locationGranted: Boolean,
    notice: String?,
    onClearNotice: () -> Unit,
    onSaveTripFile: (Long, String) -> Unit,
    onImportTripFile: () -> Unit,
    importMessage: String?,
    clearImportMessage: () -> Unit,
    requestPermissions: () -> Unit,
    startTrip: (StartChainageConfig, VoiceMode) -> Unit,
    stopTrip: () -> Unit
) {
    val tracking by viewModel.tracking.collectAsState()
    val trips by viewModel.trips.collectAsState()
    val selectedTrip by viewModel.selectedTrip.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var configuredStart by remember { mutableStateOf(StartChainageConfig()) }
    var configuredVoice by remember { mutableStateOf(VoiceMode.THAI) }
    val appContext = LocalContext.current.applicationContext
    LaunchedEffect(Unit) { UpdateChecker.check(appContext) } // เงียบ ๆ ตอนเปิดแอป; ผิดพลาดก็ข้าม

    // Back ทีละชั้น: รายละเอียดทริป → รายการประวัติ → หน้าทริป → (ค่อยออกจากแอป)
    BackHandler(enabled = selectedTrip != null) { viewModel.closeTrip() }
    BackHandler(enabled = selectedTrip == null && tab != 0) { tab = 0 }

    if (selectedTrip != null) {
        HistoryDetailScreen(
            selectedTrip!!, viewModel::closeTrip, viewModel::renameTrip, viewModel::deleteTrip,
            viewModel::deleteJunction, viewModel::addJunction,
            viewModel::updateJunction, viewModel::saveSegment, viewModel::deleteSegment,
            onSaveTripFile, viewModel::saveLabelAdjust
        )
        return
    }

    Scaffold(
        bottomBar = {
            // แถบล่างแบบ Google Maps: [เริ่ม/หยุด] [ทริป] [ประวัติ]
            PillBar {
                if (!locationGranted) Pill("อนุญาต GPS", Icons.Default.LocationOn, Modifier.weight(1.25f), filled = true, onClick = requestPermissions)
                else if (tracking.isTracking) Pill("หยุด", Icons.Default.Stop, Modifier.weight(1.1f), filled = true, danger = true, onClick = stopTrip)
                else Pill("เริ่ม", Icons.Default.PlayArrow, Modifier.weight(1.1f), filled = true, onClick = { tab = 0; startTrip(configuredStart, configuredVoice) })
                Pill("ทริป", Icons.Default.Map, Modifier.weight(1f), selected = tab == 0, onClick = { tab = 0 })
                Pill("ประวัติ", Icons.Default.History, Modifier.weight(1f), selected = tab == 1, onClick = { tab = 1 })
            }
        }
    ) { padding ->
        if (tab == 0) TripScreen(
            Modifier.padding(padding), tracking, locationGranted,
            configuredStart, { configuredStart = it }, configuredVoice, { configuredVoice = it },
            notice, onClearNotice
        ) else HistoryScreen(
            Modifier.padding(padding), trips, viewModel::openTrip,
            viewModel::renameTrip, viewModel::deleteTrip, onImportTripFile, importMessage, clearImportMessage
        )
    }
}

// ════════════════════════════════════════════════════════════
//  TRIP SCREEN
// ════════════════════════════════════════════════════════════

@Composable
private fun TripScreen(
    modifier: Modifier,
    state: TrackingState,
    locationGranted: Boolean,
    configuredStart: StartChainageConfig,
    onConfiguredStart: (StartChainageConfig) -> Unit,
    configuredVoice: VoiceMode,
    onConfiguredVoice: (VoiceMode) -> Unit,
    notice: String?,
    onClearNotice: () -> Unit
) {
    val context = LocalContext.current
    val pendingUpdate by UpdateChecker.update.collectAsState()
    var diagnosticsOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var panelOpen by remember { mutableStateOf(false) }
    var layersOpen by remember { mutableStateOf(false) }
    var editJunction by remember { mutableStateOf<JunctionPoint?>(null) }
    var deleteDrawn by remember { mutableStateOf<JunctionPoint?>(null) }
    var editSegment by remember { mutableStateOf<RoadSegment?>(null) }
    var branchDraft by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var layerState by remember { mutableStateOf(MapLayerState()) }

    var detailMode by remember { mutableStateOf(false) }
    // ความสูงของแผงด้านล่างทั้งหมด — ปุ่มบนแผนที่ลอยอยู่เหนือแผงพอดี ไม่ชนขอบ ไม่ถูกบัง
    var bottomStack by remember { mutableStateOf(0.dp) }
    var hudHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    var lastVoice by remember { mutableStateOf(VoiceMode.THAI) } // โหมดที่จะกลับไปเมื่อเปิดเสียงอีกครั้ง
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(state.isTracking) {
        while (state.isTracking) { now = System.currentTimeMillis(); delay(1_000) }
    }
    LaunchedEffect(notice) {
        if (notice != null) onClearNotice()
    }

    val elapsed = state.startedAt?.let { (now - it).coerceAtLeast(0) } ?: 0L
    val active = activeConfig(state, configuredStart)
    val maxRoute = state.points.maxOfOrNull { it.chainageMeters } ?: 0.0
    // Back ทีละชั้น: แผงชั้นข้อมูล → แผงเพิ่มเติม → ล้างเส้นที่กำลังวาด → ออกจากโหมดวาด
    BackHandler(enabled = layersOpen || panelOpen || branchDraft.isNotEmpty() || layerState.drawMode) {
        when {
            layersOpen -> layersOpen = false
            panelOpen -> panelOpen = false
            branchDraft.isNotEmpty() -> branchDraft = emptyList()
            else -> layerState = layerState.copy(drawMode = false)
        }
    }

    Box(modifier.fillMaxSize()) {

        RealtimeMap(
            points = state.points,
            junctions = state.junctions,
            roadSegments = state.roadSegments,
            locationGranted = locationGranted,
            isTracking = state.isTracking,
            config = active,
            drawMode = layerState.drawMode,
            branchTool = layerState.drawMode,
            layerState = layerState,
            bottomInset = bottomStack,
            topInset = hudHeight,
            detailMode = detailMode,
            branchDraft = branchDraft,
            onMapTap = { latLng -> branchDraft = branchDraft + latLng },
            onJunctionTap = { if (it.type == JunctionType.DRAWN) deleteDrawn = it else editJunction = it },
            onAddJunction = TrackingBus::addJunction,
            onRemoveJunction = TrackingBus::removeJunction,
            onSegmentTap = { seg -> editSegment = seg }
        )

        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp).onGloballyPositioned { hudHeight = with(density) { it.size.height.toDp() } },
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HudChainage(
                    label = chainageLabel(active.displayMeters(state.chainageMeters), active.direction),
                    sub = if (layerState.drawMode) "โหมดสำรวจ" else "ระยะสุทธิ",
                    tracking = state.isTracking,
                    modifier = Modifier.weight(1f)
                )
                HudIconButton(
                    if (layerState.drawMode) Icons.Default.Edit else Icons.Default.Map,
                    "สลับโหมดวาด/ดู"
                ) { layerState = layerState.copy(drawMode = !layerState.drawMode); branchDraft = emptyList() }
                HudIconButton(Icons.Default.Layers, "ชั้นข้อมูล") { layersOpen = true; panelOpen = false }
                HudIconButton(Icons.Default.Settings, "ตั้งค่าจุดเริ่มและเสียง", badge = pendingUpdate != null) { settingsOpen = true }
                HudIconButton(Icons.Default.Info, "ตรวจสอบ Maps API") { diagnosticsOpen = true }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Stat("GPS", if (state.accuracyMeters == null) "รอ" else "±${state.accuracyMeters.toInt()} ม.", Modifier.weight(1f), hud = true)
                Stat("เคลื่อนที่รวม", "%.2f กม.".format(state.traveledDistanceMeters / 1000), Modifier.weight(1.4f), hud = true)
                Stat("ความเร็ว", "%.1f กม./ชม.".format(state.speedKmh), Modifier.weight(1.3f), hud = true)
                Stat("เวลา", durationText(elapsed), Modifier.weight(1f), hud = true)
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onGloballyPositioned { bottomStack = with(density) { it.size.height.toDp() } }) {
            if (layerState.drawMode) DrawToolBar(
                branchCount = branchDraft.size,
                onUndo = { branchDraft = branchDraft.dropLast(1) },
                onClear = { branchDraft = emptyList() },
                onSave = {
                    drawnLine(state.points, branchDraft.map { GeoPoint(it.latitude, it.longitude) })?.let {
                        TrackingBus.addJunction(it); branchDraft = emptyList()
                    }
                }
            )
            AnimatedVisibility(visible = layersOpen) {
                LayersPanel(
                    layerState = layerState,
                    onToggle = { layerState = it },
                    segmentCount = state.roadSegments.size,
                    onClose = { layersOpen = false }
                )
            }
            AnimatedVisibility(visible = panelOpen && !layersOpen) {
                ExtraPanel(
                    state = state, context = context,
                    detailMode = detailMode, onDetailMode = { detailMode = it },
                    drawMode = layerState.drawMode
                )
            }
            MainBar(
                panelOpen = panelOpen || layersOpen,
                voiceLabel = voiceModeLabel(if (state.isTracking) state.voiceMode else configuredVoice),
                voiceOn = (if (state.isTracking) state.voiceMode else configuredVoice) != VoiceMode.OFF,
                onToggleVoice = {
                    val current = if (state.isTracking) state.voiceMode else configuredVoice
                    val next = if (current == VoiceMode.OFF) lastVoice else { lastVoice = current; VoiceMode.OFF }
                    if (state.isTracking) TrackingBus.modify { it.copy(voiceMode = next) } else onConfiguredVoice(next)
                },
                onTogglePanel = {
                    panelOpen = !panelOpen; layersOpen = false
                    if (!panelOpen) { editJunction = null; editSegment = null }
                },
            )
        }
    }

    deleteDrawn?.let { j ->
        DeleteJunctionDialog(j, { deleteDrawn = null }, { TrackingBus.removeJunction(j.id); deleteDrawn = null })
    }
    editJunction?.let { j ->
        JunctionEditDialog(
            junction = j, segments = state.roadSegments,
            onDismiss = { editJunction = null },
            onSave = { TrackingBus.updateJunction(it); editJunction = null },
            onDelete = { TrackingBus.removeJunction(j.id); editJunction = null }
        )
    }

    editSegment?.let { seg ->
        RoadSegmentDialog(
            segment = seg, config = active,
            onDismiss = { editSegment = null },
            onSave = { TrackingBus.replaceSegmentRange(it); editSegment = null },
            onDelete = { TrackingBus.removeSegment(seg.id); editSegment = null }
        )
    }

    if (settingsOpen) ChainageSettingsDialog(configuredStart, configuredVoice, { settingsOpen = false }) { start, voice ->
        onConfiguredStart(start); onConfiguredVoice(voice); settingsOpen = false
    }
    if (diagnosticsOpen) MapsDiagnosticsDialog(context) { diagnosticsOpen = false }
}

private fun activeConfig(state: TrackingState, configured: StartChainageConfig) =
    if (state.isTracking || state.points.size > 1) state.startChainage else configured

private fun voiceModeLabel(mode: VoiceMode) = when (mode) {
    VoiceMode.THAI -> "เสียง: ภาษาไทย"
    VoiceMode.ENGLISH -> "เสียง: English"
    VoiceMode.OFF -> "เสียง: ปิด"
}

// ════════════════════════════════════════════════════════════
//  ชั้นข้อมูล (v1.5)
// ════════════════════════════════════════════════════════════

data class MapLayerState(
    val drawMode: Boolean = false,
    val showCenterline: Boolean = true,
    val showJunctions: Boolean = true,
    val showChainage: Boolean = true,
    val showNotes: Boolean = false,
    val showSegments: Boolean = true
)

@Composable
private fun LayersPanel(
    layerState: MapLayerState,
    onToggle: (MapLayerState) -> Unit,
    segmentCount: Int,
    onClose: () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("ชั้นข้อมูล", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text("ชั้นที่เปิดจะถูกเขียนเป็น layer แยกใน DXF", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClose) { Icon(Icons.Default.Close, "ปิด") }
            }
            LayerRow("✋ โหมดวาด", "วาดทางแยกตามแนวถนน", layerState.drawMode) { onToggle(layerState.copy(drawMode = it)) }
            LayerRow("🛣 เส้นกึ่งกลางถนน", "ROUTE_CENTERLINE", layerState.showCenterline) { onToggle(layerState.copy(showCenterline = it)) }
            LayerRow("🔶 จุดทางแยก", "JUNCTION", layerState.showJunctions) { onToggle(layerState.copy(showJunctions = it)) }
            LayerRow("📏 ป้ายระยะ กม.", "CHAINAGE_TEXT", layerState.showChainage) { onToggle(layerState.copy(showChainage = it)) }
            LayerRow("📝 หมายเหตุสำรวจ", "SURVEY_NOTE", layerState.showNotes) { onToggle(layerState.copy(showNotes = it)) }
            LayerRow("📊 ช่วงของถนน ($segmentCount)", "ROAD_SEG_xx", layerState.showSegments) { onToggle(layerState.copy(showSegments = it)) }
            Text(
                if (layerState.drawMode) "โหมดวาด: แตะถนนหลักตรงปากแยก แล้วแตะตามแนวถนนที่แยกออกไป"
                else "โมดดู: แตะจุดทางแยกเพื่อดูหรือแก้ไข",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun LayerRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(vertical = 7.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Switch(on, onChange)
    }
}

// ════════════════════════════════════════════════════════════
//  แถบวาดทางแยก (ใช้ร่วมกันทั้งหน้าเดินทางและหน้าประวัติ)
// ════════════════════════════════════════════════════════════

/** แถบล่างของโหมดวาด: ย้อน/ล้าง/บันทึก ของทางแยกที่กำลังวาด — ชิดขอบล่างให้แผนที่กว้างที่สุด */
@Composable
private fun DrawToolBar(
    branchCount: Int,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onSave: () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // คำแนะนำบรรทัดเดียวเฉพาะตอนยังไม่เริ่มวาด — หลังจากนั้นปุ่ม "บันทึก (n จุด)" บอกสถานะเอง
            if (branchCount == 0) Text("แตะถนนหลักตรงปากแยก แล้วแตะต่อไปตามถนนที่แยกออกไป", style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onUndo, Modifier.weight(1f).height(44.dp), enabled = branchCount > 0, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("ย้อนจุด") }
                OutlinedButton(onClear, Modifier.weight(1f).height(44.dp), enabled = branchCount > 0, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("ล้าง") }
                Button(onSave, Modifier.weight(1.8f).height(44.dp), enabled = branchCount >= 2, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(if (branchCount >= 2) "บันทึก ($branchCount จุด)" else "บันทึกทางแยก")
                }
            }
        }
    }
}

/** หน้าแก้ไขเต็มจอ (แทน AlertDialog) — พื้นที่กว้าง ปุ่มกดง่าย; ปุ่ม Back ของมือถือปิดหน้านี้ก่อน */
@Composable
private fun EditorPage(
    title: String,
    onDismiss: () -> Unit,
    actions: @Composable () -> Unit = {},
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Icon(Icons.Default.ArrowBack, "ย้อนกลับ") }
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    actions()
                    confirmButton()
                }
                HorizontalDivider()
                Box(Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) { text() }
            }
        }
    }
}

@Composable
private fun RoadSegmentDialog(
    segment: RoadSegment,
    config: StartChainageConfig,
    onDismiss: () -> Unit,
    onSave: (RoadSegment) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember { mutableStateOf(segment.name) }
    // ช่องกรอกใช้รูปแบบเลข กม. เหมือนที่แสดงบนถนน (0+000) แล้วแปลงกลับเป็นระยะจากจุดเริ่มเส้นทาง
    var startText by remember { mutableStateOf(chainageInput(config.displayMeters(segment.startChainageMeters.toDouble()))) }
    var endText by remember { mutableStateOf(chainageInput(config.displayMeters(segment.endChainageMeters.toDouble()))) }
    val rawA = displayToRoute(smartChainage(startText), config)
    val rawB = displayToRoute(smartChainage(endText), config)
    val start = minOf(rawA, rawB).coerceAtLeast(0)
    val end = maxOf(rawA, rawB).coerceAtLeast(0)
    var lanes by remember { mutableIntStateOf(segment.lanes) }
    var laneWidth by remember { mutableStateOf(segment.laneWidthMeters?.let { fmtNum(it) } ?: "3.5") }
    // ไม่เปิดให้กรอก "กว้างรวม" เองอีกต่อไป (ดูหมายเหตุด้านล่าง) — คำนวณจากเลน × กว้าง/เลน เสมอ
    val width = ""
    var shoulder by remember { mutableStateOf(segment.shoulderMeters?.let { fmtNum(it) } ?: "") }
    var surface by remember { mutableStateOf(segment.surface) }
    var note by remember { mutableStateOf(segment.note) }

    val attrs = RoadAttributes(
        lanes, laneWidth.toDoubleOrNull(), width.toDoubleOrNull(),
        shoulder.toDoubleOrNull(), surface, name.ifBlank { null }
    )
    val lengthM = (end - start).coerceAtLeast(0)
    val laneW = laneWidth.toDoubleOrNull() ?: RoadAttributes.DEFAULT_LANE_WIDTH
    val carriage = attrs.carriagewayWidthMeters
    val total = attrs.totalWidthMeters

    EditorPage(
        title = if (segment.id == 0L) "เพิ่มช่วงของถนน" else "แก้ไขช่วงของถนน",
        onDismiss = onDismiss,
        actions = { if (segment.id != 0L) IconButton(onDelete) { Icon(Icons.Default.Delete, "ลบช่วงนี้", tint = MaterialTheme.colorScheme.error) } },
        text = {
            // ✅เพิ่ม scroll — เนื้อหาเยอะต้องเลื่อนได้
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                    Column(Modifier.padding(10.dp)) {
                        Text(
                            "${chainageLabel(config.displayMeters(start.toDouble()), config.direction)} – ${chainageLabel(config.displayMeters(end.toDouble()), config.direction)}",
                            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall
                        )
                        Text("ความยาว $lengthM เมตร (${String.format("%.2f", lengthM / 1000.0)} กม.)", style = MaterialTheme.typography.labelSmall)
                    }
                }

                OutlinedTextField(
                    name, { name = it.take(60) }, Modifier.fillMaxWidth(),
                    label = { Text("ชื่อช่วง (ใช้เป็นชื่อชั้นใน DXF)") }, singleLine = true
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChainageField(startText, { startText = it }, "เริ่ม เช่น 1+000", Modifier.weight(1f))
                    ChainageField(endText, { endText = it }, "จบ เช่น 2+500", Modifier.weight(1f))
                }

                // ✅ ชิป 5 อันเท่ากัน — weight(1f) ไม่ล้น
                // "5+" เป็นชิปเลือกช่วง ไม่ใช่ค่าตายตัว — กดแล้วเผยช่องกรอกจำนวนจริงด้านล่างสำหรับถนน 5 เลนขึ้นไป
                Text("จำนวนเลน (ต่อทิศทาง)", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..4).forEach { n ->
                        FilterChip(
                            selected = lanes == n,
                            onClick = { lanes = n },
                            label = { Text("$n", style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    FilterChip(
                        selected = lanes >= 5,
                        onClick = { if (lanes < 5) lanes = 5 },
                        label = { Text("5+", style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (lanes >= 5) {
                    OutlinedTextField(
                        lanes.toString(),
                        { txt -> txt.filter(Char::isDigit).take(2).toIntOrNull()?.let { lanes = it.coerceIn(5, 20) } },
                        Modifier.fillMaxWidth(),
                        label = { Text("ระบุจำนวนเลนจริง (ต่อทิศทาง)") },
                        supportingText = { Text("สูงสุด 20 เลนต่อทิศทาง") },
                        singleLine = true
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        laneWidth, { laneWidth = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                        Modifier.weight(1f),
                        label = { Text("กว้าง/เลน (ม.)") },
                        supportingText = { Text("ว่าง = 3.5") }, singleLine = true
                    )
                    OutlinedTextField(
                        shoulder, { shoulder = it.filter { c -> c.isDigit() || c == '.' }.take(4) },
                        Modifier.weight(1f),
                        label = { Text("ไหล่ทาง/ข้าง (ม.)") },
                        supportingText = { Text("ว่าง = ไม่มี") }, singleLine = true
                    )
                }

                // ช่อง "กว้างรวม (ถ้าวัดแล้ว)" ถูกเอาออก — สร้างความสับสนเพราะจริง ๆ แล้วแอปใช้ค่านี้แทน
                // "กว้างช่องทางเดินรถ" (ไม่รวมไหล่ทาง) ไม่ใช่กว้างรวมทั้งหมดตามชื่อ ให้แอปคำนวณจาก
                // เลน × กว้าง/เลน เสมอแทน — แม่นยำกว่าและไม่มีทางกรอกผิดความหมาย
                // (ค่า widthMeters ยังอยู่ใน RoadSegment/RoadAttributes สำหรับ data model เดิม
                // แต่ไม่เปิดให้กรอกจาก UI นี้อีกต่อไป — width จะเป็นค่าว่างเสมอ)

                // ✅ สูตรชัดเจน ไม่ต้องเดาเอง
                Surface(color = Color(0xFFEFF8F1), shape = RoundedCornerShape(8.dp)) {
                    Column(Modifier.padding(10.dp)) {
                        Text(
                            "▣ กว้างช่องทางเดินรถ = $lanes × ${fmtNum(laneW)} = ${carriage?.let { fmtNum(it) } ?: "-"} ม.",
                            style = MaterialTheme.typography.labelSmall, color = Color(0xFF1F5C3D)
                        )
                        Text(
                            "▣ ไหล่ทาง 2 ข้าง = ${shoulder.toDoubleOrNull()?.let { fmtNum(it * 2) } ?: "0.00"} ม.",
                            style = MaterialTheme.typography.labelSmall, color = Color(0xFF1F5C3D)
                        )
                        Divider(Modifier.padding(vertical = 4.dp), color = Color(0xFFB7DCC4))
                        Text(
                            "▣ กว้างรวม = ${total?.let { fmtNum(it) } ?: "-"} ม. · ${attrs.summary()}",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium, color = Color(0xFF1F5C3D)
                        )
                    }
                }

                // ✅ ผิวถนน 5 ชิปแบ่ง 2 แถว ไม่ล้น
                Text("ผิวถนน", style = MaterialTheme.typography.labelMedium)
                val surfaces = listOf(
                    SurfaceKind.UNKNOWN to "ไม่ระบุ",
                    SurfaceKind.ASPHALT to "Asphalt",
                    SurfaceKind.CONCRETE to "คอนกรีต",
                    SurfaceKind.GRAVEL to "ลูกรัง",
                    SurfaceKind.DIRT to "ดิน"
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        surfaces.take(3).forEach { (value, text) ->
                            FilterChip(
                                selected = surface == value,
                                onClick = { surface = value },
                                label = { Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        surfaces.drop(3).forEach { (value, text) ->
                            FilterChip(
                                selected = surface == value,
                                onClick = { surface = value },
                                label = { Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    note, { note = it.take(300) }, Modifier.fillMaxWidth(),
                    label = { Text("หมายเหตุภาคสนาม") }, minLines = 2
                )

                Spacer(Modifier.height(72.dp)) // เว้นท้ายหน้า ไม่ให้ปุ่มสุดท้ายชิดขอบ/แถบนำทาง
            }
        },
        confirmButton = {
            TextButton({
                onSave(segment.copy(
                    name = name.trim(),
                    startChainageMeters = start,
                    endChainageMeters = end,
                    lanes = lanes,
                    laneWidthMeters = laneWidth.toDoubleOrNull(),
                    widthMeters = width.toDoubleOrNull(),
                    shoulderMeters = shoulder.toDoubleOrNull(),
                    surface = surface,
                    note = note.trim()
                ))
            }) { Text("บันทึก") }
        }
    )
}

// ════════════════════════════════════════════════════════════
//  แก้ไขจุดทางแยก
// ════════════════════════════════════════════════════════════

@Composable
private fun JunctionEditDialog(
    junction: JunctionPoint,
    segments: List<RoadSegment>,
    onDismiss: () -> Unit,
    onSave: (JunctionPoint) -> Unit,
    onDelete: () -> Unit
) {
    var type by remember { mutableStateOf(junction.type) }
    var side by remember { mutableStateOf(junction.side) }
    var note by remember { mutableStateOf(junction.note) }
    var override by remember { mutableStateOf(junction.lanes != null || junction.widthMeters != null) }
    var lanes by remember { mutableIntStateOf(junction.lanes ?: 2) }
    var width by remember { mutableStateOf(junction.widthMeters?.let { fmtNum(it) } ?: "") }
    var shoulder by remember { mutableStateOf(junction.shoulderMeters?.let { fmtNum(it) } ?: "") }
    var surface by remember { mutableStateOf(junction.surface) }
    var photoRef by remember { mutableStateOf(junction.photoRef ?: "") }

    val fromSegment = segments.at(junction.nearestChainageMeters)
    val eff = junction.effective(segments)

    EditorPage(
        title = "แก้ไขจุดทางแยก",
        onDismiss = onDismiss,
        actions = { IconButton(onDelete) { Icon(Icons.Default.Delete, "ลบจุดนี้", tint = MaterialTheme.colorScheme.error) } },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                    Column(Modifier.padding(10.dp)) {
                        Text("กม.${junction.nearestChainageMeters.toInt()}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                        Text("${"%.6f".format(junction.latitude)}, ${"%.6f".format(junction.longitude)}", style = MaterialTheme.typography.labelSmall)
                        Text(
                            "แหล่งข้อมูล: ${if (junction.source == JunctionSource.OSM) "OSM (แก้ไขได้)" else "ระบุเอง"}" +
                                    (fromSegment?.name?.takeIf { it.isNotBlank() }?.let { " · อยู่ใน $it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Text("ประเภท", style = MaterialTheme.typography.labelMedium)
                // ✅ 4 ชิปแบ่ง 2 แถว กันล้น
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(JunctionType.THREE_WAY, JunctionType.FOUR_WAY).forEach { t ->
                            FilterChip(
                                selected = type == t, onClick = { type = t },
                                label = { Text(t.label(), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(JunctionType.T, JunctionType.LEFT_TURN).forEach { t ->
                            FilterChip(
                                selected = type == t, onClick = { type = t },
                                label = { Text(t.label(), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (type == JunctionType.THREE_WAY || type == JunctionType.T) {
                    Text("แขนแยกอยู่ด้าน", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            JunctionSide.LEFT to "ซ้าย",
                            JunctionSide.RIGHT to "ขวา",
                            JunctionSide.BOTH to "ทั้งสอง"
                        ).forEach { (value, text) ->
                            FilterChip(
                                selected = side == value, onClick = { side = value },
                                label = { Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else {
                    Text("4 แยก จะตั้งแขนแยกทั้งสองด้านให้อัตโนมัติ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Divider()

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("วัดค่าถนนเฉพาะจุดนี้", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (override) "ใช้ค่าที่กรอกเอง" else "ใช้ค่าจากช่วงถนน: ${eff.summary()}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(override, { override = it })
                }

                if (override) {
                    Text("จำนวนเลน", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..4).forEach { n ->
                            FilterChip(
                                selected = lanes == n, onClick = { lanes = n },
                                label = { Text("$n", maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        FilterChip(
                            selected = lanes >= 5,
                            onClick = { if (lanes < 5) lanes = 5 },
                            label = { Text("5+", maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (lanes >= 5) {
                        OutlinedTextField(
                            lanes.toString(),
                            { txt -> txt.filter(Char::isDigit).take(2).toIntOrNull()?.let { lanes = it.coerceIn(5, 20) } },
                            Modifier.fillMaxWidth(),
                            label = { Text("ระบุจำนวนเลนจริง") },
                            supportingText = { Text("สูงสุด 20 เลนต่อทิศทาง") },
                            singleLine = true
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(width, { width = it.filter { c -> c.isDigit() || c == '.' }.take(5) }, Modifier.weight(1f), label = { Text("กว้าง (ม.)") }, singleLine = true)
                        OutlinedTextField(shoulder, { shoulder = it.filter { c -> c.isDigit() || c == '.' }.take(4) }, Modifier.weight(1f), label = { Text("ไหล่ทาง (ม.)") }, singleLine = true)
                    }
                    Text("ผิวถนน", style = MaterialTheme.typography.labelMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SurfaceKind.all.take(3).forEach { s ->
                                FilterChip(
                                    selected = surface == s, onClick = { surface = s },
                                    label = { Text(SurfaceKind.label(s), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SurfaceKind.all.drop(3).forEach { s ->
                                FilterChip(
                                    selected = surface == s, onClick = { surface = s },
                                    label = { Text(SurfaceKind.label(s), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(note, { note = it.take(300) }, Modifier.fillMaxWidth(), label = { Text("หมายเหตุภาคสนาม") }, minLines = 2)
                OutlinedTextField(photoRef, { photoRef = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("รหัสรูปอ้างอิง") }, singleLine = true)
                Spacer(Modifier.height(72.dp))
            }
        },
        confirmButton = {
            TextButton({
                onSave(junction.copy(
                    type = type,
                    side = if (type == JunctionType.FOUR_WAY) JunctionSide.BOTH else side,
                    note = note.trim(),
                    lanes = if (override) lanes else null,
                    widthMeters = if (override) width.toDoubleOrNull() else null,
                    shoulderMeters = if (override) shoulder.toDoubleOrNull() else null,
                    surface = if (override) surface else SurfaceKind.UNKNOWN,
                    photoRef = photoRef.trim().ifBlank { null }
                ))
            }) { Text("บันทึก") }
        }
    )
}

private fun fmtNum(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else String.format("%.1f", v)

// ════════════════════════════════════════════════════════════
//  HUD / แผงล่าง
// ════════════════════════════════════════════════════════════

@Composable
private fun HudSurface(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Surface(
        modifier = if (onClick != null) modifier.clickable { onClick() } else modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.94f),
        shadowElevation = 3.dp
    ) { content() }
}

@Composable
private fun HudChainage(label: String, sub: String, tracking: Boolean, modifier: Modifier = Modifier) {
    HudSurface(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).background(if (tracking) Color(0xFF2D865E) else Color(0xFFBDBDB8), RoundedCornerShape(50)))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
private fun HudIconButton(icon: ImageVector, description: String, badge: Boolean = false, onClick: () -> Unit) {
    HudSurface(onClick = onClick) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(icon, description, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
            if (badge) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(9.dp).background(Color.Red, RoundedCornerShape(50)))
        }
    }
}

@Composable
private fun MainBar(
    panelOpen: Boolean,
    voiceLabel: String,
    voiceOn: Boolean,
    onToggleVoice: () -> Unit,
    onTogglePanel: () -> Unit
) {
    Surface(shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 10.dp) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Box(Modifier.fillMaxWidth().height(22.dp).clickable { onTogglePanel() }, contentAlignment = Alignment.Center) {
                Icon(if (panelOpen) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp, if (panelOpen) "ซ่อนเครื่องมือ" else "แสดงเครื่องมือ", modifier = Modifier.size(30.dp), tint = Color(0xFFF2A03D))
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                // แตะที่ป้ายเสียงเพื่อเปิด/ปิดเสียง
                Row(Modifier.clickable { onToggleVoice() }.padding(vertical = 4.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (voiceOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff, if (voiceOn) "ปิดเสียง" else "เปิดเสียง", modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(voiceLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.weight(1f))
                Text(if (panelOpen) "ซ่อน" else "เครื่องมือ", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { onTogglePanel() }.padding(4.dp))
            }
        }
    }
}

/** ปุ่มเลือกระยะป้าย: กิโลเมตร (ทุก 1 กม.) / ระยะ 100 ม. — แสดงทุกป้ายตลอดเส้นทางทั้งสองโหมด */
@Composable
private fun DetailControls(detailMode: Boolean, onDetailMode: (Boolean) -> Unit, drawMode: Boolean) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(!detailMode, { onDetailMode(false) }, label = { Text("กิโลเมตร") })
            Spacer(Modifier.width(6.dp))
            FilterChip(detailMode, { onDetailMode(true) }, label = { Text("ระยะ 100 ม.") })
        }
        if (drawMode) Text("โหมดวาด — ใช้แถบปุ่มด้านล่าง", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        else Text("แตะค้างเพื่อเพิ่มทางแยก · แตะจุดเพื่อแก้ไข", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ExtraPanel(
    state: TrackingState, context: Context,
    detailMode: Boolean, onDetailMode: (Boolean) -> Unit, drawMode: Boolean
) {
    var exportFormat by remember { mutableStateOf<ReportFormat?>(null) }
    exportFormat?.let { f ->
        ExportDialog(
            state.points, state.startChainage, state.roadSegments, initialFormat = f,
            onExport = { sel, fmt, preview -> shareCurrent(context, state, fmt, sel, preview) },
            onDismiss = { exportFormat = null }
        )
    }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 10.dp), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            DetailControls(detailMode, onDetailMode, drawMode)
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (state.isTracking) "●" else "○", color = if (state.isTracking) Color(0xFF2D865E) else Color.Gray)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (state.isTracking) "REAL-TIME • กำลังลากเส้นตำแหน่ง" else "พร้อมเริ่มทริป", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                    val latest = state.points.lastOrNull()
                    Text(latest?.let { "${"%.6f".format(it.latitude)}, ${"%.6f".format(it.longitude)}" } ?: "ยังไม่มีตำแหน่ง", style = MaterialTheme.typography.labelSmall)
                }
            }
            if (state.roadSegments.isNotEmpty()) {
                Text("ช่วงของถนน ${state.roadSegments.size} ช่วง", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VolumeUp, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(state.ttsStatus, style = MaterialTheme.typography.bodySmall)
                    state.lastSpokenText?.let { Text("ล่าสุด: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                }
            }
            if (state.points.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ShareButton({ exportFormat = ReportFormat.KMZ }, Icons.Default.Place, "KMZ", Modifier.weight(1f))
                ShareButton({ exportFormat = ReportFormat.DXF }, Icons.Default.Straighten, "DXF", Modifier.weight(1f))
            }
        }
    }
}

// ════════════════════════════════════════════════════════════
//  DIALOG เดิม
// ════════════════════════════════════════════════════════════

@Composable
private fun ChainageSettingsDialog(initialConfig: StartChainageConfig, initialVoice: VoiceMode, onDismiss: () -> Unit, onSave: (StartChainageConfig, VoiceMode) -> Unit) {
    var startText by remember { mutableStateOf(chainageInput(initialConfig.meters)) }
    var direction by remember { mutableStateOf(initialConfig.direction) }
    var voice by remember { mutableStateOf(initialVoice) }
    val startMeters = smartChainage(startText).coerceAtLeast(0)
    AlertDialog(onDismissRequest = onDismiss, title = { Text("กำหนด Start chainage") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("เช่น กม.4+000 หรือ กม.12+000", style = MaterialTheme.typography.bodySmall)
            ChainageField(startText, { startText = it }, "กม. เริ่มต้น เช่น 4+000", Modifier.fillMaxWidth())
            Text("เริ่มที่ ${chainageLabel(startMeters)}", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = direction == ChainageDirection.LT, onClick = { direction = ChainageDirection.LT }, label = { Text("LT · นับเพิ่ม") })
                FilterChip(selected = direction == ChainageDirection.RT, onClick = { direction = ChainageDirection.RT }, label = { Text("RT · นับลด") })
            }
            Text(voiceModeLabel(voice), fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(voice == VoiceMode.THAI, { voice = VoiceMode.THAI }, label = { Text("ไทย") })
                FilterChip(voice == VoiceMode.ENGLISH, { voice = VoiceMode.ENGLISH }, label = { Text("English") })
                FilterChip(voice == VoiceMode.OFF, { voice = VoiceMode.OFF }, label = { Text("ปิดเสียง") })
            }
            HorizontalDivider()
            MapsKeyField()
            HorizontalDivider()
            AboutUpdate()
        }
    }, confirmButton = { TextButton({ onSave(StartChainageConfig(startMeters, direction), voice) }) { Text("บันทึก") } }, dismissButton = { TextButton(onDismiss) { Text("ยกเลิก") } })
}

@Composable
private fun MapsKeyField() {
    val context = LocalContext.current
    var key by remember { mutableStateOf(com.patipan.tripmap.MapsKey.get(context)) }
    OutlinedTextField(
        key, { key = it.trim().take(60) }, Modifier.fillMaxWidth(),
        label = { Text("Google Maps API Key") },
        supportingText = { Text("ขึ้นต้น AIza… แล้วกดบันทึกคีย์ จากนั้นปิดแอปแล้วเปิดใหม่") },
        singleLine = true
    )
    OutlinedButton({
        if (!com.patipan.tripmap.MapsKey.looksValid(key)) {
            Toast.makeText(context, "รูปแบบคีย์ไม่ถูกต้อง (ต้องขึ้นต้น AIza ยาว 39 ตัว)", Toast.LENGTH_LONG).show()
        } else {
            com.patipan.tripmap.MapsKey.save(context, key)
            Toast.makeText(context, "บันทึกคีย์แล้ว — ปิดแอปแล้วเปิดใหม่เพื่อให้แผนที่ใช้คีย์นี้", Toast.LENGTH_LONG).show()
        }
    }, Modifier.fillMaxWidth()) { Text("บันทึกคีย์แผนที่") }
}

@Composable
private fun AboutUpdate() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val update by UpdateChecker.update.collectAsState()
    var checking by remember { mutableStateOf(false) }
    Text("เวอร์ชันที่ติดตั้ง: build ${UpdateChecker.installedBuild(context)}", style = MaterialTheme.typography.bodySmall)
    val u = update
    if (u != null) {
        Button({ context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u.apkUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, Modifier.fillMaxWidth()) {
            Text("มีเวอร์ชันใหม่ (build ${u.build}) — แตะเพื่อดาวน์โหลดและติดตั้ง")
        }
    } else {
        OutlinedButton({
            checking = true
            scope.launch {
                val r = UpdateChecker.check(context)
                checking = false
                Toast.makeText(context, when (r) {
                    UpdateChecker.Result.ERROR -> "เช็คอัพเดตไม่ได้ ตรวจสอบอินเทอร์เน็ต"
                    UpdateChecker.Result.LATEST -> "เป็นเวอร์ชันล่าสุดแล้ว"
                    UpdateChecker.Result.NEW -> "มีเวอร์ชันใหม่"
                }, Toast.LENGTH_SHORT).show()
            }
        }, Modifier.fillMaxWidth(), enabled = !checking) { Text(if (checking) "กำลังเช็ค…" else "เช็คอัพเดต") }
    }
}

@Composable
private fun MapsDiagnosticsDialog(context: Context, onDismiss: () -> Unit) {
    val sha1 = remember { AppDiagnostics.signingSha1(context) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Info, null) },
        title = { Text("ตรวจสอบ Google Maps") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("นำค่า 2 รายการนี้ไปใส่ใน Google Cloud Console ให่ตรงทุกตัว")
                Text("Package name", style = MaterialTheme.typography.labelSmall)
                Text(context.packageName, fontWeight = FontWeight.SemiBold)
                Text("SHA-1 ของแอปที่ติดตั้ง", style = MaterialTheme.typography.labelSmall)
                Text(sha1, fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("ปิด") } }
    )
}

/** ชั้นโปร่งใสทับแผนที่ตอนล็อก: ลากนิ้ววาดเส้นต่อเนื่องได้ (แตะ = เพิ่มจุดเดียว) */
@Composable
private fun FreehandLayer(camera: CameraPositionState, onPoint: (LatLng) -> Unit) {
    val current by rememberUpdatedState(onPoint)
    val minStepPx = with(LocalDensity.current) { 10.dp.toPx() }
    fun toLatLng(o: androidx.compose.ui.geometry.Offset) = camera.projection?.fromScreenLocation(android.graphics.Point(o.x.toInt(), o.y.toInt()))
    Box(
        Modifier.fillMaxSize()
            .pointerInput(camera) { detectTapGestures { o -> toLatLng(o)?.let(current) } }
            .pointerInput(camera) {
                var last: androidx.compose.ui.geometry.Offset? = null
                detectDragGestures(
                    onDragStart = { o -> last = o; toLatLng(o)?.let(current) },
                    onDragEnd = { last = null }, onDragCancel = { last = null }
                ) { change, _ ->
                    change.consume()
                    val l = last
                    if (l == null || (change.position - l).getDistance() >= minStepPx) { last = change.position; toLatLng(change.position)?.let(current) }
                }
            }
    )
}

/** ปุ่มแม่กุญแจ: ล็อกแผนที่ไม่ให้ขยับ เพื่อใช้นิ้วลากวาดทางแยก */
@Composable
private fun MapLockButton(locked: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (locked) Surface(shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = 0.94f), shadowElevation = 3.dp) {
            Text("ล็อกแล้ว · ลากนิ้ววาดทางแยก", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, color = Color(0xFFD32F2F))
        }
        FloatingActionButton(onClick = onToggle, modifier = Modifier.size(48.dp), containerColor = if (locked) Color(0xFFD32F2F) else Color.White) {
            Icon(if (locked) Icons.Default.Lock else Icons.Default.LockOpen, if (locked) "ปลดล็อกแผนที่" else "ล็อกแผนที่", tint = if (locked) Color.White else Color(0xFF2C2C2B))
        }
    }
}

/** เลือกด้านของป้าย กม. — LT ใช้สีเดิม, RT เป็นสีแดง */
@Composable
private fun LabelSideDialog(label: String, current: ChainageDirection, moved: Boolean, onPick: (ChainageDirection) -> Unit, onResetPosition: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("เลือกด้านของป้าย", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(current == ChainageDirection.LT, { onPick(ChainageDirection.LT) }, label = { Text("LT", fontWeight = FontWeight.Bold) })
                    FilterChip(current == ChainageDirection.RT, { onPick(ChainageDirection.RT) }, label = { Text("RT", fontWeight = FontWeight.Bold, color = Color(0xFFD62828)) })
                }
                if (moved) TextButton(onResetPosition) { Text("คืนตำแหน่งป้ายเดิม") }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("ปิด") } }
    )
}

/** แถบปุ่มทรงแคปซูลด้านล่าง (แบบ Google Maps) */
@Composable
private fun PillBar(content: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content
        )
    }
}

@Composable
private fun Pill(label: String, icon: ImageVector, modifier: Modifier = Modifier, filled: Boolean = false, danger: Boolean = false, selected: Boolean = false, onClick: () -> Unit) {
    val container = when {
        danger -> MaterialTheme.colorScheme.error
        filled -> Color(0xFF34788A)
        selected -> Color(0xFFBDE9F7)
        else -> Color(0xFFDDF4FC)
    }
    val onContainer = if (filled || danger) Color.White else Color(0xFF1F4A57)
    Surface(modifier.height(48.dp).clickable(onClick = onClick), shape = RoundedCornerShape(50), color = container) {
        Row(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = onContainer)
            Spacer(Modifier.width(6.dp))
            Text(label, color = onContainer, fontWeight = if (selected || filled) FontWeight.Bold else FontWeight.Medium, maxLines = 1, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun ShareButton(onClick: () -> Unit, icon: ImageVector, label: String, modifier: Modifier = Modifier, filled: Boolean = false) {
    val content: @Composable RowScope.() -> Unit = {
        Icon(icon, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
    val padding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    if (filled) Button(onClick = onClick, modifier = modifier, contentPadding = padding, content = content)
    else OutlinedButton(onClick = onClick, modifier = modifier, contentPadding = padding, content = content)
}

// ════════════════════════════════════════════════════════════
//  แผนที่ (หน้าเดินทาง)
// ════════════════════════════════════════════════════════════

@Composable
private fun RealtimeMap(
    points: List<TrackPoint>,
    junctions: List<JunctionPoint>,
    roadSegments: List<RoadSegment> = emptyList(),
    locationGranted: Boolean,
    isTracking: Boolean,
    config: StartChainageConfig,
    drawMode: Boolean = false,
    /** กำลังวาดทางแยก: ซ่อนแผงชิป/สไลด์ด้านล่างทั้งหมด ให้แผนที่ใช้พื้นที่เต็ม */
    branchTool: Boolean = false,
    layerState: MapLayerState = MapLayerState(),
    bottomInset: Dp = 12.dp,
    topInset: Dp = 0.dp,
    detailMode: Boolean = false,
    branchDraft: List<LatLng> = emptyList(),
    onMapTap: (LatLng) -> Unit = {},
    onJunctionTap: (JunctionPoint) -> Unit = {},
    onAddJunction: (JunctionPoint) -> Unit = {},
    onRemoveJunction: (Long) -> Unit = {},
    onSegmentTap: (RoadSegment) -> Unit = {}
) {
    val polylinePoints = remember(points) { decimatePoints(points) }
    val coordinates = remember(polylinePoints) { polylinePoints.map { LatLng(it.latitude, it.longitude) } }
    val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(LatLng(13.7563, 100.5018), 11f) }
    var mapLoaded by remember { mutableStateOf(false) }
    var follow by remember { mutableStateOf(true) }
    var headingUp by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) } // ล็อกแผนที่ในโหมดวาด
    LaunchedEffect(drawMode) { if (!drawMode) locked = false }
    LaunchedEffect(locked) { if (locked) follow = false }
    // ปุ่มรีเซ็ต: ซ่อนเส้นน้ำเงินที่ผ่านมา (ข้อมูลทริปยังอยู่ครบสำหรับบันทึก/export); เริ่มทริปใหม่ → รีเซ็ตเอง
    var trailFrom by remember(points.firstOrNull()?.timestamp) { mutableIntStateOf(0) }
    val trailCoordinates = remember(points, trailFrom) { decimatePoints(points.drop(trailFrom.coerceAtMost(points.size))).map { LatLng(it.latitude, it.longitude) } }
    var savedBearing by remember { mutableStateOf<Float?>(null) }
    var heading by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pendingJunctionLatLng by remember { mutableStateOf<LatLng?>(null) }
    val maxChainage = remember(points) { points.maxOfOrNull { it.chainageMeters.toFloat() } ?: 0f }

    val interval = if (detailMode) 100 else 1_000
    val markers = remember(points, interval, config, layerState.showChainage) {
        if (layerState.showChainage) chainageMarkers(points, interval, config) else emptyList()
    }
    val segmentLines = remember(points, roadSegments, layerState.showSegments) {
        if (!layerState.showSegments) return@remember emptyList()
        roadSegments.mapNotNull { seg ->
            val lo = seg.startChainageMeters.toDouble()
            val hi = seg.endChainageMeters.toDouble()
            val slice = sliceByChainage(points, lo, hi)
            if (slice.size < 2) return@mapNotNull null
            val coords = decimatePoints(slice).map { p -> LatLng(p.latitude, p.longitude) }
            seg to coords
        }
    }

    LaunchedEffect(points.size) { headingOf(points)?.let { heading = it } }
    LaunchedEffect(camera.isMoving) { if (camera.isMoving && camera.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE) follow = false }
    // ติดตามแบบ Google Maps: หมุนแผนที่ตามทิศที่วิ่ง (headingUp) หรือหันเหนือขึ้นบน (กดเข็มทิศ)
    val trackBearing = if (headingUp && !drawMode) heading else 0f
    LaunchedEffect(mapLoaded, points.size, follow, trackBearing, isTracking) {
        // ตามเฉพาะตอนกำลังบันทึกทริป — ทริปที่จบแล้วยังค้างจุดเก่าอยู่ใน state จึงห้ามดึงกล้องกลับไปจุดนั้น
        val last = points.lastOrNull()
        if (mapLoaded && follow && isTracking && last != null) {
            camera.animate(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(last.latitude, last.longitude)).zoom(18f).bearing(trackBearing).tilt(0f).build()), 500)
        }
    }

    Box(Modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = camera,
            properties = MapProperties(isMyLocationEnabled = locationGranted),
            uiSettings = MapUiSettings(myLocationButtonEnabled = false, zoomControlsEnabled = false, scrollGesturesEnabled = !locked, zoomGesturesEnabled = !locked, rotationGesturesEnabled = !locked, tiltGesturesEnabled = !locked),
            onMapLoaded = { mapLoaded = true },
            onMapClick = { latLng -> if (drawMode) onMapTap(latLng) else follow = false },
            onMapLongClick = { latLng -> pendingJunctionLatLng = latLng }
        ) {
            if (trailCoordinates.size > 1) {
                Polyline(points = trailCoordinates, color = if (layerState.showCenterline) Color(0xFF2783DE) else Color(0xFF9AA7B5), width = 12f, zIndex = 10f, geodesic = true)
            }
            segmentLines.forEach { (seg, coords) ->
                Polyline(points = coords, color = aciColor(seg.colorIndex), width = 18f, zIndex = 12f, geodesic = true)
                val mid = pointAtChainage(points, (seg.startChainageMeters + seg.endChainageMeters) / 2.0)
                mid?.let { p ->
                    Marker(
                        state = remember(p) { MarkerState(LatLng(p.latitude, p.longitude)) },
                        title = seg.name.ifBlank { "ช่วง ${chainageLabel(config.displayMeters(seg.startChainageMeters.toDouble()), config.direction)}" },
                        snippet = "${seg.attributes().summary()} · ${seg.lengthMeters} ม.",
                        icon = BitmapDescriptorFactory.defaultMarker(aciHue(seg.colorIndex)),
                        zIndex = 16f,
                        onClick = { onSegmentTap(seg); true }
                    )
                }
            }

            junctions.filter { it.path.size >= 2 }.forEach { j ->
                Polyline(points = j.path.map { LatLng(it.lat, it.lng) }, color = Color(0xFF00B8D4), width = 14f, zIndex = 14f, geodesic = true)
            }
            if (branchDraft.size >= 2) Polyline(points = listOf(branchDraft.first(), branchDraft.last()), color = Color(0xFFF2A03D), width = 14f, zIndex = 30f, geodesic = true)
            listOfNotNull(branchDraft.firstOrNull(), branchDraft.lastOrNull()).forEach { Circle(center = it, radius = 1.5, fillColor = Color(0xFFF2A03D), strokeColor = Color.White, strokeWidth = 3f, zIndex = 31f) }

            markers.forEachIndexed { index, marker ->
                val labelText = chainageLabel(marker.displayMeters, config.direction)
                val above = index % 2 == 0
                Marker(
                    state = remember(marker.point) { MarkerState(LatLng(marker.point.latitude, marker.point.longitude)) },
                    title = labelText,
                    icon = remember(labelText, above) { chainageIconCached(labelText, above) },
                    anchor = androidx.compose.ui.geometry.Offset(0.5f, 0.5f),
                    zIndex = 15f
                )
            }
            if (layerState.showJunctions) junctions.forEach { junction ->
                if (junction.type == JunctionType.DRAWN) { DrawnLineMarker(junction, onJunctionTap); return@forEach }
                val attrs = junction.effective(roadSegments)
                Marker(
                    state = remember(junction.id) { MarkerState(LatLng(junction.latitude, junction.longitude)) },
                    title = junctionLabel(junction),
                    snippet = "${chainageLabel(config.displayMeters(junction.nearestChainageMeters), config.direction)} · ${attrs.summary()}",
                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE),
                    zIndex = 18f,
                    onClick = { onJunctionTap(junction); true }
                )
            }
            coordinates.lastOrNull()?.takeIf { isTracking }?.let {
                Marker(
                    state = remember(it) { MarkerState(it) },
                    title = "ตำแหน่ง Real-time",
                    icon = remember { arrowIcon() },
                    flat = true, rotation = heading,
                    anchor = androidx.compose.ui.geometry.Offset(0.5f, 0.5f),
                    zIndex = 20f
                )
            }
        }

        if (drawMode && locked) FreehandLayer(camera) { onMapTap(it) }
        if (drawMode) MapLockButton(locked, { locked = !locked }, Modifier.align(Alignment.TopEnd).padding(top = topInset + 8.dp, end = 12.dp))
        // ปุ่มลอยมุมขวาล่าง เหนือแผงด้านล่างพอดี (bottomInset วัดจากความสูงจริง) ขนาดเท่ากันทั้ง 3 ปุ่ม
        val northUp = camera.position.bearing.let { it < 1f || it > 359f }
        fun recenter() {
            follow = true
            val last = points.lastOrNull()
            if (isTracking && last != null) {
                scope.launch { camera.animate(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(last.latitude, last.longitude)).zoom(18f).bearing(trackBearing).tilt(0f).build()), 400) }
            } else if (locationGranted) {
                // ไม่ได้บันทึกทริป → ไปตำแหน่งจริงของเครื่องตอนนี้ (ขอตำแหน่งใหม่ ไม่ใช้จุดสุดท้ายของทริปเก่า)
                @android.annotation.SuppressLint("MissingPermission")
                fun goToDevice() {
                    val client = com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(context)
                    fun move(loc: android.location.Location) { scope.launch { camera.animate(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(loc.latitude, loc.longitude)).zoom(18f).bearing(0f).build()), 400) } }
                    client.getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, null).addOnSuccessListener { fresh ->
                        if (fresh != null) move(fresh) else client.lastLocation.addOnSuccessListener { it?.let(::move) }
                    }
                }
                goToDevice()
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = bottomInset + 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // เข็มทิศ: แตะ = หันทิศเหนือขึ้นบน (ปุ่มเปลี่ยนเป็นตัว N), แตะ N = กลับมุมมองเดิม (เหมือน Google Maps)
            FloatingActionButton(
                onClick = {
                    val newBearing = if (northUp) { headingUp = true; savedBearing ?: heading }
                    else { savedBearing = camera.position.bearing; headingUp = false; 0f }
                    scope.launch { camera.animate(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(camera.position).bearing(newBearing).build()), 300) }
                },
                modifier = Modifier.size(48.dp),
                containerColor = Color.White
            ) {
                if (northUp) Text("N", fontWeight = FontWeight.Bold, color = Color(0xFFD32F2F), style = MaterialTheme.typography.titleMedium)
                else Icon(Icons.Default.Explore, "เข็มทิศ", Modifier.rotate(-camera.position.bearing), tint = Color(0xFFD32F2F))
            }
            // รีเซ็ต: เส้นน้ำเงินหาย แล้วกลับมาที่ตำแหน่งปัจจุบัน
            FloatingActionButton(
                onClick = { trailFrom = points.size; recenter() },
                modifier = Modifier.size(48.dp),
                containerColor = Color.White
            ) { Icon(Icons.Default.Replay, "รีเซ็ตเส้นและกลับตำแหน่งปัจจุบัน", tint = Color(0xFF2783DE)) }
            // กลับตำแหน่งปัจจุบัน: ไอคอนทึบ = กำลังตามอยู่, โปร่ง = เลื่อนแผนที่ออกมาแล้ว
            FloatingActionButton(
                onClick = { recenter() },
                modifier = Modifier.size(48.dp),
                containerColor = Color.White
            ) { Icon(if (follow) Icons.Default.MyLocation else Icons.Default.LocationSearching, "กลับตำแหน่งปัจจุบัน", tint = Color(0xFF2783DE)) }
        }
    }

    pendingJunctionLatLng?.let { latLng ->
        AddJunctionDialog(
            suggested = guessJunctionSide(points, latLng.latitude, latLng.longitude),
            onDismiss = { pendingJunctionLatLng = null },
            onConfirm = { type, side ->
                onAddJunction(JunctionPoint(
                    id = System.nanoTime(),
                    latitude = latLng.latitude,
                    longitude = latLng.longitude,
                    type = type, side = side,
                    source = JunctionSource.MANUAL,
                    nearestChainageMeters = nearestChainageMeters(points, latLng.latitude, latLng.longitude)
                ))
                pendingJunctionLatLng = null
            }
        )
    }
}

@Composable
/** หมุดกลางเส้นที่ผู้ใช้ลากวาด — แตะเพื่อลบ (เส้นที่วาดไม่ใช่ทางแยกจึงไม่มีหมุดทางแยก) */
@Composable
private fun DrawnLineMarker(junction: JunctionPoint, onTap: (JunctionPoint) -> Unit) {
    val a = junction.path.first(); val b = junction.path.last()
    Marker(
        state = remember(junction.id) { MarkerState(LatLng((a.lat + b.lat) / 2, (a.lng + b.lng) / 2)) },
        title = "เส้นที่วาด", snippet = "แตะเพื่อลบ",
        icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_CYAN),
        zIndex = 17f,
        onClick = { onTap(junction); true }
    )
}

@Composable
private fun DeleteJunctionDialog(junction: JunctionPoint, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(if (junction.type == JunctionType.DRAWN) "ลบเส้นที่วาดนี้ใช่ไหม" else "ลบจุดทางแยกนี้ใช่ไหม") },
        text = { Text("${junctionLabel(junction)} — ${if (junction.source == JunctionSource.OSM) "ดึงมาจาก OSM" else "ระบุเอง"}") },
        confirmButton = { TextButton(onConfirm) { Text("ลบ", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss) { Text("ยกเลิก") } }
    )
}

/** แตะค้างบนแผนที่ → เลือกชนิด+ด้านได้ในการแตะครั้งเดียว (ปุ่มใหญ่ ไม่ต้องกด "บันทึก") ปุ่มด้านที่เดาจากตำแหน่งที่แตะจะเด่นกว่า */
@Composable
private fun AddJunctionDialog(suggested: JunctionSide?, onDismiss: () -> Unit, onConfirm: (JunctionType, JunctionSide) -> Unit) {
    @Composable
    fun Pick(label: String, type: JunctionType, side: JunctionSide, modifier: Modifier, highlight: Boolean = false) {
        val click = { onConfirm(type, side) }
        if (highlight) Button(click, modifier.height(56.dp)) { Text(label) }
        else OutlinedButton(click, modifier.height(56.dp)) { Text(label) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("เพิ่มทางแยก — แตะเลือกได้เลย") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when (suggested) {
                        JunctionSide.LEFT -> "แนะนำ: ด้านซ้าย (ดูจากตำแหน่งที่แตะ)"
                        JunctionSide.RIGHT -> "แนะนำ: ด้านขวา (ดูจากตำแหน่งที่แตะ)"
                        else -> "ด้านซ้าย/ขวาเทียบทิศทางเดินทาง"
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("3 แยก", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pick("◀ แยกซ้าย", JunctionType.THREE_WAY, JunctionSide.LEFT, Modifier.weight(1f), suggested == JunctionSide.LEFT)
                    Pick("แยกขวา ▶", JunctionType.THREE_WAY, JunctionSide.RIGHT, Modifier.weight(1f), suggested == JunctionSide.RIGHT)
                }
                Pick("✚ 4 แยก (ทั้งสองด้าน)", JunctionType.FOUR_WAY, JunctionSide.BOTH, Modifier.fillMaxWidth())
                Text("ทางตัวที", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pick("◀ ตัวที ซ้าย", JunctionType.T, JunctionSide.LEFT, Modifier.weight(1f), suggested == JunctionSide.LEFT)
                    Pick("ตัวที ขวา ▶", JunctionType.T, JunctionSide.RIGHT, Modifier.weight(1f), suggested == JunctionSide.RIGHT)
                }
                Pick("กลับซ้าย", JunctionType.LEFT_TURN, JunctionSide.LEFT, Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text("ยกเลิก") } }
    )
}

private fun junctionLabel(junction: JunctionPoint): String {
    val sideLabel = when (junction.side) {
        JunctionSide.LEFT -> "ซ้าย"; JunctionSide.RIGHT -> "ขวา"; JunctionSide.BOTH -> "ทั้งสองด้าน"
    }
    return "${junction.type.label()} ($sideLabel)"
}

private fun shareCurrent(context: Context, state: TrackingState, format: ReportFormat, selection: ExportSelection = ExportSelection(), preview: Boolean = false) {
    if (format == ReportFormat.DXF && state.points.size < 2) {
        Toast.makeText(context, "ต้องเดินอย่างน้อย 2 จุดก่อน จึงจะ Export DXF ได้", Toast.LENGTH_LONG).show()
        return
    }
    val start = state.startedAt ?: System.currentTimeMillis()
    TripReportExporter.share(context, TripReport(
        start, System.currentTimeMillis() - start,
        state.chainageMeters, state.traveledDistanceMeters, state.points,
        startChainage = state.startChainage,
        junctions = state.junctions,
        roadSegments = state.roadSegments,
        selection = selection
    ), format, preview)
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier, hud: Boolean = false) {
    if (hud) {
        HudSurface(modifier) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(value, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    } else {
        Column(modifier) {
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            Text(value, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

// ════════════════════════════════════════════════════════════
// ตัวช่วย
// ════════════════════════════════════════════════════════════

data class ChainageMarker(val routeMeters: Int, val displayMeters: Int, val point: TrackPoint)

private fun chainageMarkers(points: List<TrackPoint>, interval: Int = 100, config: StartChainageConfig = StartChainageConfig(), selectedKm: Int? = null, shifts: Map<Int, Double> = emptyMap()): List<ChainageMarker> {
    if (points.isEmpty()) return emptyList()
    val forward = mutableListOf(points.first())
    var maximum = points.first().chainageMeters
    points.drop(1).forEach { if (it.chainageMeters > maximum + 1) { forward += it; maximum = it.chainageMeters } }
    val result = mutableListOf<ChainageMarker>()
    val end = floor(maximum / 100).toInt() * 100
    var idx = 0
    for (meters in 0..end step interval) {
        if (selectedKm != null && meters / 1000 != selectedKm) continue
        // ป้ายที่ลากย้าย: วางที่ระยะใหม่ แต่ข้อความยังเป็นของ กม. เดิม
        val target = shifts[meters] ?: meters.toDouble()
        if (target != meters.toDouble()) idx = forward.indexOfFirst { it.chainageMeters >= target }.let { if (it < 0) forward.lastIndex else it }
        else { if (idx > 0 && forward[idx - 1].chainageMeters >= meters) idx = 0; while (idx < forward.lastIndex && forward[idx].chainageMeters < meters) idx++ }
        val b = forward[idx]
        val a = if (idx > 0) forward[idx - 1] else b
        // แทรกค่าระหว่างจุด GPS สองจุด ป้ายจะได้ตรงตำแหน่ง กม. จริง แม้สัญญาณขาดช่วงยาว
        val span = b.chainageMeters - a.chainageMeters
        val t = if (span > 0.0) ((target - a.chainageMeters) / span).coerceIn(0.0, 1.0) else 0.0
        val at = b.copy(
            latitude = a.latitude + (b.latitude - a.latitude) * t,
            longitude = a.longitude + (b.longitude - a.longitude) * t,
            chainageMeters = target
        )
        result += ChainageMarker(meters, config.displayMeters(meters.toDouble()), at)
    }
    return result
}

private fun decimatePoints(points: List<TrackPoint>, maxPoints: Int = 600): List<TrackPoint> {
    if (points.size <= maxPoints) return points
    val step = ((points.size + maxPoints - 1) / maxPoints).coerceAtLeast(1)
    val out = ArrayList<TrackPoint>(maxPoints + 1)
    var i = 0
    while (i < points.size) { out.add(points[i]); i += step }
    val last = points[points.size - 1]
    if (out[out.size - 1] !== last) out.add(last)
    return out
}

private val chainageIconCache = object : LinkedHashMap<String, com.google.android.gms.maps.model.BitmapDescriptor>(128, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, com.google.android.gms.maps.model.BitmapDescriptor>) = size > 256
}

/** ลูกศรตำแหน่งปัจจุบัน ชี้ขึ้น (เหนือ) ที่มุม 0 — Marker หมุนตามทิศวิ่งเอง */
private fun arrowIcon(): com.google.android.gms.maps.model.BitmapDescriptor {
    val size = 96
    val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val path = android.graphics.Path().apply { moveTo(48f, 6f); lineTo(86f, 88f); lineTo(48f, 68f); lineTo(10f, 88f); close() }
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.style = android.graphics.Paint.Style.FILL; paint.color = android.graphics.Color.rgb(39, 131, 222); canvas.drawPath(path, paint)
    paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = 6f; paint.strokeJoin = android.graphics.Paint.Join.ROUND
    paint.color = android.graphics.Color.WHITE; canvas.drawPath(path, paint)
    return BitmapDescriptorFactory.fromBitmap(bitmap)
}

private fun chainageIconCached(label: String, above: Boolean, red: Boolean = false): com.google.android.gms.maps.model.BitmapDescriptor =
    synchronized(chainageIconCache) { chainageIconCache.getOrPut("$label|${if (above) "a" else "b"}|${if (red) "r" else "n"}") { chainageIcon(label, above, red) } }

private fun chainageIcon(label: String, above: Boolean, red: Boolean = false): com.google.android.gms.maps.model.BitmapDescriptor {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.textSize = 28f; paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
    val width = (paint.measureText(label) + 30).toInt().coerceAtLeast(140)
    val bitmap = android.graphics.Bitmap.createBitmap(width, 94, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    paint.color = android.graphics.Color.rgb(30, 101, 170); paint.strokeWidth = 3f
    val lineY = if (above) 72f else 22f
    canvas.drawLine(width / 2f, lineY, width / 2f, if (above) 92f else 2f, paint)
    paint.color = android.graphics.Color.WHITE; canvas.drawRoundRect(2f, if (above) 2f else 42f, width - 2f, if (above) 52f else 92f, 10f, 10f, paint)
    paint.style = android.graphics.Paint.Style.STROKE; paint.color = android.graphics.Color.rgb(30, 101, 170); canvas.drawRoundRect(2f, if (above) 2f else 42f, width - 2f, if (above) 52f else 92f, 10f, 10f, paint)
    paint.style = android.graphics.Paint.Style.FILL; paint.color = if (red) android.graphics.Color.rgb(214, 40, 40) else android.graphics.Color.rgb(18, 77, 130)
    canvas.drawText(label, 15f, if (above) 36f else 76f, paint)
    return BitmapDescriptorFactory.fromBitmap(bitmap)
}

private fun chainageLabel(meters: Int, direction: ChainageDirection? = null): String {
    val safe = meters.coerceAtLeast(0)
    return "กม.${safe / 1000}+${(safe % 1000).toString().padStart(3, '0')}" + if (direction == null) "" else " ${direction.name}"
}

private fun durationText(milliseconds: Long): String {
    val totalSeconds = milliseconds / 1000
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun aciColor(index: Int) = when (index % 8) {
    1 -> Color(0xFFDE4B45)
    2 -> Color(0xFFE8963D)
    3 -> Color(0xFFD9B23C)
    4 -> Color(0xFF2D865E)
    5 -> Color(0xFF2783DE)
    6 -> Color(0xFF8E5BC4)
    7 -> Color(0xFF8A939F)
    else -> Color(0xFF4A545F)
}

private fun aciHue(index: Int) = when (index % 8) {
    1 -> BitmapDescriptorFactory.HUE_RED
    2 -> BitmapDescriptorFactory.HUE_ORANGE
    3 -> BitmapDescriptorFactory.HUE_YELLOW
    4 -> BitmapDescriptorFactory.HUE_GREEN
    5 -> BitmapDescriptorFactory.HUE_AZURE
    6 -> BitmapDescriptorFactory.HUE_VIOLET
    7 -> BitmapDescriptorFactory.HUE_CYAN
    else -> BitmapDescriptorFactory.HUE_ROSE
}

// ════════════════════════════════════════════════════════════
//  ประวัติ
// ════════════════════════════════════════════════════════════

@Composable
private fun HistoryScreen(
    modifier: Modifier,
    trips: List<TripEntity>,
    onOpen: (Long) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onImportTripFile: () -> Unit,
    importMessage: String?,
    clearImportMessage: () -> Unit
) {
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ประวัติทริป", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = onImportTripFile) {
                Icon(Icons.Default.FileOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("นำเข้า")
            }
        }
        importMessage?.let {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(clearImportMessage) { Text("ปิด") }
                }
            }
        }
        if (trips.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("ยังไม่มีทริปที่บันทึก", color = Color.Gray) }
        } else {
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(trips, key = { it.id }) { trip -> HistoryTripItem(trip, onOpen, onRename, onDelete) }
            }
        }
    }
}

@Composable
private fun HistoryTripItem(trip: TripEntity, onOpen: (Long) -> Unit, onRename: (Long, String) -> Unit, onDelete: (Long) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable { onOpen(trip.id) }) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Route, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tripDisplayName(trip), fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(SimpleDateFormat("d MMM yyyy, HH:mm", Locale("th", "TH")).format(Date(trip.startedAt)), style = MaterialTheme.typography.labelSmall)
                Text("ระยะสุทธิ %.2f กม. • รวม %.2f กม.".format(trip.netDistanceMeters / 1000, trip.traveledDistanceMeters / 1000), style = MaterialTheme.typography.bodySmall)
            }
            Box {
                IconButton({ menuOpen = true }) { Icon(Icons.Default.MoreVert, "เมนูทริป") }
                DropdownMenu(menuOpen, { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("แก้ไขชื่อ") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menuOpen = false; renameOpen = true })
                    DropdownMenuItem(text = { Text("ลบทริป", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }, onClick = { menuOpen = false; deleteOpen = true })
                }
            }
        }
    }
    if (renameOpen) RenameTripDialog(trip, { renameOpen = false }) { onRename(trip.id, it); renameOpen = false }
    if (deleteOpen) DeleteTripDialog(trip, { deleteOpen = false }) { onDelete(trip.id); deleteOpen = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryDetailScreen(
    data: TripWithPoints,
    onBack: () -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
    onDeleteJunction: (Long, Long) -> Unit,
    onAddJunction: (Long, JunctionPoint) -> Unit,
    onUpdateJunction: (Long, JunctionPoint) -> Unit,
    onSaveSegment: (Long, RoadSegment) -> Unit,
    onDeleteSegment: (Long, Long) -> Unit,
    onSaveTripFile: (Long, String) -> Unit,
    onSaveLabelAdjust: (Long, Map<Int, Double>, Set<Int>) -> Unit
) {
    val context = LocalContext.current
    val trip = data.trip
    val labelShifts = remember(trip.labelShifts) { parseLabelShifts(trip.labelShifts) }
    val labelFlips = remember(trip.labelShifts) { parseLabelFlips(trip.labelShifts) }
    val tripConfig = StartChainageConfig(trip.startChainageMeters, if (trip.chainageDirection == ChainageDirection.RT.name) ChainageDirection.RT else ChainageDirection.LT)
    val points = remember(data.points) { data.points.sortedBy { it.sequence }.map { TrackPoint(it.latitude, it.longitude, it.accuracyMeters, it.timestamp, it.chainageMeters) } }
    val junctions = remember(data.junctions) { data.junctions.map { it.toDomain() } }
    val segments = remember(data.roadSegments) { data.roadSegments.map { it.toDomain() }.sortedByRange() }
    val maxRoute = points.maxOfOrNull { it.chainageMeters } ?: 0.0

    var renameOpen by remember(trip.id) { mutableStateOf(false) }
    var deleteOpen by remember(trip.id) { mutableStateOf(false) }
    var exportOpen by remember(trip.id) { mutableStateOf(false) }
    var editJunction by remember { mutableStateOf<JunctionPoint?>(null) }
    var deleteDrawn by remember { mutableStateOf<JunctionPoint?>(null) }
    var editSegment by remember { mutableStateOf<RoadSegment?>(null) }
    var showSegments by remember { mutableStateOf(true) }

    var drawMode by remember(trip.id) { mutableStateOf(false) }
    var branchDraft by remember(trip.id) { mutableStateOf<List<LatLng>>(emptyList()) }
    BackHandler(enabled = drawMode) {
        if (branchDraft.isNotEmpty()) branchDraft = emptyList() else drawMode = false
    }

    val scope = rememberCoroutineScope()
    var infoOpen by remember { mutableStateOf(false) }
    var detailMode by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(tripDisplayName(trip), maxLines = 1) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.Default.ArrowBack, "ย้อนกลับ") } },
            actions = {
                IconButton({ drawMode = !drawMode; branchDraft = emptyList() }) {
                    Icon(
                        if (drawMode) Icons.Default.Edit else Icons.Default.Draw,
                        if (drawMode) "ออกจากโหมดวาด" else "โหมดวาดทางแยก"
                    )
                }
                IconButton({ onSaveTripFile(trip.id, "${safeFileName(tripDisplayName(trip))}.tripmap") }) { Icon(Icons.Default.Save, "บันทึกไฟล์ทริป") }
                IconButton({ renameOpen = true }) { Icon(Icons.Default.Edit, "แก้ไขชื่อ") }
                IconButton({ deleteOpen = true }) { Icon(Icons.Default.Delete, "ลบทริป", tint = MaterialTheme.colorScheme.error) }
            }
        )
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            HistoryMap(
                points, junctions, Modifier.weight(1f), tripConfig,
                roadSegments = segments, showSegments = showSegments,
                drawMode = drawMode, branchTool = drawMode, branchDraft = branchDraft,
                detailMode = detailMode,
                onMapTap = { latLng -> branchDraft = branchDraft + latLng },
                onAddJunction = { onAddJunction(trip.id, it) },
                onDeleteJunction = { onDeleteJunction(trip.id, it) },
                onJunctionTap = { if (it.type == JunctionType.DRAWN) deleteDrawn = it else editJunction = it },
                onSegmentTap = { seg -> editSegment = seg },
                labelShifts = labelShifts, labelFlips = labelFlips,
                onAdjustLabels = { shifts, flips -> onSaveLabelAdjust(trip.id, shifts, flips) }
            )

            if (drawMode) DrawToolBar(
                branchCount = branchDraft.size,
                onUndo = { branchDraft = branchDraft.dropLast(1) },
                onClear = { branchDraft = emptyList() },
                onSave = {
                    drawnLine(points, branchDraft.map { GeoPoint(it.latitude, it.longitude) })?.let {
                        onAddJunction(trip.id, it); branchDraft = emptyList()
                    }
                }
            )

            // โหมดวาด: ซ่อนรายละเอียดทั้งหมด ให้แผนที่ใช้พื้นที่เต็ม เหลือแค่แถบปุ่มด้านล่าง
            if (drawMode) Spacer(Modifier.navigationBarsPadding())
            else {
            // ลูกศรส้ม: แตะเพื่อเปิด/ซ่อนแผงข้อมูล เหมือนหน้าทริป (ปิดไว้ก่อน แผนที่ได้พื้นที่เต็ม)
            Surface(Modifier.fillMaxWidth().clickable { infoOpen = !infoOpen }, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp), shadowElevation = 6.dp) {
                Box(Modifier.fillMaxWidth().height(26.dp), contentAlignment = Alignment.Center) {
                    Icon(if (infoOpen) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp, if (infoOpen) "ซ่อนข้อมูล" else "แสดงข้อมูล", Modifier.size(30.dp), tint = Color(0xFFF2A03D))
                }
            }
            AnimatedVisibility(visible = infoOpen) {
            Column(
                Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailControls(detailMode, { detailMode = it }, drawMode)
                HorizontalDivider()
                Text(SimpleDateFormat("d MMMM yyyy, HH:mm", Locale("th", "TH")).format(Date(trip.startedAt)), fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth()) {
                    Stat("ระยะสุทธิ", "%.2f กม.".format(trip.netDistanceMeters / 1000), Modifier.weight(1f))
                    Stat("เคลื่อนที่รวม", "%.2f กม.".format(trip.traveledDistanceMeters / 1000), Modifier.weight(1f))
                    Stat("เวลา", durationText(trip.durationMillis), Modifier.weight(1f))
                    Stat("ช่วงถนน", "${segments.size}", Modifier.weight(1f))
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ช่วงของถนน (${segments.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    FilterChip(showSegments, { showSegments = !showSegments }, label = { Text("แสดงบนแผนที่", style = MaterialTheme.typography.labelSmall) })
                }
                if (segments.isEmpty()) {
                    Text(
                        "ยังไม่มีข้อมูลช่วงถนน — กดเพิ่มเพื่อกรอกช่วง กม. และค่าเลน/ไหล่ทาง",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    segments.forEach { seg ->
                        Surface(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable { editSegment = seg },
                            shape = RoundedCornerShape(8.dp),
                            color = aciColor(seg.colorIndex).copy(alpha = 0.10f)
                        ) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(10.dp).background(aciColor(seg.colorIndex), RoundedCornerShape(2.dp)))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(seg.name.ifBlank { "ช่วง" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    Text(
                                        "${chainageLabel(tripConfig.displayMeters(seg.startChainageMeters.toDouble()))} – ${chainageLabel(tripConfig.displayMeters(seg.endChainageMeters.toDouble()))} · ${seg.lengthMeters} ม.",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Text(seg.attributes().summary(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                IconButton({ onDeleteSegment(trip.id, seg.id) }) {
                                    Icon(Icons.Default.Delete, "ลบช่วง", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
            }
            }
            // แถบล่างคงที่: เพิ่มช่วง · Export (ซ่อนในโหมดวาด เพราะมีแถบวาดแทน; Save อยู่ที่ไอคอนแผ่นดิสก์ด้านบน)
            if (!drawMode) PillBar {
                Pill("เพิ่มช่วง", Icons.Default.Add, Modifier.weight(1f)) {
                    editSegment = RoadSegment(
                        startChainageMeters = 0,
                        endChainageMeters = (points.maxOfOrNull { it.chainageMeters } ?: 0.0).toInt()
                    )
                }
                Pill("Export", Icons.Default.FileUpload, Modifier.weight(1f), filled = true) { exportOpen = true }
            }
        }
    }

    if (renameOpen) RenameTripDialog(trip, { renameOpen = false }) { onRename(trip.id, it); renameOpen = false }
    if (deleteOpen) DeleteTripDialog(trip, { deleteOpen = false }) { onDelete(trip.id); deleteOpen = false }
    if (exportOpen) ExportDialog(
        points, tripConfig, segments,
        onExport = { sel, fmt, preview ->
            TripReportExporter.share(context, TripReport(
                trip.startedAt, trip.durationMillis, trip.netDistanceMeters, trip.traveledDistanceMeters,
                points, tripDisplayName(trip), tripConfig, junctions,
                roadSegments = segments, selection = sel, labelShifts = labelShifts, labelFlips = labelFlips
            ), fmt, preview)
        },
        onDismiss = { exportOpen = false }
    )

    deleteDrawn?.let { j ->
        DeleteJunctionDialog(j, { deleteDrawn = null }, { onDeleteJunction(trip.id, j.id); deleteDrawn = null })
    }
    editJunction?.let { j ->
        JunctionEditDialog(
            junction = j, segments = segments,
            onDismiss = { editJunction = null },
            onSave = { onUpdateJunction(trip.id, it); editJunction = null },
            onDelete = { onDeleteJunction(trip.id, j.id); editJunction = null }
        )
    }
    editSegment?.let { seg ->
        RoadSegmentDialog(
            segment = seg, config = tripConfig,
            onDismiss = { editSegment = null },
            onSave = { onSaveSegment(trip.id, it); editSegment = null },
            onDelete = { onDeleteSegment(trip.id, seg.id); editSegment = null }
        )
    }
}

@Composable
private fun ExportDialog(
    points: List<TrackPoint>,
    config: StartChainageConfig,
    segments: List<RoadSegment>,
    initialFormat: ReportFormat = ReportFormat.DXF,
    onExport: (ExportSelection, ReportFormat, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val maxRoute = points.maxOfOrNull { it.chainageMeters.toInt() } ?: 0
    // ค่าเริ่มต้น = ช่วงถนนที่ผู้ใช้กำหนดไว้ (ต้นสุด–ท้ายสุด) ถ้ายังไม่มีช่วงถนนก็ทั้งเส้นทาง
    val segLo = segments.minOfOrNull { it.startChainageMeters }?.coerceIn(0, maxRoute)
    val segHi = segments.maxOfOrNull { it.endChainageMeters }?.coerceIn(segLo ?: 0, maxRoute)
    var startText by remember { mutableStateOf(chainageInput(config.displayMeters((segLo ?: 0).toDouble()))) }
    var endText by remember { mutableStateOf(chainageInput(config.displayMeters((segHi ?: maxRoute).toDouble()))) }
    var interval by remember { mutableIntStateOf(1_000) }
    var format by remember { mutableStateOf(initialFormat) }
    val startDisplay = smartChainage(startText).coerceAtLeast(0)
    val endDisplay = smartChainage(endText).coerceAtLeast(0)
    val rawStart = if (config.direction == ChainageDirection.LT) startDisplay - config.meters else config.meters - startDisplay
    val rawEnd = if (config.direction == ChainageDirection.LT) endDisplay - config.meters else config.meters - endDisplay
    val routeStart = minOf(rawStart, rawEnd).coerceIn(0, maxRoute)
    val routeEnd = maxOf(rawStart, rawEnd).coerceIn(routeStart, maxRoute)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("กำหนดช่วงก่อน Export") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("เลือกช่วงหลัก กม. ที่ต้องการส่งออก และเลือกระยะป้าย", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChainageField(startText, { startText = it }, "เริ่ม เช่น 9+500", Modifier.weight(1f))
                    ChainageField(endText, { endText = it }, "ถึง เช่น 12+000", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (segLo != null && segHi != null) FilterChip(
                        routeStart == segLo && routeEnd == segHi,
                        { startText = chainageInput(config.displayMeters(segLo.toDouble())); endText = chainageInput(config.displayMeters(segHi.toDouble())) },
                        label = { Text("ตามช่วงถนน", maxLines = 1) }
                    )
                    FilterChip(
                        routeStart == 0 && routeEnd == maxRoute,
                        { startText = chainageInput(config.displayMeters(0.0)); endText = chainageInput(config.displayMeters(maxRoute.toDouble())) },
                        label = { Text("ทั้งเส้นทาง", maxLines = 1) }
                    )
                }
                Text("ช่วงที่จะ Export: ${chainageLabel(config.displayMeters(routeStart.toDouble()), config.direction)} – ${chainageLabel(config.displayMeters(routeEnd.toDouble()), config.direction)}", style = MaterialTheme.typography.labelMedium)
                if (segments.isNotEmpty()) {
                    Text("รวมช่วงถนน ${segments.size} ช่วงในไฟล์ DXF/KMZ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Text("ระยะป้าย/รายละเอียด", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(interval == 1_000, { interval = 1_000 }, label = { Text("ป้ายทุก 1 กม.", maxLines = 1) })
                    FilterChip(interval == 100, { interval = 100 }, label = { Text("ป้ายทุก 100 ม.", maxLines = 1) })
                }
                Text("รูปแบบ", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ReportFormat.entries.forEach { f ->
                        FilterChip(
                            selected = format == f, onClick = { format = f },
                            label = { Text(f.name, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onExport(ExportSelection(routeStart, routeEnd, interval), format, false)
                onDismiss()
            }, enabled = points.size > 1) { Text("Export") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    onExport(ExportSelection(routeStart, routeEnd, interval), ReportFormat.KMZ, true)
                    onDismiss()
                }, enabled = points.size > 1) { Text("ดูใน Google Earth") }
                TextButton(onDismiss) { Text("ยกเลิก") }
            }
        }
    )
}

/**
 * อ่านเลข กม. ที่ผู้ใช้พิมพ์เป็นเมตรแสดงผล: "1+500" → 1500, "1" → 1000 (เติม +000 ให้), "2500" → 2500 (= 2+500)
 * เลข 1–3 หลักถือเป็น กม. เลข 4 หลักขึ้นไปถือเป็นเมตรรวม
 */
internal fun smartChainage(text: String): Int {
    if ('+' in text) return parseChainageInput(text)
    val d = text.filter(Char::isDigit).take(8)
    val n = d.toIntOrNull() ?: return 0
    return if (d.length <= 3) n * 1000 else n
}

/** กลับจากเลข กม. ที่แสดง เป็นระยะจากจุดเริ่มเส้นทาง (ตรงข้ามกับ StartChainageConfig.displayMeters) */
private fun displayToRoute(display: Int, config: StartChainageConfig): Int =
    if (config.direction == ChainageDirection.LT) display - config.meters else config.meters - display

/**
 * จัดรูปตัวเลขขณะพิมพ์: 1000 → "1+000", 12500 → "12+500"; 1–3 หลักแสดงตามที่พิมพ์ (ยังไม่รู้ว่าเป็น กม. หรือเมตร)
 * ถ้าพิมพ์ "+" เอง และตามด้วย ≤3 หลัก คงไว้ตามนั้น ("1+50" ไม่ถูกตีเป็น 150)
 */
internal fun liveChainage(raw: String): String {
    val clean = raw.filter { it.isDigit() || it == '+' }
    val plus = clean.indexOf('+')
    if (plus >= 0) {
        val left = clean.substring(0, plus).filter(Char::isDigit).take(5)
        val right = clean.substring(plus + 1).filter(Char::isDigit)
        if (right.length <= 3) return "${left.ifEmpty { "0" }}+$right"
    }
    val d = clean.filter(Char::isDigit).take(8)
    return if (d.length >= 4) d.dropLast(3) + "+" + d.takeLast(3) else d
}

/** ช่องกรอก กม.: เห็นเป็น 0+000 ทันทีขณะพิมพ์ และเมื่อออกจากช่องจะเติมให้ครบรูป */
@Composable
private fun ChainageField(text: String, onText: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    var wasFocused by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))) }
    // ค่าเปลี่ยนจากภายนอก (ปุ่มลัดช่วง) → ตามไปด้วย
    if (field.text != text) field = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))
    OutlinedTextField(
        field,
        { input ->
            val formatted = liveChainage(input.text)
            field = androidx.compose.ui.text.input.TextFieldValue(formatted, androidx.compose.ui.text.TextRange(formatted.length))
            onText(formatted)
        },
        modifier.onFocusChanged { f ->
            if (wasFocused && !f.isFocused) onText(chainageInput(smartChainage(text)))
            wasFocused = f.isFocused
        },
        label = { Text(label) }, singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone)
    )
}

private fun chainageInput(meters: Int): String = "${meters / 1000}+${(meters % 1000).toString().padStart(3, '0')}"

private fun parseChainageInput(value: String): Int {
    val v = value.trim().replace("กม.", "")
    val parts = v.split('+')
    return if (parts.size == 2) (parts[0].toIntOrNull() ?: 0) * 1000 + (parts[1].filter(Char::isDigit).toIntOrNull() ?: 0).coerceIn(0, 999)
    else (v.filter(Char::isDigit).toIntOrNull() ?: 0) * 1000
}

@Composable
private fun RenameTripDialog(trip: TripEntity, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by remember(trip.id) { mutableStateOf(trip.name.ifBlank { tripDisplayName(trip) }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("แก้ไขชื่อทริป") },
        text = { OutlinedTextField(value, { value = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("ชื่อทริป") }, singleLine = true, supportingText = { Text("${value.length}/80") }) },
        confirmButton = { TextButton({ onSave(value) }, enabled = value.isNotBlank()) { Text("บันทึก") } },
        dismissButton = { TextButton(onDismiss) { Text("ยกเลิก") } }
    )
}

@Composable
private fun DeleteTripDialog(trip: TripEntity, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("ลบทริปนี้หรือไม่?") },
        text = { Text("${tripDisplayName(trip)} และข้อมูลเส้นทางจะถูกลบถาวร") },
        confirmButton = { TextButton(onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("ลบถาวร") } },
        dismissButton = { TextButton(onDismiss) { Text("ยกเลิก") } }
    )
}

private fun tripDisplayName(trip: TripEntity): String = trip.name.ifBlank {
    "ทริป ${SimpleDateFormat("d MMM yyyy HH:mm", Locale("th", "TH")).format(Date(trip.startedAt))}"
}

@Composable
private fun HistoryMap(
    points: List<TrackPoint>,
    junctions: List<JunctionPoint> = emptyList(),
    modifier: Modifier = Modifier,
    config: StartChainageConfig = StartChainageConfig(),
    roadSegments: List<RoadSegment> = emptyList(),
    showSegments: Boolean = true,
    drawMode: Boolean = false,
    /** กำลังวาดทางแยก: ซ่อนแผงชิป/สไลด์ด้านล่างทั้งหมด ให้แผนที่ใช้พื้นที่เต็ม */
    branchTool: Boolean = false,
    branchDraft: List<LatLng> = emptyList(),
    onMapTap: (LatLng) -> Unit = {},
    onAddJunction: (JunctionPoint) -> Unit = {},
    onDeleteJunction: (Long) -> Unit = {},
    onJunctionTap: (JunctionPoint) -> Unit = {},
    onSegmentTap: (RoadSegment) -> Unit = {},
    detailMode: Boolean = false,
    labelShifts: Map<Int, Double> = emptyMap(),
    labelFlips: Set<Int> = emptySet(),
    /** ปรับป้าย กม. (ลากย้าย/สลับ LT-RT): ส่งค่าทั้งชุดใหม่กลับไปบันทึก */
    onAdjustLabels: (Map<Int, Double>, Set<Int>) -> Unit = { _, _ -> }
) {
    val coordinates = remember(points) { decimatePoints(points).map { LatLng(it.latitude, it.longitude) } }
    val camera = rememberCameraPositionState()
    var mapLoaded by remember { mutableStateOf(false) }
    var pendingAdd by remember { mutableStateOf<LatLng?>(null) }
    var pushOthers by remember { mutableStateOf(true) } // เลื่อนป้ายอื่นตามอัตโนมัติเมื่อลากไปชน
    var sideDialog by remember { mutableStateOf<ChainageMarker?>(null) } // ป๊อปอัปเลือก LT/RT
    var locked by remember { mutableStateOf(false) }
    LaunchedEffect(drawMode) { if (!drawMode) locked = false }
    var pendingDeleteJunction by remember { mutableStateOf<JunctionPoint?>(null) }
    val maxChainage = remember(points) { points.maxOfOrNull { it.chainageMeters.toFloat() } ?: 0f }
    val interval = if (detailMode) 100 else 1_000
    val markers = remember(points, interval, config, labelShifts) { chainageMarkers(points, interval, config, null, labelShifts) }
    val segmentLines = remember(points, roadSegments, showSegments) {
        if (!showSegments) return@remember emptyList()
        roadSegments.mapNotNull { seg ->
            val lo = seg.startChainageMeters.toDouble()
            val hi = seg.endChainageMeters.toDouble()
            val slice = sliceByChainage(points, lo, hi)
            if (slice.size < 2) return@mapNotNull null
            val coords = decimatePoints(slice).map { p -> LatLng(p.latitude, p.longitude) }
            seg to coords
        }
    }

    LaunchedEffect(mapLoaded, coordinates) {
        if (!mapLoaded || coordinates.isEmpty()) return@LaunchedEffect
        if (coordinates.size == 1) camera.animate(CameraUpdateFactory.newLatLngZoom(coordinates.first(), 18f))
        else camera.animate(CameraUpdateFactory.newLatLngBounds(LatLngBounds.builder().apply { coordinates.forEach { include(it) } }.build(), 100))
    }
    Box(modifier) {
        GoogleMap(
            Modifier.fillMaxSize(),
            cameraPositionState = camera,
            uiSettings = MapUiSettings(scrollGesturesEnabled = !locked, zoomGesturesEnabled = !locked, rotationGesturesEnabled = !locked, tiltGesturesEnabled = !locked),
            onMapLoaded = { mapLoaded = true },
            onMapClick = { latLng -> if (drawMode) onMapTap(latLng) },
            onMapLongClick = { pendingAdd = it }
        ) {
            if (coordinates.size > 1) Polyline(points = coordinates, color = Color(0xFF9AA7B5), width = 11f, zIndex = 10f)
            segmentLines.forEach { (seg, coords) ->
                Polyline(points = coords, color = aciColor(seg.colorIndex), width = 17f, zIndex = 12f)
                if (drawMode) {
                    val mid = pointAtChainage(points, (seg.startChainageMeters + seg.endChainageMeters) / 2.0)
                    mid?.let { p ->
                        Marker(
                            state = MarkerState(LatLng(p.latitude, p.longitude)),
                            title = seg.name.ifBlank { "ช่วงถนน" },
                            snippet = seg.attributes().summary(),
                            icon = BitmapDescriptorFactory.defaultMarker(aciHue(seg.colorIndex)),
                            onClick = { onSegmentTap(seg); true }
                        )
                    }
                }
            }
            junctions.filter { it.path.size >= 2 }.forEach { j ->
                Polyline(points = j.path.map { LatLng(it.lat, it.lng) }, color = Color(0xFF00B8D4), width = 14f, zIndex = 14f, geodesic = true)
            }
            if (branchDraft.size >= 2) Polyline(points = listOf(branchDraft.first(), branchDraft.last()), color = Color(0xFFF2A03D), width = 14f, zIndex = 30f, geodesic = true)
            listOfNotNull(branchDraft.firstOrNull(), branchDraft.lastOrNull()).forEach { Circle(center = it, radius = 1.5, fillColor = Color(0xFFF2A03D), strokeColor = Color.White, strokeWidth = 3f, zIndex = 31f) }
            markers.forEach { marker ->
                val flipped = marker.routeMeters in labelFlips
                val side = if (flipped) config.direction.opposite() else config.direction
                val labelText = chainageLabel(marker.displayMeters, side)
                val markerState = remember(marker.point) { MarkerState(LatLng(marker.point.latitude, marker.point.longitude)) }
                var dragFrom by remember(marker.point) { mutableStateOf<LatLng?>(null) }
                // แตะค้างที่ป้าย: ลากไปตามถนน = ย้ายป้าย (ดูดเข้าเส้นทางตอนปล่อย) / ปล่อยโดยไม่ลาก = เด้งป๊อปอัปเลือก LT/RT
                LaunchedEffect(markerState.dragState) {
                    when (markerState.dragState) {
                        DragState.START -> dragFrom = markerState.position
                        DragState.END -> {
                            val from = dragFrom; dragFrom = null
                            val proj = camera.projection
                            val movedFar = if (from != null && proj != null) {
                                val a = proj.toScreenLocation(from); val b = proj.toScreenLocation(markerState.position)
                                Math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()) > 24.0
                            } else true
                            if (!movedFar && from != null) { markerState.position = from; sideDialog = marker }
                            else {
                                val snapped = nearestChainageMeters(points, markerState.position.latitude, markerState.position.longitude)
                                onAdjustLabels(shiftWithPush(markers.map { it.routeMeters }, labelShifts, marker.routeMeters, snapped, pushOthers, maxChainage.toDouble()), labelFlips)
                            }
                        }
                        else -> {}
                    }
                }
                val moved = labelShifts.containsKey(marker.routeMeters)
                Marker(
                    state = markerState,
                    title = labelText,
                    snippet = if (drawMode) "แตะค้างแล้วลาก = ย้ายป้าย · แตะค้างแล้วปล่อย = เลือก LT/RT" else null,
                    draggable = drawMode,
                    icon = remember(labelText, side) { chainageIconCached(labelText, false, red = side == ChainageDirection.RT) },
                    anchor = androidx.compose.ui.geometry.Offset(0.5f, 0.5f),
                    onInfoWindowClick = { if (moved || flipped) onAdjustLabels(labelShifts - marker.routeMeters, labelFlips - marker.routeMeters) }
                )
            }
            junctions.forEach { junction ->
                if (junction.type == JunctionType.DRAWN) { DrawnLineMarker(junction, onJunctionTap); return@forEach }
                Marker(
                    state = remember(junction.id) { MarkerState(LatLng(junction.latitude, junction.longitude)) },
                    title = junctionLabel(junction),
                    snippet = "${chainageLabel(config.displayMeters(junction.nearestChainageMeters), config.direction)} · ${junction.effective(roadSegments).summary()}",
                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE),
                    onClick = { onJunctionTap(junction); true }
                )
            }
        }
        if (drawMode && locked) FreehandLayer(camera) { onMapTap(it) }
        if (drawMode) MapLockButton(locked, { locked = !locked }, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 12.dp))
        if (drawMode) Surface(
            Modifier.align(Alignment.TopStart).padding(10.dp).clickable { pushOthers = !pushOthers },
            shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = 0.94f), shadowElevation = 3.dp
        ) {
            Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(pushOthers, { pushOthers = it })
                Text("เลื่อนป้ายอื่นตามอัตโนมัติ", style = MaterialTheme.typography.labelLarge)
            }
        }
    }

    sideDialog?.let { m ->
        val flipped = m.routeMeters in labelFlips
        LabelSideDialog(
            label = chainageLabel(m.displayMeters),
            current = if (flipped) config.direction.opposite() else config.direction,
            moved = labelShifts.containsKey(m.routeMeters),
            onPick = { dir ->
                onAdjustLabels(labelShifts, if (dir != config.direction) labelFlips + m.routeMeters else labelFlips - m.routeMeters)
                sideDialog = null
            },
            onResetPosition = { onAdjustLabels(labelShifts - m.routeMeters, labelFlips); sideDialog = null },
            onDismiss = { sideDialog = null }
        )
    }
    pendingAdd?.let { latLng ->
        AddJunctionDialog(guessJunctionSide(points, latLng.latitude, latLng.longitude), onDismiss = { pendingAdd = null }) { type, side ->
            onAddJunction(JunctionPoint(
                id = System.nanoTime(), latitude = latLng.latitude, longitude = latLng.longitude,
                type = type, side = side, source = JunctionSource.MANUAL,
                nearestChainageMeters = nearestChainageMeters(points, latLng.latitude, latLng.longitude)
            ))
            pendingAdd = null
        }
    }
    pendingDeleteJunction?.let { junction ->
        DeleteJunctionDialog(junction, { pendingDeleteJunction = null }, { onDeleteJunction(junction.id); pendingDeleteJunction = null })
    }
}