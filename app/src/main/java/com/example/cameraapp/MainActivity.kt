package com.example.cameraapp

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val Yellow = Color(0xFFFFB800)
private val GlassBg = Color(0x66444444)

enum class FlashState(val label: String, val mode: Int) {
    OFF("⚡ OFF", ImageCapture.FLASH_MODE_OFF),
    AUTO("⚡ AUTO", ImageCapture.FLASH_MODE_AUTO),
    ON("⚡ ON", ImageCapture.FLASH_MODE_ON)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CameraScreen() }
    }
}

@Composable
fun CameraScreen() {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { hasPermission = it }

    LaunchedEffect(Unit) {
        if (!hasPermission) launcher.launch(Manifest.permission.CAMERA)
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

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var wide by remember { mutableStateOf(true) }
    var flash by remember { mutableStateOf(FlashState.OFF) }
    var timerSec by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var zoomSel by remember { mutableFloatStateOf(1f) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var focusPos by remember { mutableStateOf<Offset?>(null) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    var thumb by remember { mutableStateOf<Bitmap?>(null) }
    var aiOn by remember { mutableStateOf(false) }

    val previewView = remember { PreviewView(context) }
    val imageCapture = remember(wide) {
        ImageCapture.Builder()
            .setTargetAspectRatio(if (wide) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3)
            .build()
    }

    // Camera bind (flip ya aspect ratio badalne par dobara)
    LaunchedEffect(lensFacing, wide) {
        val provider = ProcessCameraProvider.getInstance(context).get()
        val preview = Preview.Builder()
            .setTargetAspectRatio(if (wide) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3)
            .build()
            .also { it.setSurfaceProvider(previewView.surfaceProvider) }
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        provider.unbindAll()
        camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
        zoomSel = 1f
    }

    LaunchedEffect(flash, imageCapture) { imageCapture.flashMode = flash.mode }

    LaunchedEffect(focusPos) {
        if (focusPos != null) {
            delay(900)
            focusPos = null
        }
    }

    LaunchedEffect(lastUri) {
        val u = lastUri ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.IO) {
            try {
                val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                context.contentResolver.openInputStream(u)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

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

    fun capture() {
        scope.launch {
            if (timerSec > 0) {
                for (i in timerSec downTo 1) {
                    countdown = i
                    delay(1000)
                }
                countdown = 0
            }
            takePhoto(context, imageCapture) { lastUri = it }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {

        // ---------- Preview ----------
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp)
                .fillMaxWidth()
                .aspectRatio(if (wide) 9f / 16f else 3f / 4f)
        ) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

            // Tap to focus
            Box(
                Modifier.fillMaxSize().pointerInput(camera) {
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
                    countdown.toString(),
                    color = Color.White,
                    fontSize = 96.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        // ---------- Top bar ----------
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TopText(flash.label) {
                flash = FlashState.values()[(flash.ordinal + 1) % 3]
            }
            TopText(if (timerSec == 0) "⏱" else "⏱ ${timerSec}s", active = timerSec > 0) {
                timerSec = when (timerSec) { 0 -> 3; 3 -> 10; else -> 0 }
            }
            TopText("AI", active = aiOn) {
                aiOn = !aiOn
                toast("AI mode jald aayega")
            }
            TopText(if (wide) "16:9" else "4:3") { wide = !wide }
            TopText("⋮") { toast("Settings jald aayengi") }
        }

        // ---------- Bottom controls ----------
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                RoundButton("◎", 52) { toast("Scan jald aayega") }

                Row(
                    Modifier.clip(CircleShape).background(GlassBg).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(0.6f, 1f, 3f).forEach { z ->
                        val sel = zoomSel == z
                        val label = when (z) { 0.6f -> "0.6"; 3f -> "3"; else -> "1x" } +
                            (if (sel && z != 1f) "x" else "")
                        Box(
                            Modifier
                                .size(if (sel) 44.dp else 38.dp)
                                .clip(CircleShape)
                                .background(if (sel) Color(0x99222222) else Color.Transparent)
                                .clickable { setZoom(z) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                color = if (sel) Yellow else Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                RoundButton("✨", 52) { toast("Magic tools jald aayenge") }
            }

            Spacer(Modifier.height(14.dp))

            // Mode tabs
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("NIGHT", "VIDEO", "PHOTO", "PORTRAIT", "108MP").forEach { m ->
                    val sel = m == "PHOTO"
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (sel) GlassBg else Color.Transparent)
                            .clickable { if (!sel) toast("$m mode jald aayega") }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            m,
                            color = if (sel) Yellow else Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Gallery - Shutter - Flip
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(GlassBg)
                        .clickable {
                            val u = lastUri
                            if (u != null) {
                                try {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW)
                                            .setDataAndType(u, "image/*")
                                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    )
                                } catch (e: Exception) {
                                    toast("Gallery nahi khuli")
                                }
                            }
                        }
                ) {
                    thumb?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Box(
                    Modifier
                        .size(80.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .clickable { capture() }
                )

                RoundButton("⟳", 56) {
                    lensFacing =
                        if (lensFacing == CameraSelector.LENS_FACING_BACK)
                            CameraSelector.LENS_FACING_FRONT
                        else CameraSelector.LENS_FACING_BACK
                }
            }
        }
    }
}

@Composable
private fun TopText(text: String, active: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        color = if (active) Yellow else Color.White,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.clickable { onClick() }.padding(8.dp)
    )
}

@Composable
private fun RoundButton(label: String, sizeDp: Int, onClick: () -> Unit) {
    Box(
        Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(GlassBg)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 24.sp)
    }
}

private fun takePhoto(context: Context, imageCapture: ImageCapture, onSaved: (Uri?) -> Unit) {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_${System.currentTimeMillis()}")
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MyCameraApp")
    }
    val options = ImageCapture.OutputFileOptions.Builder(
        context.contentResolver,
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        values
    ).build()

    imageCapture.takePicture(
        options,
        ContextCompat.getMainExecutor(context),
        object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                Toast.makeText(context, "Photo save ho gayi", Toast.LENGTH_SHORT).show()
                onSaved(result.savedUri)
            }

            override fun onError(e: ImageCaptureException) {
                Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    )
}
