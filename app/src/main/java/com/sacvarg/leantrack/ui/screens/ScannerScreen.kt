@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.sacvarg.leantrack.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.sacvarg.leantrack.AppContainer
import com.sacvarg.leantrack.core.model.Food
import com.sacvarg.leantrack.data.remote.BarcodeOutcome
import com.sacvarg.leantrack.scanner.LabelScanDiagnostics
import com.sacvarg.leantrack.scanner.LabelScanPipeline
import com.sacvarg.leantrack.scanner.ParsedLabel
import com.sacvarg.leantrack.ui.AppViewModel
import com.sacvarg.leantrack.ui.components.InfoBanner
import com.sacvarg.leantrack.ui.components.PrimaryButton
import com.sacvarg.leantrack.ui.components.SecondaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class ScanStage { SCAN, CROP, PROCESSING, REVIEW }

private data class NormPoint(val x: Float, val y: Float)

private fun defaultCropCorners(): List<NormPoint> = listOf(
    NormPoint(0.06f, 0.12f),
    NormPoint(0.94f, 0.12f),
    NormPoint(0.06f, 0.88f),
    NormPoint(0.94f, 0.88f),
)

@Composable
fun ScannerScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenCustom: () -> Unit,
    onLogged: () -> Unit,
    calculatorMode: Boolean = false,
    onCalculatorDone: () -> Unit = {},
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val session = vm.container.scanSession

    var stage by remember {
        mutableStateOf(if (!calculatorMode && session.parsedLabel != null) ScanStage.REVIEW else ScanStage.SCAN)
    }
    var capturedBitmap by remember { mutableStateOf(session.capturedBitmap) }
    var croppedBitmap by remember { mutableStateOf(session.croppedBitmap) }
    var ocrText by remember { mutableStateOf(session.ocrText) }
    var parsedLabel by remember { mutableStateOf(session.parsedLabel) }
    var diagnostics by remember { mutableStateOf<LabelScanDiagnostics?>(session.scanDiagnostics) }
    var cropCorners by remember(capturedBitmap) { mutableStateOf(defaultCropCorners()) }
    var resolvedFood by remember { mutableStateOf<Food?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var scanningBarcode by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var showManualBarcode by remember { mutableStateOf(false) }
    var manualBarcode by remember { mutableStateOf("") }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        if (!granted) message = "Camera permission is needed for live scanning. You can still pick a photo from your gallery or enter the barcode manually."
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val imageCaptureState = remember { mutableStateOf<ImageCapture?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    fun resetToScan() {
        stage = ScanStage.SCAN
        capturedBitmap = null
        croppedBitmap = null
        ocrText = ""
        parsedLabel = null
        diagnostics = null
        message = null
        session.clear()
    }

    fun handleBarcode(raw: String) {
        if (scanningBarcode || resolvedFood != null || stage != ScanStage.SCAN) return
        scanningBarcode = true
        message = null
        scope.launch {
            try {
                val local = vm.container.foodRepository.findByBarcode(raw)
                if (local != null) {
                    resolvedFood = local
                    scanningBarcode = false
                    return@launch
                }
                if (!settings.discoveryEnabled) {
                    message = "Barcode $raw is not in the offline database. Online lookup is off — scan the nutrition label or create a custom food."
                    scanningBarcode = false
                    return@launch
                }
                when (val outcome = vm.container.discoveryRepository.lookupBarcodeOnline(raw)) {
                    is BarcodeOutcome.Found -> {
                        val saved = vm.container.foodRepository.upsertDiscovered(outcome.food, outcome.providerName)
                        resolvedFood = saved
                    }
                    is BarcodeOutcome.NotFound -> {
                        message = "Barcode $raw was not found in the offline database or Open Food Facts. Scan the nutrition label instead, or add a custom food."
                    }
                    is BarcodeOutcome.Unavailable -> {
                        message = "Could not look up barcode $raw online. Check your connection, scan the nutrition label, or add a custom food."
                    }
                }
            } catch (e: Exception) {
                message = "Barcode lookup failed: ${e.message ?: "unknown error"}"
            } finally {
                scanningBarcode = false
            }
        }
    }

    fun processBitmap(bitmap: Bitmap) {
        capturedBitmap = bitmap
        croppedBitmap = null
        parsedLabel = null
        session.capturedBitmap = bitmap
        session.croppedBitmap = null
        session.parsedLabel = null
        session.scanDiagnostics = null
        diagnostics = null
        cropCorners = defaultCropCorners()
        stage = ScanStage.CROP
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { runCatching { decodeUri(context, uri) }.getOrNull() }
                if (bmp != null) processBitmap(bmp) else message = "Could not open that image."
            }
        }
    }

    fun captureLabel() {
        val capture = imageCaptureState.value
        if (capture == null) {
            message = "Camera is not ready yet. Try again in a moment."
            return
        }
        val file = File(context.cacheDir, "label_capture_${System.currentTimeMillis()}.jpg")
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    scope.launch {
                        val bmp = withContext(Dispatchers.IO) { runCatching { decodeFile(file) }.getOrNull() }
                        file.delete()
                        if (bmp != null) processBitmap(bmp) else message = "Could not read the captured photo."
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    message = "Capture failed: ${exception.message ?: "please try again"}"
                }
            },
        )
    }

    if (resolvedFood != null && !calculatorMode) {
        FoodDetailSheet(
            food = resolvedFood!!,
            dateEpochDay = java.time.LocalDate.now().toEpochDay(),
            initialMeal = com.sacvarg.leantrack.core.model.MealType.suggestedForHour(java.time.LocalTime.now().hour),
            vm = vm,
            onDismiss = { resolvedFood = null },
            onAdded = {
                resolvedFood = null
                onLogged()
            },
        )
        return
    }

    when (stage) {
        ScanStage.SCAN -> {
            Scaffold(
                containerColor = Color.Black,
                topBar = {
                    TopAppBar(
                        title = { Text(if (calculatorMode) "Scan nutrition label" else "Scan barcode or label", color = Color.White) },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                            }
                        },
                        actions = {
                            IconButton(onClick = { showManualBarcode = true }) {
                                Icon(Icons.Outlined.Keyboard, contentDescription = "Enter barcode manually", tint = Color.White)
                            }
                            IconButton(onClick = { torch = !torch }) {
                                Icon(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, contentDescription = "Toggle torch", tint = Color.White)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black, titleContentColor = Color.White),
                    )
                },
            ) { padding ->
                Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                    if (hasPermission) {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Outlined.DocumentScanner, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "Camera access lets you scan barcodes and capture nutrition labels. Photos are processed on-device and never uploaded.",
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
                            }
                        }
                    }

                    // Reticle guide
                    if (hasPermission) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(width = 250.dp, height = 150.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(18.dp)),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.62f))
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val msg = cameraError ?: message
                        if (msg != null) {
                            InfoBanner(
                                text = msg,
                                container = Color(0xFF3A2A00),
                                content = Color(0xFFFFE0A3),
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        if (scanningBarcode) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text("Looking up barcode…", color = Color.White, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text(
                            if (calculatorMode) {
                                if (hasPermission) "Frame the nutrition facts panel and tap capture. OCR runs on-device; you can crop and retake before values are calculated."
                                else "Camera is off — pick a label photo from your gallery to calculate calories."
                            } else if (hasPermission) "Point at a barcode — we'll check on-device first. To read nutrition facts instead, capture the label."
                            else "Camera is off — capture from gallery or enter a barcode manually.",
                            color = Color.White.copy(alpha = 0.9f),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                            ScannerSideButton("Gallery", Icons.Outlined.PhotoLibrary) {
                                runCatching {
                                    galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }.onFailure { message = "Gallery is not available on this device." }
                            }
                            // Shutter: capture the label for OCR
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Button(
                                    onClick = { captureLabel() },
                                    enabled = hasPermission && imageCaptureState.value != null,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.size(68.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                                ) {
                                    Icon(Icons.Outlined.CameraAlt, contentDescription = "Capture nutrition label", modifier = Modifier.size(28.dp))
                                }
                                Spacer(Modifier.height(4.dp))
                                Text("Capture label", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                            ScannerSideButton(if (calculatorMode) "Manual" else "Type in", Icons.Outlined.Edit) { onOpenCustom() }
                        }
                    }
                }
            }

            // Torch state + camera binding side effects
            if (hasPermission) {
                CameraBinder(
                    context = context,
                    previewView = previewView,
                    active = true,
                    onBarcode = { if (!calculatorMode) handleBarcode(it) },
                    onCapture = { imageCaptureState.value = it },
                    onCamera = { camera = it },
                    onError = { cameraError = it },
                )
            }
            LaunchedEffect(torch, camera) {
                runCatching { camera?.cameraControl?.enableTorch(torch) }
            }
        }

        ScanStage.CROP -> {
            val bmp = capturedBitmap
            Scaffold(
                containerColor = Color.Black,
                topBar = {
                    TopAppBar(
                        title = { Text("Frame the nutrition label", color = Color.White) },
                        navigationIcon = {
                            IconButton(onClick = { resetToScan() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                            }
                        },
                        actions = {
                            IconButton(onClick = {
                                val current = capturedBitmap
                                if (current != null) {
                                    val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, Matrix().apply { postRotate(90f) }, true)
                                    capturedBitmap = rotated
                                    session.capturedBitmap = rotated
                                    cropCorners = defaultCropCorners()
                                }
                            }) {
                                Icon(Icons.Outlined.RotateRight, contentDescription = "Rotate image", tint = Color.White)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black, titleContentColor = Color.White),
                    )
                },
            ) { padding ->
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (bmp == null) {
                        Text("No image to crop.", color = Color.White)
                    } else {
                        Column(
                            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                "Drag the corners to surround the nutrition facts panel. Only the selected area is read by on-device OCR.",
                                color = Color.White.copy(alpha = 0.88f),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(bottom = 10.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                                    .pointerInput(bmp) {
                                        var corner = 0
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                val w = size.width.toFloat()
                                                val h = size.height.toFloat()
                                                val points = cropCorners.map { Offset(it.x * w, it.y * h) }
                                                corner = points.indices.minByOrNull { (points[it] - offset).getDistanceSquared() } ?: 0
                                            },
                                            onDrag = { change, drag ->
                                                change.consume()
                                                val dx = drag.x / size.width
                                                val dy = drag.y / size.height
                                                cropCorners = cropCorners.mapIndexed { idx, p ->
                                                    if (idx == corner) {
                                                        NormPoint((p.x + dx).coerceIn(0f, 1f), (p.y + dy).coerceIn(0f, 1f))
                                                    } else p
                                                }
                                            },
                                        )
                                    },
                            ) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Captured label",
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val w = size.width
                                    val h = size.height
                                    val pts = cropCorners.map { Offset(it.x * w, it.y * h) }
                                    val panel = Path().apply {
                                        moveTo(pts[0].x, pts[0].y)
                                        lineTo(pts[1].x, pts[1].y)
                                        lineTo(pts[3].x, pts[3].y)
                                        lineTo(pts[2].x, pts[2].y)
                                        close()
                                    }
                                    val shade = Path().apply {
                                        fillType = PathFillType.EvenOdd
                                        addRect(Rect(0f, 0f, w, h))
                                        addPath(panel)
                                    }
                                    drawPath(shade, Color.Black.copy(alpha = 0.55f))
                                    drawPath(panel, color = Color.White, style = Stroke(width = 2.dp.toPx()))
                                    val handleRadius = 8.dp.toPx()
                                    pts.forEach { p ->
                                        drawCircle(Color.White, radius = handleRadius, center = p)
                                        drawCircle(Color(0xFF7FD6AB), radius = handleRadius * 0.55f, center = p)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { resetToScan() },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1f).height(52.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            ) { Text("Retake") }
                            Button(
                                onClick = {
                                    val corners = cropCorners
                                    scope.launch {
                                        val cropped = withContext(Dispatchers.Default) {
                                            runCatching { perspectiveCrop(bmp, corners) }.getOrDefault(bmp)
                                        }
                                        croppedBitmap = cropped
                                        session.croppedBitmap = cropped
                                        stage = ScanStage.PROCESSING
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1.4f).height(52.dp),
                            ) {
                                Icon(Icons.Outlined.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Read label")
                            }
                        }
                    }
                }
            }
        }

        ScanStage.PROCESSING -> {
            LaunchedEffect(croppedBitmap, capturedBitmap) {
                val bmp = croppedBitmap ?: capturedBitmap
                val outcome = if (bmp != null) {
                    withContext(Dispatchers.Default) { runCatching { LabelScanPipeline.scan(bmp) }.getOrNull() }
                } else null
                val text = outcome?.text.orEmpty()
                val parsed = outcome?.parsed ?: ParsedLabel(rawText = text)
                val diag = outcome?.diagnostics
                ocrText = text
                parsedLabel = parsed
                diagnostics = diag
                session.ocrText = text
                session.parsedLabel = parsed
                session.scanDiagnostics = diag
                if (calculatorMode) {
                    session.calculatorLabel = parsed
                    session.calculatorBitmap = bmp
                    session.calculatorText = text
                    onCalculatorDone()
                } else {
                    stage = ScanStage.REVIEW
                }
            }
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(14.dp))
                    Text("Reading nutrition label on-device…", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Text recognition runs entirely on this phone. Nothing is uploaded.",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
            }
        }

        ScanStage.REVIEW -> {
            val parsed = parsedLabel ?: ParsedLabel(rawText = ocrText)
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        title = { Text("Review scanned label") },
                        navigationIcon = {
                            IconButton(onClick = { resetToScan() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    )
                },
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                ) {
                    LabelReview(
                        parsed = parsed,
                        ocrText = ocrText,
                        thumbnail = croppedBitmap ?: capturedBitmap,
                        fullImage = capturedBitmap,
                        diagnostics = diagnostics,
                        vm = vm,
                        onSaved = onLogged,
                        onRescanLabel = { resetToScan() },
                        onRetryScan = {
                            if (croppedBitmap != null || capturedBitmap != null) {
                                parsedLabel = null
                                session.parsedLabel = null
                                stage = ScanStage.PROCESSING
                            }
                        },
                        onRecrop = {
                            if (capturedBitmap != null) {
                                stage = ScanStage.CROP
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ScannerSideButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).padding(6.dp),
    ) {
        FilledTonalButton(
            onClick = onClick,
            shape = CircleShape,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(52.dp),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.White.copy(alpha = 0.18f), contentColor = Color.White),
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/**
 * Binds CameraX preview, barcode analysis and still capture to the current lifecycle, and tears
 * everything down when it leaves composition. Kept as a composable side-effect holder so the
 * screen stays declarative.
 */
@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
private fun CameraBinder(
    context: Context,
    previewView: PreviewView,
    active: Boolean,
    onBarcode: (String) -> Unit,
    onCapture: (ImageCapture?) -> Unit,
    onCamera: (Camera?) -> Unit,
    onError: (String) -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnBarcode by rememberUpdatedState(onBarcode)
    val currentOnCapture by rememberUpdatedState(onCapture)
    val currentOnCamera by rememberUpdatedState(onCamera)
    val currentOnError by rememberUpdatedState(onError)

    DisposableEffect(previewView, active) {
        if (!active) {
            onDispose { }
        } else {
            val executor: Executor = Executors.newSingleThreadExecutor()
            val scanner = BarcodeScanning.getClient(
                BarcodeScannerOptions.Builder()
                    .setBarcodeFormats(
                        Barcode.FORMAT_EAN_13,
                        Barcode.FORMAT_EAN_8,
                        Barcode.FORMAT_UPC_A,
                        Barcode.FORMAT_UPC_E,
                        Barcode.FORMAT_CODE_128,
                        Barcode.FORMAT_CODE_39,
                        Barcode.FORMAT_QR_CODE,
                    )
                    .build()
            )
            val processing = AtomicBoolean(false)
            var provider: ProcessCameraProvider? = null
            val mainExecutor = ContextCompat.getMainExecutor(context)

            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor) { proxy: ImageProxy ->
                        if (!processing.compareAndSet(false, true)) {
                            proxy.close()
                            return@setAnalyzer
                        }
                        try {
                            val mediaImage = proxy.image
                            if (mediaImage == null) {
                                processing.set(false)
                                proxy.close()
                                return@setAnalyzer
                            }
                            val input = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
                            scanner.process(input)
                                .addOnSuccessListener(mainExecutor) { barcodes ->
                                    val code = barcodes.firstNotNullOfOrNull { b ->
                                        b.rawValue?.trim()?.takeIf { it.length >= 8 }
                                    }
                                    if (code != null) currentOnBarcode(code)
                                }
                                .addOnCompleteListener(mainExecutor) {
                                    processing.set(false)
                                    proxy.close()
                                }
                        } catch (e: Exception) {
                            processing.set(false)
                            proxy.close()
                        }
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    cameraProvider.unbindAll()
                    val cam = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                        capture,
                    )
                    currentOnCapture(capture)
                    currentOnCamera(cam)
                } catch (e: Exception) {
                    currentOnError("Camera could not start: ${e.message ?: "unknown error"}")
                    currentOnCapture(null)
                }
            }, mainExecutor)

            onDispose {
                currentOnCapture(null)
                currentOnCamera(null)
                runCatching { provider?.unbindAll() }
                runCatching { scanner.close() }
                runCatching { executor.let { (it as? java.util.concurrent.ExecutorService)?.shutdown() } }
            }
        }
    }
}

/**
 * Applies a four-corner perspective crop (or an axis-aligned fallback if the transform is
 * degenerate) so a tilted nutrition panel can be flattened before OCR.
 */
private fun perspectiveCrop(bitmap: Bitmap, corners: List<NormPoint>): Bitmap {
    if (corners.size != 4) return bitmap
    val w = bitmap.width
    val h = bitmap.height
    val pts = corners.map { Offset(it.x * w, it.y * h) }
    fun dist(a: Offset, b: Offset): Float = kotlin.math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()
    val outW = max(1, (((dist(pts[0], pts[1]) + dist(pts[2], pts[3])) / 2f).roundToInt())).coerceAtMost(w * 2)
    val outH = max(1, (((dist(pts[0], pts[2]) + dist(pts[1], pts[3])) / 2f).roundToInt())).coerceAtMost(h * 2)
    val src = floatArrayOf(
        pts[0].x, pts[0].y,
        pts[1].x, pts[1].y,
        pts[2].x, pts[2].y,
        pts[3].x, pts[3].y,
    )
    val dst = floatArrayOf(
        0f, 0f,
        outW.toFloat(), 0f,
        0f, outH.toFloat(),
        outW.toFloat(), outH.toFloat(),
    )
    val matrix = Matrix()
    val ok = runCatching { matrix.setPolyToPoly(src, 0, dst, 0, 4) }.getOrDefault(false)
    if (!ok) {
        val x = (corners.minOf { it.x } * w).roundToInt().coerceIn(0, w - 1)
        val y = (corners.minOf { it.y } * h).roundToInt().coerceIn(0, h - 1)
        val right = (corners.maxOf { it.x } * w).roundToInt().coerceIn(x + 1, w)
        val bottom = (corners.maxOf { it.y } * h).roundToInt().coerceIn(y + 1, h)
        return Bitmap.createBitmap(bitmap, x, y, right - x, bottom - y)
    }
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    canvas.drawColor(android.graphics.Color.WHITE)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(bitmap, matrix, paint)
    return out
}

/** Decodes, EXIF-rotates and downscales a gallery image so OCR stays fast and memory-safe. */
private fun decodeUri(context: Context, uri: Uri): Bitmap? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
    val orientation = runCatching {
        resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
    return normalizeBitmap(raw, orientation)
}

private fun decodeFile(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
    val raw = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val orientation = runCatching { ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    return normalizeBitmap(raw, orientation)
}

private fun normalizeBitmap(raw: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
        else -> {}
    }
    val rotated = if (orientation != ExifInterface.ORIENTATION_NORMAL && orientation != ExifInterface.ORIENTATION_UNDEFINED) {
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    } else raw
    val maxDim = 1600
    val longest = max(rotated.width, rotated.height)
    if (longest <= maxDim) return rotated
    val scale = maxDim.toFloat() / longest
    val scaled = Bitmap.createScaledBitmap(
        rotated,
        (rotated.width * scale).roundToInt().coerceAtLeast(1),
        (rotated.height * scale).roundToInt().coerceAtLeast(1),
        true,
    )
    return scaled
}
