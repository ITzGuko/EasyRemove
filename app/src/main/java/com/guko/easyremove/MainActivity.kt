package com.guko.easyremove

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            EasyRemoveApp()
        }
    }
}

@Composable
fun EasyRemoveApp() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val activity = context as? ComponentActivity

    var themeIndex by remember { mutableIntStateOf(0) }
    val theme = AppThemes[themeIndex]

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
        if (shouldPlay && !player.isPlaying) {
            runCatching { player.start() }
        } else if (!shouldPlay && player.isPlaying) {
            runCatching { player.pause() }
        }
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
                    activeRandomPlayer?.let { mp ->
                        if (bgmEnabled) runCatching { mp.start() }
                    }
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
                val started = runCatching { randomPlayer.start() }.isSuccess
                if (!started) {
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
    var lastActionDir by remember { mutableIntStateOf(1) } // -1 delete, 1 keep
    var pendingDelete by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var history by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var statusText by remember { mutableStateOf("LEFT: QUEUE DELETE  |  RIGHT: KEEP") }
    var pendingLegacyRecoverySender by remember { mutableStateOf<IntentSender?>(null) }

    // Hold-to-confirm tilt state
    var tiltHoldProgress by remember { mutableFloatStateOf(0f) }
    var tiltHoldDir by remember { mutableIntStateOf(0) } // -1 left/delete, 1 right/keep, 0 none
    var tiltHoldStartMs by remember { mutableLongStateOf(0L) }
    var tiltArmed by remember { mutableStateOf(true) }
    val tiltHoldDurationMs = 550L

    val animatedOffsetX by animateFloatAsState(
        targetValue = rawOffsetX,
        animationSpec = if (isDragging) {
            spring(stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
        },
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
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (granted) reloadLibrary()
    }

    val batchDeleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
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

    val legacyRecoveryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        pendingLegacyRecoverySender = null
        statusText = if (res.resultCode == Activity.RESULT_OK) {
            "APPROVED — TAP DELETE QUEUED AGAIN"
        } else {
            "DELETE CANCELLED — QUEUE KEPT"
        }
    }

    LaunchedEffect(hasPermission, screenshotsOnly) {
        if (hasPermission) reloadLibrary()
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

    // Hold-to-confirm accelerometer tilt with deadzone + re-arm latch
    DisposableEffect(tiltEnabled) {
        if (!tiltEnabled) {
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

                // Re-arm only after returning near neutral
                if (abs(x) < 2.5f) {
                    tiltArmed = true
                    tiltHoldDir = 0
                    tiltHoldProgress = 0f
                    rawOffsetX = 0f
                    return
                }

                // Wider deadzone prevents jitter from natural hand angle
                if (abs(x) < 3.0f) {
                    tiltHoldDir = 0
                    tiltHoldProgress = 0f
                    rawOffsetX = 0f
                    return
                }

                if (!tiltArmed) return

                rawOffsetX = (-x * 36f).coerceIn(-280f, 280f)
                val targetDir = when {
                    x > 5.5f -> -1 // tilt left -> delete
                    x < -5.5f -> 1 // tilt right -> keep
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

                val elapsed = now - tiltHoldStartMs
                val progress = (elapsed.toFloat() / tiltHoldDurationMs.toFloat()).coerceIn(0f, 1f)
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
        if (last is HistoryEntry.QueuedDelete) {
            pendingDelete = pendingDelete.filterNot { it == last.uri }
        }
        currentIndex = (currentIndex - 1).coerceAtLeast(0)
        rawOffsetX = 0f
        tiltHoldProgress = 0f
        tiltHoldDir = 0
        statusText = "UNDONE"
    }

    fun flushBatchDelete() {
        if (pendingDelete.isEmpty()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intentSender = MediaStore.createDeleteRequest(
                context.contentResolver,
                pendingDelete
            ).intentSender
            batchDeleteLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
        } else {
            var removed = 0
            val remaining = mutableListOf<Uri>()
            for (uri in pendingDelete) {
                try {
                    removed += context.contentResolver.delete(uri, null, null)
                } catch (secEx: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        secEx is RecoverableSecurityException
                    ) {
                        remaining.add(uri)
                        if (pendingLegacyRecoverySender == null) {
                            pendingLegacyRecoverySender = secEx.userAction.actionIntent.intentSender
                        }
                    } else {
                        remaining.add(uri)
                    }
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
    val targetGlowColor = when {
        animatedOffsetX < -80f || tiltHoldDir == -1 -> theme.delete
        animatedOffsetX > 80f || tiltHoldDir == 1 -> theme.accent
        pendingDelete.isNotEmpty() -> theme.amber.copy(alpha = 0.55f)
        else -> theme.accent.copy(alpha = 0.5f)
    }
    val glowColor by animateColorAsState(
        targetValue = targetGlowColor,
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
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
                    Text(
                        text = "EASYREMOVE",
                        color = theme.accent,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.5.sp,
                        maxLines = 1
                    )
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
                                Text(
                                    text = "Q:${pendingDelete.size}",
                                    color = theme.delete,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1
                                )
                            }
                        }
                        Text(
                            text = if (photos.isNotEmpty() && currentIndex < photos.size) {
                                "${currentIndex + 1}/${photos.size}"
                            } else "0/${photos.size}",
                            color = theme.accent.copy(alpha = 0.8f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        TextButton(
                            onClick = { undoLast() },
                            enabled = history.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text(
                                text = "UNDO",
                                color = if (history.isNotEmpty()) theme.accent else theme.accent.copy(alpha = 0.3f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = screenshotsOnly,
                            onClick = {
                                playSfx(sfxBank.switchMode)
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                screenshotsOnly = !screenshotsOnly
                            },
                            label = {
                                Text(
                                    if (screenshotsOnly) "SHOTS" else "ALL",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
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
                                statusText = if (tiltEnabled) "HOLD TILT TO CONFIRM" else "TILT OFF"
                            },
                            label = {
                                Text(
                                    if (tiltEnabled) "TILT ON" else "TILT OFF",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            },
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
                            label = {
                                Text(
                                    theme.name,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = theme.card,
                                labelColor = theme.accent
                            )
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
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
                        ) {
                            Text(
                                text = if (bgmEnabled) "♪" else "×",
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp
                            )
                        }

                        FilledTonalIconButton(
                            onClick = { showVolumeSlider = !showVolumeSlider },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = if (showVolumeSlider) theme.accent.copy(alpha = 0.22f) else theme.card,
                                contentColor = theme.accent
                            ),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Text(
                                text = "${(bgmVolume * 100).roundToInt()}%",
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Hold-to-confirm tilt progress bar
                AnimatedVisibility(visible = tiltEnabled && tiltHoldProgress > 0f) {
                    LinearProgressIndicator(
                        progress = { tiltHoldProgress },
                        color = if (tiltHoldDir == -1) theme.delete else theme.accent,
                        trackColor = theme.card,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp))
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
                        Text(
                            text = "BGM VOL",
                            color = theme.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black
                        )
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

            if (!hasPermission) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "GRANT PHOTO ACCESS TO START CLEANING",
                        color = theme.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = { permLauncher.launch(permission) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = theme.accent,
                            contentColor = theme.bg
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("ALLOW ACCESS", fontWeight = FontWeight.Black)
                    }
                }
            } else if (currentIndex >= photos.size) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (photos.isEmpty()) "NO PHOTOS FOUND" else "REVIEW DONE!",
                        color = theme.accent,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black
                    )
                    if (pendingDelete.isNotEmpty()) {
                        Button(
                            onClick = { flushBatchDelete() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = theme.delete,
                                contentColor = theme.bg
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("DELETE QUEUED (${pendingDelete.size})", fontWeight = FontWeight.Black)
                        }
                    }
                    Button(
                        onClick = { reloadLibrary() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = theme.dimAccent,
                            contentColor = theme.accent
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("RELOAD", fontWeight = FontWeight.Bold)
                    }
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .alpha(glowAlpha)
                            .blur(34.dp)
                            .background(
                                brush = Brush.radialGradient(
                                    colors = listOf(glowColor, Color.Transparent)
                                ),
                                shape = RoundedCornerShape(28.dp)
                            )
                    )

                    AnimatedContent(
                        targetState = currentIndex,
                        transitionSpec = {
                            val dir = lastActionDir
                            (slideInHorizontally(animationSpec = tween(220)) { width ->
                                if (dir < 0) width / 3 else -width / 3
                            } + fadeIn(tween(180))) togetherWith (
                                slideOutHorizontally(animationSpec = tween(220)) { width ->
                                    if (dir < 0) -width / 2 else width / 2
                                } + fadeOut(tween(160))
                            )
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
                                        onHorizontalDrag = { _, dragAmount ->
                                            rawOffsetX += dragAmount
                                        }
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
                                    text = "QUEUE DELETE",
                                    color = theme.delete,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(20.dp)
                                )
                            } else if (animatedOffsetX > 100f || tiltHoldDir == 1) {
                                Text(
                                    text = "KEEP",
                                    color = theme.accent,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 6.dp)
            ) {
                Text(
                    text = statusText,
                    color = theme.accent.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    maxLines = 1
                )

                AnimatedVisibility(
                    visible = hasPermission && currentIndex < photos.size && pendingDelete.isNotEmpty()
                ) {
                    Button(
                        onClick = { flushBatchDelete() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = theme.delete,
                            contentColor = theme.bg
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Text(
                            text = "DELETE QUEUED (${pendingDelete.size})",
                            fontWeight = FontWeight.Black,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }
                }

                if (hasPermission && currentIndex < photos.size) {
                    val currentUri = photos[currentIndex]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { queueDelete(currentUri) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = theme.delete.copy(alpha = 0.2f),
                                contentColor = theme.delete
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text(
                                text = "QUEUE DELETE",
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        Button(
                            onClick = { keepPhoto(currentUri) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = theme.dimAccent,
                                contentColor = theme.accent
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text(
                                text = "KEEP",
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}
