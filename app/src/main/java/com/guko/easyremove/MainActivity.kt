package com.guko.easyremove

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

private enum class AppMode { CLEANER, EDITOR }

private data class AppTheme(
    val name: String,
    val bg: Color,
    val card: Color,
    val accent: Color,
    val dimAccent: Color,
    val delete: Color,
    val amber: Color
)

private val AppThemes = listOf(
    AppTheme(
        name = "CYBER",
        bg = Color(0xFF050705),
        card = Color(0xFF0D120D),
        accent = Color(0xFF39FF14),
        dimAccent = Color(0xFF1A3A15),
        delete = Color(0xFFFF2A55),
        amber = Color(0xFFFFB800)
    ),
    AppTheme(
        name = "CHERRY",
        bg = Color(0xFF110508),
        card = Color(0xFF1E0B11),
        accent = Color(0xFFFF5C8A),
        dimAccent = Color(0xFF471625),
        delete = Color(0xFFFF2A55),
        amber = Color(0xFFFFB3C6)
    ),
    AppTheme(
        name = "CRIMSON",
        bg = Color(0xFF0D0304),
        card = Color(0xFF1B0709),
        accent = Color(0xFFFF2E4C),
        dimAccent = Color(0xFF4A0E16),
        delete = Color(0xFFFF758F),
        amber = Color(0xFFFF9E00)
    ),
    AppTheme(
        name = "BLUE",
        bg = Color(0xFF050912),
        card = Color(0xFF0B1424),
        accent = Color(0xFF38BDF8),
        dimAccent = Color(0xFF12304D),
        delete = Color(0xFFFF4D6D),
        amber = Color(0xFFFBBF24)
    ),
    AppTheme(
        name = "AMBER",
        bg = Color(0xFF0E0B07),
        card = Color(0xFF19130C),
        accent = Color(0xFFFFB800),
        dimAccent = Color(0xFF3D2C0A),
        delete = Color(0xFFFF453A),
        amber = Color(0xFFFF9F0A)
    ),
    AppTheme(
        name = "MONO",
        bg = Color(0xFF000000),
        card = Color(0xFF121212),
        accent = Color(0xFFF4F4F5),
        dimAccent = Color(0xFF27272A),
        delete = Color(0xFFEF4444),
        amber = Color(0xFFE4E4E7)
    )
)

private data class BgParticle(
    val xFrac: Float,
    val yFrac: Float,
    val radiusDp: Float,
    val speedY: Float,
    val alpha: Float
)

private sealed interface HistoryEntry {
    val uri: Uri
    data class Kept(override val uri: Uri) : HistoryEntry
    data class QueuedDelete(override val uri: Uri) : HistoryEntry
}

private data class SfxBank(
    val pool: SoundPool,
    val keep: Int,
    val delete: Int,
    val allDelete: Int,
    val switchMode: Int,
    val undo: Int
)

private fun createSfxBank(context: Context): SfxBank {
    val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    val pool = SoundPool.Builder().setMaxStreams(5).setAudioAttributes(attrs).build()
    fun safeLoad(resId: Int): Int = runCatching { pool.load(context, resId, 1) }.getOrDefault(0)
    return SfxBank(
        pool = pool,
        keep = safeLoad(R.raw.keep),
        delete = safeLoad(R.raw.delete),
        allDelete = safeLoad(R.raw.all_delete),
        switchMode = safeLoad(R.raw.switch_mode),
        undo = safeLoad(R.raw.undo)
    )
}

private fun loadPhotos(context: Context, screenshotsOnly: Boolean): List<Uri> {
    val result = mutableListOf<Uri>()
    val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH)
    } else {
        arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATA)
    }
    val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

    runCatching {
        context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
            } else {
                cursor.getColumnIndex(MediaStore.Images.Media.DATA)
            }

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val pathHint = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                if (!screenshotsOnly || pathHint.contains("Screenshot", ignoreCase = true)) {
                    result.add(ContentUris.withAppendedId(collection, id))
                }
            }
        }
    }
    return result
}

private fun renderEditedBitmap(
    context: Context,
    uri: Uri,
    rotationDeg: Int,
    brightness: Float,
    cropZoom: Float
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, bounds) }
    val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
    val sample = (maxDim / 1600).coerceAtLeast(1)

    val decoded = context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null

    val rotated = if (rotationDeg % 360 != 0) {
        val m = Matrix().apply { postRotate((rotationDeg % 360).toFloat()) }
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
            if (it != decoded) decoded.recycle()
        }
    } else decoded

    val clampedZoom = cropZoom.coerceIn(1f, 2f)
    val cropW = (rotated.width / clampedZoom).roundToInt().coerceAtLeast(1)
    val cropH = (rotated.height / clampedZoom).roundToInt().coerceAtLeast(1)
    val cropX = ((rotated.width - cropW) / 2).coerceAtLeast(0)
    val cropY = ((rotated.height - cropH) / 2).coerceAtLeast(0)

    val cropped = Bitmap.createBitmap(rotated, cropX, cropY, cropW, cropH)
    if (cropped != rotated) rotated.recycle()

    val out = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val delta = brightness * 255f
    val cm = ColorMatrix(
        floatArrayOf(
            1f, 0f, 0f, 0f, delta,
            0f, 1f, 0f, 0f, delta,
            0f, 0f, 1f, 0f, delta,
            0f, 0f, 0f, 1f, 0f
        )
    )
    canvas.drawBitmap(cropped, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
    cropped.recycle()
    return out
}

private fun saveEditedBitmapToGallery(context: Context, bitmap: Bitmap): Boolean {
    val name = "EasyRemove_${System.currentTimeMillis()}.jpg"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/EasyRemove")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val resolver = context.contentResolver
    val targetUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    return runCatching {
        resolver.openOutputStream(targetUri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
        } ?: error("Null output stream")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(targetUri, values, null, null)
        }
        true
    }.getOrElse {
        runCatching { resolver.delete(targetUri, null, null) }
        false
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { EasyRemoveApp() }
    }
}

@Composable
fun EasyRemoveApp() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val activity = context as? ComponentActivity
    val scope = rememberCoroutineScope()

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var mode by remember { mutableStateOf(AppMode.CLEANER) }
    var themeIndex by remember { mutableIntStateOf(0) }
    val theme = AppThemes[themeIndex]

    val particles = remember {
        List(28) {
            BgParticle(
                xFrac = Random.nextFloat(),
                yFrac = Random.nextFloat(),
                radiusDp = Random.nextFloat() * 2.2f + 1.1f,
                speedY = Random.nextFloat() * 0.0014f + 0.0005f,
                alpha = Random.nextFloat() * 0.28f + 0.08f
            )
        }
    }
    var particleTick by remember { mutableLongStateOf(0L) }

    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        )
    }

    var sfxReloadKey by remember { mutableIntStateOf(0) }
    val sfxBank = remember(sfxReloadKey) { createSfxBank(context) }

    DisposableEffect(sfxBank) {
        onDispose { runCatching { sfxBank.pool.release() } }
    }

    fun playSfx(soundId: Int) {
        if (soundId == 0) return
        val streamId = runCatching { sfxBank.pool.play(soundId, 1f, 1f, 1, 0, 1f) }.getOrDefault(0)
        if (streamId == 0) sfxReloadKey += 1
    }

    var bgmEnabled by remember { mutableStateOf(true) }
    var bgmVolume by remember { mutableFloatStateOf(0.25f) }
    var showVolumeSlider by remember { mutableStateOf(false) }
    var isDuckingForRandomSong by remember { mutableStateOf(false) }
    var isAppInForeground by remember { mutableStateOf(true) }

    val bgmPlayer = remember {
        runCatching {
            MediaPlayer.create(context, R.raw.background_music)?.apply {
                isLooping = true
                setVolume(0.25f, 0.25f)
            }
        }.getOrNull()
    }
    var activeRandomPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun applyBgmState() {
        val player = bgmPlayer ?: return
        val shouldPlay = bgmEnabled && isAppInForeground
        val effectiveVol = if (!shouldPlay) 0f else if (isDuckingForRandomSong) bgmVolume * 0.2f else bgmVolume
        runCatching { player.setVolume(effectiveVol, effectiveVol) }
        if (shouldPlay && !player.isPlaying) runCatching { player.start() }
        else if (!shouldPlay && player.isPlaying) runCatching { player.pause() }
    }

    LaunchedEffect(bgmEnabled, bgmVolume, isDuckingForRandomSong, isAppInForeground) {
        applyBgmState()
    }

    DisposableEffect(activity) {
        val lifecycle = activity?.lifecycle ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isAppInForeground = true
                    hasPermission = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
                    sfxReloadKey += 1
                    applyBgmState()
                    activeRandomPlayer?.let { mp -> if (bgmEnabled) runCatching { mp.start() } }
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isAppInForeground = false
                    runCatching { if (bgmPlayer?.isPlaying == true) bgmPlayer.pause() }
                    runCatching { if (activeRandomPlayer?.isPlaying == true) activeRandomPlayer?.pause() }
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { bgmPlayer?.release() }
            runCatching { activeRandomPlayer?.release() }
        }
    }

    LaunchedEffect(isAppInForeground) {
        while (isAppInForeground) {
            delay(33L)
            particleTick += 1L
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val waitMs = Random.nextLong(from = 180_000L, until = 600_000L)
            delay(waitMs)
            if (!isAppInForeground || !bgmEnabled) continue
            val randomPlayer = runCatching { MediaPlayer.create(context, R.raw.indian_song) }.getOrNull()
            if (randomPlayer != null) {
                activeRandomPlayer = randomPlayer
                isDuckingForRandomSong = true
                randomPlayer.setOnCompletionListener { mp ->
                    runCatching { mp.release() }
                    if (activeRandomPlayer == mp) activeRandomPlayer = null
                    isDuckingForRandomSong = false
                }
                if (runCatching { randomPlayer.start() }.isFailure) {
                    runCatching { randomPlayer.release() }
                    activeRandomPlayer = null
                    isDuckingForRandomSong = false
                }
            }
        }
    }

    var screenshotsOnly by remember { mutableStateOf(true) }
    var tiltEnabled by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var rawOffsetX by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var lastActionDir by remember { mutableIntStateOf(1) }
    var pendingDelete by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var history by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var statusText by remember { mutableStateOf("LEFT: QUEUE DELETE  |  RIGHT: KEEP") }
    var pendingLegacyRecoverySender by remember { mutableStateOf<IntentSender?>(null) }

    // Editor state
    var editorUri by remember { mutableStateOf<Uri?>(null) }
    var editorRotation by remember { mutableIntStateOf(0) }
    var editorBrightness by remember { mutableFloatStateOf(0f) }
    var editorZoom by remember { mutableFloatStateOf(1f) }
    var editorPreview by remember { mutableStateOf<Bitmap?>(null) }
    var isSavingEdit by remember { mutableStateOf(false) }

    // Lighter wrist-friendly tilt settings
    var tiltHoldProgress by remember { mutableFloatStateOf(0f) }
    var tiltHoldDir by remember { mutableIntStateOf(0) }
    var tiltHoldStartMs by remember { mutableLongStateOf(0L) }
    var tiltArmed by remember { mutableStateOf(true) }
    val tiltHoldDurationMs = 340L

    val animatedOffsetX by animateFloatAsState(
        targetValue = rawOffsetX,
        animationSpec = if (isDragging) spring(stiffness = Spring.StiffnessHigh)
        else spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "cardOffsetX"
    )

    fun reloadLibrary() {
        photos = loadPhotos(context, screenshotsOnly)
        currentIndex = 0
        rawOffsetX = 0f
        pendingDelete = emptyList()
        history = emptyList()
        tiltHoldProgress = 0f
        tiltHoldDir = 0
        tiltArmed = true
        if (editorUri == null) editorUri = photos.firstOrNull()
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        if (granted) reloadLibrary()
    }

    val batchDeleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            playSfx(sfxBank.allDelete)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            val deletedSet = pendingDelete.toSet()
            photos = photos.filterNot { it in deletedSet }
            pendingDelete = emptyList()
            history = history.filterNot { it.uri in deletedSet }
            currentIndex = currentIndex.coerceAtMost(photos.size)
            statusText = "BATCH DELETED"
        } else {
            statusText = "DELETE CANCELLED — QUEUE KEPT"
        }
        rawOffsetX = 0f
    }

    val legacyRecoveryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        pendingLegacyRecoverySender = null
        statusText = if (res.resultCode == Activity.RESULT_OK) "APPROVED — TAP DELETE QUEUED AGAIN" else "DELETE CANCELLED — QUEUE KEPT"
    }

    LaunchedEffect(hasPermission, screenshotsOnly) {
        if (hasPermission) reloadLibrary()
    }

    LaunchedEffect(editorUri, editorRotation, editorBrightness, editorZoom, mode) {
        val target = editorUri ?: return@LaunchedEffect
        if (mode != AppMode.EDITOR) return@LaunchedEffect
        editorPreview = withContext(Dispatchers.Default) {
            renderEditedBitmap(context, target, editorRotation, editorBrightness, editorZoom)
        }
    }

    fun queueDelete(uri: Uri) {
        playSfx(sfxBank.delete)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        lastActionDir = -1
        if (uri !in pendingDelete) pendingDelete = pendingDelete + uri
        history = history + HistoryEntry.QueuedDelete(uri)
        currentIndex += 1
        rawOffsetX = 0f
        tiltHoldProgress = 0f
        tiltHoldDir = 0
        statusText = "QUEUED (${pendingDelete.size})"
    }

    fun keepPhoto(uri: Uri) {
        playSfx(sfxBank.keep)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        lastActionDir = 1
        history = history + HistoryEntry.Kept(uri)
        currentIndex += 1
        rawOffsetX = 0f
        tiltHoldProgress = 0f
        tiltHoldDir = 0
        statusText = "KEPT"
    }

    val currentPhotosState by rememberUpdatedState(photos)
    val currentIndexState by rememberUpdatedState(currentIndex)
    val hasPermissionState by rememberUpdatedState(hasPermission)

    DisposableEffect(tiltEnabled, mode) {
        if (!tiltEnabled || mode != AppMode.CLEANER) {
            tiltHoldProgress = 0f
            tiltHoldDir = 0
            tiltArmed = true
            return@DisposableEffect onDispose {}
        }
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return@DisposableEffect onDispose {}
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return@DisposableEffect onDispose {}

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (!hasPermissionState || isDragging) return
                val list = currentPhotosState
                val idx = currentIndexState
                if (idx >= list.size) return

                val x = event.values[0]
                val now = System.currentTimeMillis()

                if (abs(x) < 1.8f) {
                    tiltArmed = true
                    tiltHoldDir = 0
                    tiltHoldProgress = 0f
                    rawOffsetX = 0f
                    return
                }
                if (abs(x) < 2.2f) {
                    tiltHoldDir = 0
                    tiltHoldProgress = 0f
                    rawOffsetX = 0f
                    return
                }
                if (!tiltArmed) return

                rawOffsetX = (-x * 40f).coerceIn(-280f, 280f)
                val targetDir = when {
                    x > 4.0f -> -1
                    x < -4.0f -> 1
                    else -> 0
                }
                if (targetDir == 0) {
                    tiltHoldDir = 0
                    tiltHoldProgress = 0f
                    return
                }
                if (tiltHoldDir != targetDir) {
                    tiltHoldDir = targetDir
                    tiltHoldStartMs = now
                    tiltHoldProgress = 0f
                    return
                }

                val progress = ((now - tiltHoldStartMs).toFloat() / tiltHoldDurationMs).coerceIn(0f, 1f)
                tiltHoldProgress = progress
                if (progress >= 1f) {
                    tiltArmed = false
                    tiltHoldProgress = 0f
                    tiltHoldDir = 0
                    val uri = list[idx]
                    if (targetDir == -1) queueDelete(uri) else keepPhoto(uri)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose {
            runCatching { sensorManager.unregisterListener(listener) }
            rawOffsetX = 0f
            tiltHoldProgress = 0f
            tiltHoldDir = 0
            tiltArmed = true
        }
    }

    fun undoLast() {
        val last = history.lastOrNull() ?: return
        playSfx(sfxBank.undo)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        lastActionDir = if (last is HistoryEntry.QueuedDelete) 1 else -1
        history = history.dropLast(1)
        if (last is HistoryEntry.QueuedDelete) pendingDelete = pendingDelete.filterNot { it == last.uri }
        currentIndex = (currentIndex - 1).coerceAtLeast(0)
        rawOffsetX = 0f
        tiltHoldProgress = 0f
        tiltHoldDir = 0
        statusText = "UNDONE"
    }

    fun flushBatchDelete() {
        if (pendingDelete.isEmpty()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intentSender = MediaStore.createDeleteRequest(context.contentResolver, pendingDelete).intentSender
            batchDeleteLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
        } else {
            var removed = 0
            val remaining = mutableListOf<Uri>()
            for (uri in pendingDelete) {
                try {
                    removed += context.contentResolver.delete(uri, null, null)
                } catch (secEx: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && secEx is RecoverableSecurityException) {
                        remaining.add(uri)
                        if (pendingLegacyRecoverySender == null) {
                            pendingLegacyRecoverySender = secEx.userAction.actionIntent.intentSender
                        }
                    } else remaining.add(uri)
                } catch (_: Exception) {
                    remaining.add(uri)
                }
            }
            val deletedSet = pendingDelete.toSet() - remaining.toSet()
            if (deletedSet.isNotEmpty()) playSfx(sfxBank.allDelete)
            photos = photos.filterNot { it in deletedSet }
            history = history.filterNot { it.uri in deletedSet }
            pendingDelete = remaining
            currentIndex = currentIndex.coerceAtMost(photos.size)
            val sender = pendingLegacyRecoverySender
            if (sender != null) {
                statusText = "APPROVE DELETE PROMPT"
                legacyRecoveryLauncher.launch(IntentSenderRequest.Builder(sender).build())
            } else {
                statusText = "DELETED $removed"
            }
        }
    }

    val dragFraction = (abs(animatedOffsetX) / 260f).coerceIn(0f, 1f)
    val glowColor by animateColorAsState(
        targetValue = when {
            animatedOffsetX < -80f || tiltHoldDir == -1 -> theme.delete
            animatedOffsetX > 80f || tiltHoldDir == 1 -> theme.accent
            pendingDelete.isNotEmpty() -> theme.amber.copy(alpha = 0.55f)
            else -> theme.accent.copy(alpha = 0.5f)
        },
        animationSpec = tween(220),
        label = "glowColor"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = (0.28f + dragFraction * 0.52f).coerceIn(0f, 0.85f),
        animationSpec = tween(180),
        label = "glowAlpha"
    )
    val cardScale by animateFloatAsState(
        targetValue = 1f - (dragFraction * 0.04f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "cardScale"
    )

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = theme.card,
                drawerContentColor = theme.accent
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("EASYREMOVE", fontSize = 20.sp, fontWeight = FontWeight.Black, color = theme.accent)
                    Text("MODES", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = theme.accent.copy(alpha = 0.65f))
                    NavigationDrawerItem(
                        label = { Text("Photo Cleaner", fontWeight = FontWeight.Bold) },
                        selected = mode == AppMode.CLEANER,
                        onClick = {
                            mode = AppMode.CLEANER
                            scope.launch { drawerState.close() }
                        }
                    )
                    NavigationDrawerItem(
                        label = { Text("Basic Photo Editor", fontWeight = FontWeight.Bold) },
                        selected = mode == AppMode.EDITOR,
                        onClick = {
                            if (editorUri == null) editorUri = photos.getOrNull(currentIndex) ?: photos.firstOrNull()
                            mode = AppMode.EDITOR
                            scope.launch { drawerState.close() }
                        }
                    )
                    HorizontalDivider(color = theme.accent.copy(alpha = 0.2f))
                    Text("THEMES", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = theme.accent.copy(alpha = 0.65f))
                    AppThemes.forEachIndexed { idx, t ->
                        NavigationDrawerItem(
                            label = { Text(t.name, fontWeight = if (idx == themeIndex) FontWeight.Black else FontWeight.Medium) },
                            selected = idx == themeIndex,
                            onClick = {
                                themeIndex = idx
                                playSfx(sfxBank.switchMode)
                                statusText = "THEME: ${t.name}"
                            }
                        )
                    }
                }
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.bg)
        ) {
            // Subtle drifting background particles
            Canvas(modifier = Modifier.fillMaxSize()) {
                val tick = particleTick
                for (p in particles) {
                    val y = ((p.yFrac + tick * p.speedY) % 1f + 1f) % 1f
                    drawCircle(
                        color = theme.accent.copy(alpha = p.alpha),
                        radius = p.radiusDp.dp.toPx(),
                        center = Offset(p.xFrac * size.width, y * size.height)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconButton(
                                onClick = { scope.launch { drawerState.open() } },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Text("☰", color = theme.accent, fontSize = 18.sp, fontWeight = FontWeight.Black)
                            }
                            Text(
                                text = if (mode == AppMode.CLEANER) "EASYREMOVE" else "EDITOR",
                                color = theme.accent,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.2.sp,
                                maxLines = 1
                            )
                        }

                        if (mode == AppMode.CLEANER) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (pendingDelete.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(theme.delete.copy(alpha = 0.2f))
                                            .border(1.dp, theme.delete, CircleShape)
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text("Q:${pendingDelete.size}", color = theme.delete, fontSize = 11.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                                Text(
                                    text = if (photos.isNotEmpty() && currentIndex < photos.size) "${currentIndex + 1}/${photos.size}" else "0/${photos.size}",
                                    color = theme.accent.copy(alpha = 0.8f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                TextButton(
                                    onClick = { undoLast() },
                                    enabled = history.isNotEmpty(),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text(
                                        "UNDO",
                                        color = if (history.isNotEmpty()) theme.accent else theme.accent.copy(alpha = 0.3f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Black,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    if (mode == AppMode.CLEANER) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = screenshotsOnly,
                                    onClick = {
                                        playSfx(sfxBank.switchMode)
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        screenshotsOnly = !screenshotsOnly
                                    },
                                    label = { Text(if (screenshotsOnly) "SHOTS" else "ALL", fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = theme.dimAccent,
                                        selectedLabelColor = theme.accent,
                                        containerColor = theme.card,
                                        labelColor = theme.accent.copy(alpha = 0.7f)
                                    )
                                )
                                FilterChip(
                                    selected = tiltEnabled,
                                    onClick = {
                                        playSfx(sfxBank.switchMode)
                                        tiltEnabled = !tiltEnabled
                                        statusText = if (tiltEnabled) "SOFT TILT ON" else "TILT OFF"
                                    },
                                    label = { Text(if (tiltEnabled) "TILT ON" else "TILT OFF", fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = theme.accent.copy(alpha = 0.22f),
                                        selectedLabelColor = theme.accent,
                                        containerColor = theme.card,
                                        labelColor = theme.accent.copy(alpha = 0.7f)
                                    )
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        playSfx(sfxBank.switchMode)
                                        themeIndex = (themeIndex + 1) % AppThemes.size
                                        statusText = "THEME: ${AppThemes[themeIndex].name}"
                                    },
                                    label = { Text(theme.name, fontSize = 10.sp, fontWeight = FontWeight.Bold, overflow = TextOverflow.Ellipsis) },
                                    colors = FilterChipDefaults.filterChipColors(containerColor = theme.card, labelColor = theme.accent)
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                FilledTonalIconButton(
                                    onClick = {
                                        bgmEnabled = !bgmEnabled
                                        statusText = if (bgmEnabled) "BGM ON" else "BGM MUTED"
                                    },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = if (bgmEnabled) theme.dimAccent else theme.card,
                                        contentColor = if (bgmEnabled) theme.accent else theme.accent.copy(alpha = 0.4f)
                                    ),
                                    modifier = Modifier.size(34.dp)
                                ) { Text(if (bgmEnabled) "♪" else "×", fontWeight = FontWeight.Black, fontSize = 14.sp) }

                                FilledTonalIconButton(
                                    onClick = { showVolumeSlider = !showVolumeSlider },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = if (showVolumeSlider) theme.accent.copy(alpha = 0.22f) else theme.card,
                                        contentColor = theme.accent
                                    ),
                                    modifier = Modifier.size(34.dp)
                                ) { Text("${(bgmVolume * 100).roundToInt()}%", fontWeight = FontWeight.Bold, fontSize = 9.sp) }
                            }
                        }

                        AnimatedVisibility(visible = tiltEnabled && tiltHoldProgress > 0f) {
                            LinearProgressIndicator(
                                progress = { tiltHoldProgress },
                                color = if (tiltHoldDir == -1) theme.delete else theme.accent,
                                trackColor = theme.card,
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                            )
                        }

                        AnimatedVisibility(visible = showVolumeSlider) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(theme.card)
                                    .border(1.dp, theme.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("BGM VOL", color = theme.accent, fontSize = 11.sp, fontWeight = FontWeight.Black)
                                Slider(
                                    value = bgmVolume,
                                    onValueChange = { value ->
                                        bgmVolume = value
                                        if (value > 0f && !bgmEnabled) bgmEnabled = true
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = theme.accent,
                                        activeTrackColor = theme.accent,
                                        inactiveTrackColor = theme.dimAccent
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                if (!hasPermission) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("GRANT PHOTO ACCESS TO START", color = theme.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Button(
                            onClick = { permLauncher.launch(permission) },
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("ALLOW ACCESS", fontWeight = FontWeight.Black) }
                    }
                } else if (mode == AppMode.EDITOR) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(theme.card)
                                .border(1.dp, theme.accent.copy(alpha = 0.4f), RoundedCornerShape(20.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = editorPreview
                            if (bmp != null) {
                                androidx.compose.foundation.Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Edited photo",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text("NO PHOTO SELECTED", color = theme.accent.copy(alpha = 0.7f))
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                            Text("BRIGHTNESS: ${(editorBrightness * 100).roundToInt()}%", color = theme.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Slider(
                                value = editorBrightness,
                                onValueChange = { editorBrightness = it },
                                valueRange = -0.5f..0.5f,
                                colors = SliderDefaults.colors(thumbColor = theme.accent, activeTrackColor = theme.accent)
                            )
                            Text("CROP ZOOM: ${String.format("%.1fx", editorZoom)}", color = theme.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Slider(
                                value = editorZoom,
                                onValueChange = { editorZoom = it },
                                valueRange = 1f..2f,
                                colors = SliderDefaults.colors(thumbColor = theme.accent, activeTrackColor = theme.accent)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { editorRotation = (editorRotation + 90) % 360 },
                                    colors = ButtonDefaults.buttonColors(containerColor = theme.dimAccent, contentColor = theme.accent),
                                    modifier = Modifier.weight(1f)
                                ) { Text("ROTATE 90°", fontWeight = FontWeight.Bold, fontSize = 11.sp) }
                                Button(
                                    onClick = {
                                        editorRotation = 0
                                        editorBrightness = 0f
                                        editorZoom = 1f
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = theme.card, contentColor = theme.accent),
                                    modifier = Modifier.weight(1f)
                                ) { Text("RESET", fontWeight = FontWeight.Bold, fontSize = 11.sp) }
                                Button(
                                    enabled = !isSavingEdit && editorPreview != null,
                                    onClick = {
                                        val bmp = editorPreview ?: return@Button
                                        isSavingEdit = true
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) { saveEditedBitmapToGallery(context, bmp) }
                                            isSavingEdit = false
                                            statusText = if (ok) "SAVED TO PICTURES/EASYREMOVE" else "SAVE FAILED"
                                            mode = AppMode.CLEANER
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.bg),
                                    modifier = Modifier.weight(1f)
                                ) { Text(if (isSavingEdit) "..." else "SAVE", fontWeight = FontWeight.Black, fontSize = 11.sp) }
                            }
                        }
                    }
                } else if (currentIndex >= photos.size) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (photos.isEmpty()) "NO PHOTOS FOUND" else "REVIEW DONE!", color = theme.accent, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        if (pendingDelete.isNotEmpty()) {
                            Button(
                                onClick = { flushBatchDelete() },
                                colors = ButtonDefaults.buttonColors(containerColor = theme.delete, contentColor = theme.bg),
                                shape = RoundedCornerShape(12.dp)
                            ) { Text("DELETE QUEUED (${pendingDelete.size})", fontWeight = FontWeight.Black) }
                        }
                        Button(
                            onClick = { reloadLibrary() },
                            colors = ButtonDefaults.buttonColors(containerColor = theme.dimAccent, contentColor = theme.accent),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("RELOAD", fontWeight = FontWeight.Bold) }
                    }
                } else {
                    val borderColor by animateColorAsState(
                        targetValue = when {
                            animatedOffsetX < -100f || tiltHoldDir == -1 -> theme.delete
                            animatedOffsetX > 100f || tiltHoldDir == 1 -> theme.accent
                            else -> theme.accent.copy(alpha = 0.45f)
                        },
                        animationSpec = tween(160),
                        label = "borderColor"
                    )

                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .alpha(glowAlpha)
                                .blur(34.dp)
                                .background(
                                    brush = Brush.radialGradient(colors = listOf(glowColor, Color.Transparent)),
                                    shape = RoundedCornerShape(28.dp)
                                )
                        )

                        AnimatedContent(
                            targetState = currentIndex,
                            transitionSpec = {
                                val dir = lastActionDir
                                (slideInHorizontally(animationSpec = tween(220)) { w -> if (dir < 0) w / 3 else -w / 3 } + fadeIn(tween(180))) togetherWith
                                    (slideOutHorizontally(animationSpec = tween(220)) { w -> if (dir < 0) -w / 2 else w / 2 } + fadeOut(tween(160)))
                            },
                            label = "photoTransition"
                        ) { idx ->
                            val currentUri = photos.getOrNull(idx) ?: return@AnimatedContent
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .offset { IntOffset(animatedOffsetX.roundToInt(), 0) }
                                    .scale(cardScale)
                                    .rotate(animatedOffsetX / 45f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(theme.card)
                                    .border(2.dp, borderColor, RoundedCornerShape(20.dp))
                                    .pointerInput(currentUri) {
                                        detectHorizontalDragGestures(
                                            onDragStart = { isDragging = true },
                                            onDragEnd = {
                                                isDragging = false
                                                when {
                                                    rawOffsetX < -210f -> queueDelete(currentUri)
                                                    rawOffsetX > 210f -> keepPhoto(currentUri)
                                                    else -> rawOffsetX = 0f
                                                }
                                            },
                                            onDragCancel = {
                                                isDragging = false
                                                rawOffsetX = 0f
                                            },
                                            onHorizontalDrag = { _, dragAmount -> rawOffsetX += dragAmount }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = currentUri,
                                    contentDescription = "Photo to review",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )

                                if (animatedOffsetX < -100f || tiltHoldDir == -1) {
                                    Text(
                                        "QUEUE DELETE",
                                        color = theme.delete,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.Black,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(20.dp)
                                    )
                                } else if (animatedOffsetX > 100f || tiltHoldDir == 1) {
                                    Text(
                                        "KEEP",
                                        color = theme.accent,
                                        fontSize = 28.sp,
                                        fontWeight = FontWeight.Black,
                                        modifier = Modifier.align(Alignment.TopStart).padding(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (mode == AppMode.CLEANER) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 6.dp)
                    ) {
                        Text(statusText, color = theme.accent.copy(alpha = 0.75f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1)

                        AnimatedVisibility(visible = hasPermission && currentIndex < photos.size && pendingDelete.isNotEmpty()) {
                            Button(
                                onClick = { flushBatchDelete() },
                                colors = ButtonDefaults.buttonColors(containerColor = theme.delete, contentColor = theme.bg),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) { Text("DELETE QUEUED (${pendingDelete.size})", fontWeight = FontWeight.Black, fontSize = 13.sp) }
                        }

                        if (hasPermission && currentIndex < photos.size) {
                            val currentUri = photos[currentIndex]
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { queueDelete(currentUri) },
                                    colors = ButtonDefaults.buttonColors(containerColor = theme.delete.copy(alpha = 0.2f), contentColor = theme.delete),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) { Text("QUEUE DELETE", fontWeight = FontWeight.Black, fontSize = 12.sp, softWrap = false) }

                                Button(
                                    onClick = { keepPhoto(currentUri) },
                                    colors = ButtonDefaults.buttonColors(containerColor = theme.dimAccent, contentColor = theme.accent),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).height(48.dp)
                                ) { Text("KEEP", fontWeight = FontWeight.Black, fontSize = 12.sp, softWrap = false) }
                            }
                        }
                    }
                }
            }
        }
    }
}
