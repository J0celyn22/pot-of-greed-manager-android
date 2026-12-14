package io.github.j0celyn22.potofgreedmanager

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import io.github.j0celyn22.potofgreedmanager.display.BoxMarks
import io.github.j0celyn22.potofgreedmanager.display.CardMark
import io.github.j0celyn22.potofgreedmanager.display.DisplayMode
import io.github.j0celyn22.potofgreedmanager.display.IdentifiedCards
import io.github.j0celyn22.potofgreedmanager.display.MarkKind
import io.github.j0celyn22.potofgreedmanager.display.ResultSheetBuilder
import io.github.j0celyn22.potofgreedmanager.display.UnrecognisableCards
import io.github.j0celyn22.potofgreedmanager.scan.ScanMode
import io.github.j0celyn22.potofgreedmanager.scan.ScanPhase
import kotlinx.coroutines.delay

private const val TARGET_FPS = 15
private const val NOTICE_MILLIS = 6000L

/**
 * The scanner screen: full-screen camera with the boxes marked by status, a thin top bar, and the result sheet at the bottom
 * (docs/spec/mobile-display.md). UI texts are English placeholders. Developer information and the benchmark are in the settings dialog.
 */
@Composable
fun ScannerScreen(controller: ScannerController, lifecycleOwner: LifecycleOwner) {
    val context = LocalContext.current
    val uiState by controller.state.collectAsState()
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
    }
    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            controller.importWantedList(uri)
        }
    }
    var settingsOpen by remember { mutableStateOf(false) }
    var sheetExpanded by remember { mutableStateOf(uiState.displayMode == DisplayMode.SINGLE) }
    LaunchedEffect(uiState.displayMode) {
        sheetExpanded = uiState.displayMode == DisplayMode.SINGLE
    }
    LaunchedEffect(uiState.notice) {
        if (uiState.notice.isNotEmpty() && !uiState.notice.endsWith("...")) {
            delay(NOTICE_MILLIS)
            controller.clearNotice()
        }
    }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    }
    CameraBinding(previewView, lifecycleOwner, controller, uiState.active && uiState.modelsReady && hasPermission, uiState.cameraSettings)

    val identified = IdentifiedCards.from(uiState.outcome, controller.labels)
    val marks = BoxMarks.marksFor(identified, uiState.wantedList, uiState.validation)
    val sheetState = remember(uiState.session, uiState.wantedList, uiState.validation, uiState.cardPack, uiState.displaySettings) {
        ResultSheetBuilder.build(uiState.session, uiState.wantedList, uiState.validation, uiState.cardPack?.database, uiState.displaySettings)
    }
    val compatibilityWarning = controller.compatibilityWarning(uiState)
    val unrecognisableCards = remember(uiState.wantedList, uiState.modelsReady) {
        UnrecognisableCards.find(uiState.wantedList, controller.labels)
    }
    val topNotices = listOfNotNull(
        if (uiState.modelsReady) null else uiState.status,
        if (!hasPermission) "camera permission missing" else null,
        uiState.notice.ifEmpty { null },
        compatibilityWarning,
    )

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Overlay(uiState, controller.labels, marks, controller)
        Column(Modifier.align(Alignment.TopStart).safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().background(Color(0x99000000)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Switch(
                    checked = uiState.active,
                    onCheckedChange = { controller.setActive(it) },
                    enabled = !uiState.benchmarkRunning,
                    modifier = Modifier.padding(start = 8.dp),
                )
                TextButton(
                    onClick = { controller.setMode(if (uiState.mode == ScanMode.LIVE) ScanMode.SCAN else ScanMode.LIVE) },
                    enabled = !uiState.benchmarkRunning,
                ) { Text(if (uiState.mode == ScanMode.LIVE) "Live" else "Scan", color = Color.White) }
                if (uiState.mode == ScanMode.SCAN) {
                    TextButton(onClick = { controller.requestScan() }, enabled = uiState.active && !uiState.benchmarkRunning) { Text("Scan now", color = Color.White) }
                }
                TextButton(
                    onClick = { controller.setDisplayMode(if (uiState.displayMode == DisplayMode.SINGLE) DisplayMode.BINDER else DisplayMode.SINGLE) },
                ) { Text(if (uiState.displayMode == DisplayMode.SINGLE) "Single" else "Binder", color = Color.White) }
                TextButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, enabled = !uiState.benchmarkRunning) { Text("Import", color = Color.White) }
                TextButton(onClick = { settingsOpen = true }) { Text("Settings", color = Color.White) }
            }
            for (notice in topNotices) {
                Text(notice, color = Color.Yellow, modifier = Modifier.fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
        ResultSheet(
            state = sheetState,
            pack = uiState.cardPack,
            hasList = uiState.wantedList != null,
            expanded = sheetExpanded,
            binderSummary = if (uiState.displayMode == DisplayMode.BINDER) BoxMarks.summarize(marks.values).text() else null,
            onToggleExpanded = { sheetExpanded = !sheetExpanded },
            onSelectEntry = { entryIndex -> controller.selectEntry(entryIndex) },
            onValidate = { entryIndex -> controller.validateEntry(entryIndex) },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
    if (settingsOpen) {
        SettingsDialog(
            uiState = uiState,
            cameraPermissionMissing = !hasPermission,
            compatibilityWarning = compatibilityWarning,
            unrecognisableCards = unrecognisableCards,
            onClose = { settingsOpen = false },
            onUpdateCardData = { controller.requestCardDataUpdate(userRequested = true, meteredOnce = false) },
            onCancelCardDataUpdate = { controller.cancelCardDataUpdate() },
            onSetAllowMeteredData = { allowed -> controller.setAllowMeteredData(allowed) },
            onSetLanguages = { primary, secondary -> controller.setLanguages(primary, secondary) },
            onToggleBenchmark = { if (uiState.benchmarkRunning) controller.stopBenchmark() else controller.startBenchmark() },
        )
    }
    CardDataDialogs(
        prompt = uiState.cardDataPrompt,
        onDownloadNow = { controller.confirmFirstDownload() },
        onLater = { controller.deferFirstDownload() },
        onUseMobileDataOnce = { controller.useMobileDataOnce() },
        onDismiss = { controller.dismissCardDataPrompt() },
    )
}

/** Binds Preview (+ ImageAnalysis if settings.bindAnalysis) to the activity lifecycle while enabled. */
@Composable
private fun CameraBinding(
    previewView: PreviewView,
    lifecycleOwner: LifecycleOwner,
    controller: ScannerController,
    enabled: Boolean,
    settings: CameraSettings,
) {
    val context = LocalContext.current
    DisposableEffect(enabled, lifecycleOwner, settings) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        if (enabled) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (disposed) {
                    return@addListener
                }
                val cameraProvider = future.get()
                provider = cameraProvider
                // Same 4:3 field of view for the preview and the analysis, so overlay coordinates map by a simple fit.
                val aspectStrategy = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                val preview = Preview.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(aspectStrategy).build())
                    .build()
                preview.surfaceProvider = previewView.surfaceProvider
                val useCases = ArrayList<UseCase>()
                useCases.add(preview)
                if (settings.bindAnalysis) {
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setAspectRatioStrategy(aspectStrategy)
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        Size(settings.analysisWidth, settings.analysisHeight),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                                    ),
                                )
                                .build(),
                        )
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setOutputImageRotationEnabled(true)
                        .build()
                    analysis.setAnalyzer(controller.analysisExecutor, controller.analyzer)
                    useCases.add(analysis)
                }
                cameraProvider.unbindAll()
                val selector = CameraSelector.DEFAULT_BACK_CAMERA
                // The preview and the analysis do not need 30 fps (the detector handles ~1.5 frames per second).
                // Pick the supported range whose upper bound is the lowest one >= TARGET_FPS.
                val supportedRanges = cameraProvider.getCameraInfo(selector).supportedFrameRateRanges
                Log.i("SCANNER", "supported frame rate ranges: $supportedRanges")
                val range = if (settings.capFrameRate) {
                    supportedRanges.filter { it.upper in TARGET_FPS..30 }.minWithOrNull(compareBy({ it.upper }, { it.lower }))
                } else {
                    null
                }
                Log.i("SCANNER", "frame rate cap requested=${settings.capFrameRate}, chosen range: $range")
                controller.cameraNote = "supported ranges $supportedRanges, cap requested=${settings.capFrameRate}, chosen $range"
                if (range == null) {
                    cameraProvider.bindToLifecycle(lifecycleOwner, selector, *useCases.toTypedArray())
                } else {
                    val sessionConfig = SessionConfig.Builder(useCases).setFrameRateRange(range).build()
                    cameraProvider.bindToLifecycle(lifecycleOwner, selector, sessionConfig)
                }
            }, ContextCompat.getMainExecutor(context))
        }
        onDispose {
            disposed = true
            provider?.unbindAll()
        }
    }
}

/**
 * Boxes over the preview (same fit as the preview: scale + centring). Colour and mark by status: green x2 needed, amber sub substandard,
 * grey done, dark grey no (not in the list); yellow ... = not identified yet, red no match. The shown card has a thick outline.
 * A tap on an identified box shows that card in the sheet.
 */
@Composable
private fun Overlay(uiState: ScannerUiState, labels: List<String>, marks: Map<Int, CardMark>, controller: ScannerController) {
    val paint = remember {
        android.graphics.Paint().apply {
            textSize = 40f
            isAntiAlias = true
        }
    }
    val latestState by rememberUpdatedState(uiState)
    Canvas(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures { tap ->
                val state = latestState
                if (state.frameWidth == 0 || state.frameHeight == 0) {
                    return@detectTapGestures
                }
                val scale = minOf(size.width.toFloat() / state.frameWidth, size.height.toFloat() / state.frameHeight)
                val offsetX = (size.width - state.frameWidth * scale) / 2f
                val offsetY = (size.height - state.frameHeight * scale) / 2f
                controller.selectTrackAt((tap.x - offsetX) / scale, (tap.y - offsetY) / scale)
            }
        },
    ) {
        val outcome = uiState.outcome ?: return@Canvas
        if (uiState.frameWidth == 0 || uiState.frameHeight == 0) {
            return@Canvas
        }
        val scale = minOf(size.width / uiState.frameWidth, size.height / uiState.frameHeight)
        val offsetX = (size.width - uiState.frameWidth * scale) / 2f
        val offsetY = (size.height - uiState.frameHeight * scale) / 2f
        for (track in outcome.tracks) {
            val corners = track.card.corners
            val path = Path()
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            for (index in 0 until 4) {
                val x = corners[2 * index] * scale + offsetX
                val y = corners[2 * index + 1] * scale + offsetY
                maxX = maxOf(maxX, x)
                minY = minOf(minY, y)
                if (index == 0) {
                    path.moveTo(x, y)
                } else {
                    path.lineTo(x, y)
                }
            }
            path.close()
            val identification = track.identification
            val mark = marks[track.id]
            val color = when {
                identification == null -> Color.Yellow
                !identification.accepted -> Color.Red
                else -> markColor(mark)
            }
            val text = when {
                identification == null -> "..."
                !identification.accepted -> "no match"
                else -> mark?.text ?: ""
            }
            val shown = uiState.session.currentTrackId == track.id
            drawPath(path, color, style = Stroke(width = if (shown) 10f else 5f))
            if (text.isNotEmpty()) {
                drawIntoCanvas { canvas ->
                    val textWidth = paint.measureText(text)
                    val left = maxX - textWidth - 16f
                    val top = maxOf(minY - 52f, 0f)
                    paint.color = color.toArgb()
                    canvas.nativeCanvas.drawRoundRect(left, top, maxX, top + 52f, 10f, 10f, paint)
                    paint.color = Color.Black.toArgb()
                    canvas.nativeCanvas.drawText(text, left + 8f, top + 40f, paint)
                }
            }
        }
    }
}

private fun markColor(mark: CardMark?): Color {
    return when (mark?.kind) {
        MarkKind.NEEDED -> Color(0xFF66BB6A)
        MarkKind.SUBSTANDARD -> Color(0xFFFFB300)
        MarkKind.DONE -> Color(0xFF90A4AE)
        MarkKind.NOT_NEEDED -> Color(0xFFBDBDBD)
        MarkKind.NO_LIST, null -> Color.White
    }
}
