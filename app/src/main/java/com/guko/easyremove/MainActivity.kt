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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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

private val VoidBlack = Color(0xFF050705)
private val CardBlack = Color(0xFF0D120D)
private val NeonGreen = Color(0xFF39FF14)
private val DimGreen = Color(0xFF1A3A15)
private val DeleteRed = Color(0xFFFF2A55)
private val QueueAmber = Color(0xFFFFB800)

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

    // Pause both BGM and random song whenever the app is minimized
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
                    runCatching {
                        if (bgmPlayer?.isPlaying == true) bgmPlayer.pause()
                    }
                    runCatching {
                        if (activeRandomPlayer?.isPlaying == true) activeRandomPlayer?.pause()
                    }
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
    var offsetX by remember { mutableFloatStateOf(0f) }
    var pendingDelete by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var history by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var statusText by remember { mutableStateOf("LEFT: QUEUE DELETE  |  RIGHT: KEEP") }
    var lastTiltTriggerMs by remember { mutableLongStateOf(0L) }
    var pendingLegacyRecoverySender by remember { mutableStateOf<IntentSender?>(null) }

    fun reloadLibrary() {
        photos = loadPhotos(context, screenshotsOnly)
        currentIndex = 0
        offsetX = 0f
        pendingDelete = emptyList()
        history = emptyList()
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
        offsetX = 0f
    }

    val legacyRecoveryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        pendingLegacyRecoverySender = null
        if (res.resultCode == Activity.RESULT_OK) {
            statusText = "APPROVED — TAP DELETE QUEUED AGAIN"
        } else {
            statusText = "DELETE CANCELLED — QUEUE KEPT"
        }
    }

    LaunchedEffect(hasPermission, screenshotsOnly) {
        if (hasPermission) reloadLibrary()
    }

    fun queueDelete(uri: Uri) {
        playSfx(sfxBank.delete)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (uri !in pendingDelete) pendingDelete = pendingDelete + uri
        history = history + HistoryEntry.QueuedDelete(uri)
        currentIndex += 1
        offsetX = 0f
        statusText = "QUEUED (${pendingDelete.size})"
    }

    fun keepPhoto(uri: Uri) {
        playSfx(sfxBank.keep)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        history = history + HistoryEntry.Kept(uri)
        currentIndex += 1
        offsetX = 0f
        statusText = "KEPT"
    }

    val currentPhotosState by rememberUpdatedState(photos)
    val currentIndexState by rememberUpdatedState(currentIndex)
    val hasPermissionState by rememberUpdatedState(hasPermission)

    DisposableEffect(tiltEnabled) {
        if (!tiltEnabled) return@DisposableEffect onDispose {}
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return@DisposableEffect onDispose {}
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return@DisposableEffect onDispose {}

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (!hasPermissionState) return
                val list = currentPhotosState
                val idx = currentIndexState
                if (idx >= list.size) return

                val x = event.values[0]
                val now = System.currentTimeMillis()
                if (abs(x) < 2.2f) {
                    offsetX = 0f
                    return
                }
                offsetX = (-x * 45f).coerceIn(-360f, 360f)

                if (now - lastTiltTriggerMs < 750L) return
                val uri = list[idx]
                if (x > 5.2f) {
                    lastTiltTriggerMs = now
                    queueDelete(uri)
                } else if (x < -5.2f) {
                    lastTiltTriggerMs = now
                    keepPhoto(uri)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose {
            runCatching { sensorManager.unregisterListener(listener) }
            offsetX = 0f
        }
    }

    fun undoLast() {
        val last = history.lastOrNull() ?: return
        playSfx(sfxBank.undo)
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        history = history.dropLast(1)
        if (last is HistoryEntry.QueuedDelete) {
            pendingDelete = pendingDelete.filterNot { it == last.uri }
        }
        currentIndex = (currentIndex - 1).coerceAtLeast(0)
        offsetX = 0f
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

    val dragFraction = (abs(offsetX) / 260f).coerceIn(0f, 1f)
    val targetGlowColor = when {
        offsetX < -80f -> DeleteRed
        offsetX > 80f -> NeonGreen
        pendingDelete.isNotEmpty() -> QueueAmber.copy(alpha = 0.55f)
        else -> NeonGreen.copy(alpha = 0.5f)
    }
    val glowColor by animateColorAsState(targetValue = targetGlowColor, label = "glowColor")
    val glowAlpha by animateFloatAsState(
        targetValue = (0.28f + dragFraction * 0.52f).coerceIn(0f, 0.85f),
        label = "glowAlpha"
    )
    val cardScale by animateFloatAsState(
        targetValue = 1f - (dragFraction * 0.04f),
        label = "cardScale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VoidBlack)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Header row: Title + Counter + Undo (prevents vertical wrapping)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "EASYREMOVE",
                        color = NeonGreen,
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
                                    .background(DeleteRed.copy(alpha = 0.2f))
                                    .border(1.dp, DeleteRed, CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "Q:${pendingDelete.size}",
                                    color = DeleteRed,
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
                            color = NeonGreen.copy(alpha = 0.8f),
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
                                color = if (history.isNotEmpty()) NeonGreen else NeonGreen.copy(alpha = 0.3f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Controls row: Mode + Tilt + Audio buttons (fits cleanly on narrow phones)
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
                                    if (screenshotsOnly) "SCREENSHOTS" else "ALL",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = DimGreen,
                                selectedLabelColor = NeonGreen,
                                containerColor = CardBlack,
                                labelColor = NeonGreen.copy(alpha = 0.7f)
                            )
                        )

                        FilterChip(
                            selected = tiltEnabled,
                            onClick = {
                                playSfx(sfxBank.switchMode)
                                tiltEnabled = !tiltEnabled
                                statusText = if (tiltEnabled) "TILT ON" else "TILT OFF"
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
                                selectedContainerColor = NeonGreen.copy(alpha = 0.22f),
                                selectedLabelColor = NeonGreen,
                                containerColor = CardBlack,
                                labelColor = NeonGreen.copy(alpha = 0.7f)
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
                                containerColor = if (bgmEnabled) DimGreen else CardBlack,
                                contentColor = if (bgmEnabled) NeonGreen else NeonGreen.copy(alpha = 0.4f)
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
                                containerColor = if (showVolumeSlider) NeonGreen.copy(alpha = 0.22f) else CardBlack,
                                contentColor = NeonGreen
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

                if (showVolumeSlider) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardBlack)
                            .border(1.dp, NeonGreen.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "BGM VOL",
                            color = NeonGreen,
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
                                thumbColor = NeonGreen,
                                activeTrackColor = NeonGreen,
                                inactiveTrackColor = DimGreen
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
                        color = NeonGreen,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = { permLauncher.launch(permission) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonGreen,
                            contentColor = VoidBlack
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
                        color = NeonGreen,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black
                    )
                    if (pendingDelete.isNotEmpty()) {
                        Button(
                            onClick = { flushBatchDelete() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DeleteRed,
                                contentColor = VoidBlack
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("DELETE QUEUED (${pendingDelete.size})", fontWeight = FontWeight.Black)
                        }
                    }
                    Button(
                        onClick = { reloadLibrary() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DimGreen,
                            contentColor = NeonGreen
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("RELOAD", fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                val currentUri = photos[currentIndex]
                val borderColor = when {
                    offsetX < -100f -> DeleteRed
                    offsetX > 100f -> NeonGreen
                    else -> NeonGreen.copy(alpha = 0.45f)
                }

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

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .offset { IntOffset(offsetX.roundToInt(), 0) }
                            .scale(cardScale)
                            .rotate(offsetX / 45f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(CardBlack)
                            .border(2.dp, borderColor, RoundedCornerShape(20.dp))
                            .pointerInput(currentUri) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        when {
                                            offsetX < -220f -> queueDelete(currentUri)
                                            offsetX > 220f -> keepPhoto(currentUri)
                                            else -> offsetX = 0f
                                        }
                                    },
                                    onDragCancel = { offsetX = 0f },
                                    onHorizontalDrag = { _, dragAmount ->
                                        offsetX += dragAmount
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

                        if (offsetX < -100f) {
                            Text(
                                text = "QUEUE DELETE",
                                color = DeleteRed,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(20.dp)
                            )
                        } else if (offsetX > 100f) {
                            Text(
                                text = "KEEP",
                                color = NeonGreen,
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

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 6.dp)
            ) {
                Text(
                    text = statusText,
                    color = NeonGreen.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    maxLines = 1
                )

                // Always show DELETE QUEUED button whenever at least 1 photo is queued
                if (hasPermission && currentIndex < photos.size && pendingDelete.isNotEmpty()) {
                    Button(
                        onClick = { flushBatchDelete() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DeleteRed,
                            contentColor = VoidBlack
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
                                containerColor = DeleteRed.copy(alpha = 0.2f),
                                contentColor = DeleteRed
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
                                containerColor = DimGreen,
                                contentColor = NeonGreen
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
