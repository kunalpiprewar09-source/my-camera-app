package com.example.cameraapp

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.hardware.camera2.CaptureRequest
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Yellow = Color(0xFFFFB800)
private val GlassBg = Color(0x66444444)

enum class Mode { PHOTO, VIDEO, PRO }

enum class FlashState(val label: String, val mode: Int) {
    OFF("⚡ OFF", ImageCapture.FLASH_MODE_OFF),
    AUTO("⚡ AUTO", ImageCapture.FLASH_MODE_AUTO),
    ON("⚡ ON", ImageCapture.FLASH_MODE_ON)
}

enum class Filter(val label: String, private val m: FloatArray?) {
    NORMAL("Normal", null),
    BW("B&W", floatArrayOf(0.33f, 0.59f, 0.11f, 0f, 0f, 0.33f, 0.59f, 0.11f, 0f, 0f, 0.33f, 0.59f, 0.11f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)),
    SEPIA("Sepia", floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)),
    WARM("Warm", floatArrayOf(1.1f, 0f, 0f, 0f, 10f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0.85f, 0f, -10f, 0f, 0f, 0f, 1f, 0f)),
    COOL("Cool", floatArrayOf(0.9f, 0f, 0f, 0f, -10f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1.15f, 0f, 10f, 0f, 0f, 0f, 1f, 0f)),
    VIVID("Vivid", floatArrayOf(1.3935f, -0.3575f, -0.036f, 0f, 0f, -0.1065f, 1.1425f, -0.036f, 0f, 0f, -0.1065f, -0.3575f, 1.464f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)),
    VINTAGE("Vintage", floatArrayOf(0.6f, 0.35f, 0.1f, 0f, 20f, 0.3f, 0.6f, 0.1f, 0f, 15f, 0.2f, 0.3f, 0.4f, 0f, 10f, 0f, 0f, 0f, 1f, 0f));

    fun colorFilter(): ColorMatrixColorFilter? = m?.let { ColorMatrixColorFilter(ColorMatrix(it)) }
}

class MainActivity : ComponentActivity() {
    var onShutter: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CameraScreen() }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event?.repeatCount == 0) onShutter?.invoke()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
fun CameraScreen() {
    val context = LocalContext.current
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var hasPermission by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { r -> hasPermission = r[Manifest.permission.CAMERA] == true || granted(Manifest.permission.CAMERA) }

    LaunchedEffect(Unit) {
        val missing = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).filter { !granted(it) }
        if (missing.isNotEmpty()) launcher.launch(missing.toTypedArray())
    }

    if (hasPermission) CameraContent() else {
        Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
            Text("Camera permission chahiye", color = Color.White)
        }
    }
}

@Composable
fun CameraContent() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val ringPx = with(density) { 32.dp.toPx() }
    val bgExecutor = remember { Executors.newSingleThreadExecutor() }

    var mode by remember { mutableStateOf(Mode.PHOTO) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var wide by remember { mutableStateOf(true) }
    var flash by remember { mutableStateOf(FlashState.OFF) }
    var timerSec by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var zoomSel by remember { mutableFloatStateOf(1f) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var focusPos by remember { mutableStateOf<Offset?>(null) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    var lastIsVideo by remember { mutableStateOf(false) }
    var thumb by remember { mutableStateOf<Bitmap?>(null) }
    var filter by remember { mutableStateOf(Filter.NORMAL) }
    var showFilters by remember { mutableStateOf(false) }
    var grid by remember { mutableStateOf(false) }
    var mirror by remember { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var recSeconds by remember { mutableIntStateOf(0) }
    var bindRev by remember { mutableIntStateOf(0) }

    // Pro mode values (0 = Auto)
    var ev by remember { mutableFloatStateOf(0f) }
    var iso by remember { mutableFloatStateOf(0f) }
    var shutter by remember { mutableFloatStateOf(0f) }
    var focus by remember { mutableFloatStateOf(0f) }
    var proRev by remember { mutableIntStateOf(0) }

    val isVideo = mode == Mode.VIDEO
    val ratioWide = wide || isVideo

    val previewView = remember {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    val videoCapture = remember {
        VideoCapture.withOutput(
            Recorder.Builder()
                .setQualitySelector(
                    QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
                ).build()
        )
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    // ---------- Camera bind ----------
    LaunchedEffect(lensFacing, ratioWide, mode, proRev) {
        val provider = ProcessCameraProvider.getInstance(context).get()
        val ratio = if (ratioWide) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
        val pb = Preview.Builder().setTargetAspectRatio(ratio)
        val ib = ImageCapture.Builder().setTargetAspectRatio(ratio).setFlashMode(flash.mode)
        if (mode == Mode.PRO) {
            val isoV = if (iso > 0f) (100 + iso * 3100).toInt() else 0
            val shV = if (shutter > 0f) (500_000.0 * Math.pow(200.0, shutter.toDouble())).toLong() else 0L
            val foV = if (focus > 0f) (1f - focus) * 8f else -1f
            applyPro(pb, ib, isoV, shV, foV)
        }
        val preview = pb.build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        val ic = ib.build()
        imageCapture = ic
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        provider.unbindAll()
        camera = if (isVideo) provider.bindToLifecycle(lifecycleOwner, selector, preview, videoCapture)
        else provider.bindToLifecycle(lifecycleOwner, selector, preview, ic)
        zoomSel = 1f
        ev = 0f
        bindRev++
    }

    LaunchedEffect(flash, imageCapture) { imageCapture?.flashMode = flash.mode }

    // Exposure compensation (EV)
    LaunchedEffect(ev, camera) {
        val c = camera ?: return@LaunchedEffect
        val st = c.cameraInfo.exposureState
        val r = st.exposureCompensationRange
        if (r.upper != 0) {
            val step = st.exposureCompensationStep.toFloat()
            val idx = (ev / step).roundToInt().coerceIn(r.lower, r.upper)
            c.cameraControl.setExposureCompensationIndex(idx)
        }
    }

    // Live filter on preview
    LaunchedEffect(filter, bindRev) {
        delay(500)
        findTexture(previewView)?.let { tv ->
            val paint = filter.colorFilter()?.let { f -> Paint().apply { colorFilter = f } }
            tv.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        }
    }

    LaunchedEffect(focusPos) {
        if (focusPos != null) {
            delay(900)
            focusPos = null
        }
    }

    LaunchedEffect(recording != null) {
        while (recording != null) {
            delay(1000)
            recSeconds++
        }
    }

    LaunchedEffect(lastUri) {
        val u = lastUri ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.IO) { loadThumb(context, u, lastIsVideo) }
    }

    // ---------- Actions ----------
    fun setZoom(z: Float) {
        val c = camera ?: return
        val st = c.cameraInfo.zoomState.value
        val min = st?.minZoomRatio ?: 1f
        val max = st?.maxZoomRatio ?: 1f
        if (z < min || z > max) {
            toast("Ye zoom is camera me support nahi hai")
            return
        }
        c.cameraControl.setZoomRatio(z)
        zoomSel = z
    }

    fun pinch(zoom: Float) {
        val c = camera ?: return
        val st = c.cameraInfo.zoomState.value ?: return
        val r = (st.zoomRatio * zoom).coerceIn(st.minZoomRatio, st.maxZoomRatio)
        c.cameraControl.setZoomRatio(r)
        zoomSel = r
    }

    fun takePhoto() {
        val ic = imageCapture ?: return
        val doMirror = mirror && lensFacing == CameraSelector.LENS_FACING_FRONT
        val f = filter
        ic.takePicture(bgExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                var saved: Uri? = null
                try {
                    saved = processAndSave(context, image, doMirror, f)
                } catch (e: Exception) {
                    scope.launch(Dispatchers.Main) { toast("Error: ${e.message}") }
                } finally {
                    image.close()
                }
                if (saved != null) scope.launch(Dispatchers.Main) {
                    lastIsVideo = false
                    lastUri = saved
                    toast("Photo save ho gayi")
                }
            }

            override fun onError(exc: ImageCaptureException) {
                scope.launch(Dispatchers.Main) { toast("Error: ${exc.message}") }
            }
        })
    }

    fun startVideo() {
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "VID_${System.currentTimeMillis()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/MyCameraApp")
        }
        val opts = MediaStoreOutputOptions.Builder(
            context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(cv).build()
        var p = videoCapture.output.prepareRecording(context, opts)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) p = p.withAudioEnable()
        recSeconds = 0
        recording = p.start(ContextCompat.getMainExecutor(context)) { ev2 ->
            if (ev2 is VideoRecordEvent.Finalize) {
                recording = null
                recSeconds = 0
                if (!ev2.hasError()) {
                    lastIsVideo = true
                    lastUri = ev2.outputResults.outputUri
                    toast("Video save ho gayi")
                } else toast("Video error")
            }
        }
    }

    fun shutterPress() {
        if (isVideo && recording != null) {
            recording?.stop()
            return
        }
        scope.launch {
            if (timerSec > 0) {
                for (i in timerSec downTo 1) {
                    countdown = i
                    delay(1000)
                }
                countdown = 0
            }
            if (isVideo) startVideo() else takePhoto()
        }
    }

    val shutterRef = rememberUpdatedState(newValue = { shutterPress() })
    DisposableEffect(Unit) {
        val act = context as? MainActivity
        act?.onShutter = { shutterRef.value() }
        onDispose { act?.onShutter = null }
    }

    // ---------- UI ----------
    Box(Modifier.fillMaxSize().background(Color.Black)) {

        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp)
                .fillMaxWidth()
                .aspectRatio(if (ratioWide) 9f / 16f else 3f / 4f)
        ) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

            if (grid) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Color(0x88FFFFFF)
                    val sw = 1.dp.toPx()
                    for (i in 1..2) {
                        drawLine(c, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), sw)
                        drawLine(c, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), sw)
                    }
                }
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(camera) {
                        detectTransformGestures { _, _, zoom, _ -> pinch(zoom) }
                    }
                    .pointerInput(camera) {
                        detectTapGestures(onTap = { off ->
                            focusPos = off
                            val c = camera
                            if (c != null) {
                                val p = previewView.meteringPointFactory.createPoint(off.x, off.y)
                                c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(p).build())
                            }
                        })
                    }
            )

            focusPos?.let { p ->
                Box(
                    Modifier
                        .offset { IntOffset((p.x - ringPx).roundToInt(), (p.y - ringPx).roundToInt()) }
                        .size(64.dp)
                        .border(2.dp, Yellow, CircleShape)
                )
            }

            if (countdown > 0) {
                Text(
                    countdown.toString(), color = Color.White, fontSize = 96.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center)
                )
            }

            if (recording != null) {
                Row(
                    Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                        .clip(CircleShape).background(Color(0x99000000))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Color.Red))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "%02d:%02d".format(recSeconds / 60, recSeconds % 60),
                        color = Color.White, fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Top bar
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(64.dp).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TopText(flash.label) { flash = FlashState.values()[(flash.ordinal + 1) % 3] }
            TopText(if (timerSec == 0) "⏱" else "⏱ ${timerSec}s", active = timerSec > 0) {
                timerSec = when (timerSec) { 0 -> 3; 3 -> 10; else -> 0 }
            }
            TopText("AI") { toast("AI mode jald aayega") }
            TopText(if (ratioWide) "16:9" else "4:3") {
                if (isVideo) toast("Video 16:9 me hi hota hai") else wide = !wide
            }
            Box {
                TopText("⋮") { menuOpen = true }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Grid lines: ${if (grid) "ON" else "OFF"}") },
                        onClick = { grid = !grid; menuOpen = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Mirror selfie: ${if (mirror) "ON" else "OFF"}") },
                        onClick = { mirror = !mirror; menuOpen = false }
                    )
                }
            }
        }

        // Bottom controls
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (showFilters) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Filter.values().forEach
