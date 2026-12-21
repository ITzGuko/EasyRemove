package com.guko.easyremove

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import kotlin.math.roundToInt

private val VoidBlack = Color(0xFF050705)
private val CardBlack = Color(0xFF0D120D)
private val NeonGreen = Color(0xFF39FF14)
private val DimGreen = Color(0xFF1A3A15)
private val DeleteRed = Color(0xFFFF2A55)

private sealed interface HistoryEntry {
    val uri: Uri
    data class Kept(override val uri: Uri) : HistoryEntry
    data class QueuedDelete(override val uri: Uri) : HistoryEntry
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

    var screenshotsOnly by remember { mutableStateOf(true) }
    var photos by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var pendingDelete by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var history by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var statusText by remember { mutableStateOf("LEFT: QUEUE DELETE  |  RIGHT: KEEP") }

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
        if (granted) {
            reloadLibrary()
        }
    }

    val batchDeleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val deletedSet = pendingDelete.toSet()
            photos = photos.filterNot { it in deletedSet }
            pendingDelete = emptyList()
            history = history.filterNot { it.uri in deletedSet }
            currentIndex = currentIndex.coerceAtMost(photos.size)
            statusText = "BATCH DELETED"
        } else {
            // Keep pendingDelete intact and do not skip any photo.
            statusText = "DELETE CANCELLED — QUEUE KEPT"
        }
        offsetX = 0f
    }

    LaunchedEffect(hasPermission, screenshotsOnly) {
        if (hasPermission) {
            reloadLibrary()
        }
    }

    fun queueDelete(uri: Uri) {
        if (uri !in pendingDelete) {
            pendingDelete = pendingDelete + uri
        }
        history = history + HistoryEntry.QueuedDelete(uri)
        currentIndex += 1
        offsetX = 0f
        statusText = "QUEUED (${pendingDelete.size})"
    }

    fun keepPhoto(uri: Uri) {
        history = history + HistoryEntry.Kept(uri)
        currentIndex += 1
        offsetX = 0f
        statusText = "KEPT"
    }

    fun undoLast() {
        val last = history.lastOrNull() ?: return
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
            pendingDelete.forEach { uri ->
                removed += context.contentResolver.delete(uri, null, null)
            }
            val deletedSet = pendingDelete.toSet()
            photos = photos.filterNot { it in deletedSet }
            pendingDelete = emptyList()
            history = history.filterNot { it.uri in deletedSet }
            currentIndex = currentIndex.coerceAtMost(photos.size)
            statusText = "DELETED $removed"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VoidBlack)
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "EASYREMOVE",
                        color = NeonGreen,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp
                    )
                    Text(
                        text = if (photos.isNotEmpty() && currentIndex < photos.size) {
                            "${currentIndex + 1} / ${photos.size}"
                        } else "0 / ${photos.size}",
                        color = NeonGreen.copy(alpha = 0.8f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = screenshotsOnly,
                        onClick = { screenshotsOnly = !screenshotsOnly },
                        label = {
                            Text(
                                if (screenshotsOnly) "SCREENSHOTS ONLY" else "ALL PHOTOS",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = DimGreen,
                            selectedLabelColor = NeonGreen,
                            containerColor = CardBlack,
                            labelColor = NeonGreen.copy(alpha = 0.7f)
                        )
                    )

                    TextButton(
                        onClick = { undoLast() },
                        enabled = history.isNotEmpty()
                    ) {
                        Text(
                            "UNDO",
                            color = if (history.isNotEmpty()) NeonGreen else NeonGreen.copy(alpha = 0.3f),
                            fontWeight = FontWeight.Bold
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
                        fontSize = 15.sp,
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
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .offset { IntOffset(offsetX.roundToInt(), 0) }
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
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(20.dp)
                            )
                        } else if (offsetX > 100f) {
                            Text(
                                text = "KEEP",
                                color = NeonGreen,
                                fontSize = 30.sp,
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
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Text(
                    text = statusText,
                    color = NeonGreen.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )

                if (hasPermission && currentIndex < photos.size) {
                    val currentUri = photos[currentIndex]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { queueDelete(currentUri) },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .border(1.dp, DeleteRed, RoundedCornerShape(14.dp)),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = VoidBlack,
                                contentColor = DeleteRed
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("QUEUE DEL", fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { keepPhoto(currentUri) },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonGreen,
                                contentColor = VoidBlack
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("KEEP", fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                    }
                }

                if (pendingDelete.isNotEmpty()) {
                    Button(
                        onClick = { flushBatchDelete() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DeleteRed,
                            contentColor = VoidBlack
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            "DELETE ALL QUEUED (${pendingDelete.size})",
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp
                        )
                    }
                }
            }
        }
    }
}

private fun loadPhotos(context: Context, screenshotsOnly: Boolean): List<Uri> {
    val list = mutableListOf<Uri>()
    val projection = arrayOf(MediaStore.Images.Media._ID)
    val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

    val selection = if (screenshotsOnly) {
        "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
    } else {
        null
    }
    val selectionArgs = if (screenshotsOnly) {
        arrayOf("%Screenshots%")
    } else {
        null
    }

    context.contentResolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        projection,
        selection,
        selectionArgs,
        sortOrder
    )?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
        while (cursor.moveToNext()) {
            val id = cursor.getLong(idCol)
            list.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id))
        }
    }
    return list
}
