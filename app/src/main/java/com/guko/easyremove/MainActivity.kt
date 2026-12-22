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
import android.graphics.Camera as AndroidCamera
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.Typeface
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
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private const val APP_VERSION_NAME = "1.2"

private enum class AppMode { CLEANER, EDITOR }
private enum class SortOrder(val label: String) { NEWEST("NEWEST"), OLDEST("OLDEST"), SHUFFLE("SHUFFLE") }
private enum class PhotoFilter(val label: String) { NONE("NONE"), BW("B&W"), SEPIA("SEPIA"), WARM("WARM"), COOL("COOL"), INVERT("INVERT") }
private enum class CropRatio(val label: String, val ratio: Float?) {
    CUSTOM("FREE", null), SQUARE("1:1", 1f), P_3_4("3:4", 3f / 4f), L_4_3("4:3", 4f / 3f), W_16_9("16:9", 16f / 9f)
}
private enum class BrushTool(val label: String) { NONE("NONE"), MARKER("MARKER"), BLUR("BLUR") }
private enum class ParticleStyle(val label: String) {
    UP("UP"), DOWN("DOWN"), LEFT("LEFT"), RIGHT("RIGHT"),
    CURVE_CW("CURVE CW"), CURVE_CCW("CURVE CCW"), WAVE("WAVE"), SPIRAL("SPIRAL"),
    FLOAT("FLOAT"), RISE_DRIFT("RISE DRIFT"), FALL_SWAY("FALL SWAY"), OFF("OFF")
}

private data class AppTheme(
    val name: String, val bg: Color, val bgEnd: Color, val card: Color,
    val accent: Color, val dimAccent: Color, val delete: Color, val amber: Color
)

private fun gradTheme(name: String, c1: Long, c2: Long, card: Long, accent: Long, dim: Long) =
    AppTheme(name, Color(c1), Color(c2), Color(card), Color(accent), Color(dim), Color(0xFFFF2A55), Color(0xFFFFB800))

private val AppThemes = listOf(
    gradTheme("CYBER", 0xFF050705, 0xFF0B170B, 0xFF0D120D, 0xFF39FF14, 0xFF1A3A15),
    gradTheme("CHERRY", 0xFF110508, 0xFF280914, 0xFF1E0B11, 0xFFFF5C8A, 0xFF471625),
    gradTheme("CRIMSON", 0xFF0D0304, 0xFF29060B, 0xFF1B0709, 0xFFFF2E4C, 0xFF4A0E16),
    gradTheme("BLUE", 0xFF050912, 0xFF0B1F3A, 0xFF0B1424, 0xFF38BDF8, 0xFF12304D),
    gradTheme("AMBER", 0xFF0E0B07, 0xFF291B09, 0xFF19130C, 0xFFFFB800, 0xFF3D2C0A),
    gradTheme("MONO", 0xFF000000, 0xFF18181B, 0xFF121212, 0xFFF4F4F5, 0xFF27272A),
    gradTheme("AURORA", 0xFF041312, 0xFF0D2B3E, 0xFF091B22, 0xFF2DD4BF, 0xFF114447),
    gradTheme("SYNTH", 0xFF12041D, 0xFF2A093B, 0xFF1A0926, 0xFFF472B6, 0xFF4C145C),
    gradTheme("EMERALD", 0xFF03120B, 0xFF072B1C, 0xFF081C14, 0xFF34D399, 0xFF0F4731),
    gradTheme("SOLAR", 0xFF1A0904, 0xFF3B1508, 0xFF241009, 0xFFFB923C, 0xFF572210),
    gradTheme("VIOLET", 0xFF0A061A, 0xFF1E1147, 0xFF130C2B, 0xFFA78BFA, 0xFF331F6E),
    gradTheme("LIME", 0xFF0B1203, 0xFF1F3008, 0xFF131D08, 0xFFA3E635, 0xFF364F11),
    gradTheme("CORAL", 0xFF170707, 0xFF381216, 0xFF220C0F, 0xFFFB7185, 0xFF591D26),
    gradTheme("ICE", 0xFF04111A, 0xFF0C2A42, 0xFF091B29, 0xFF7DD3FC, 0xFF154366),
    gradTheme("GOLD", 0xFF141004, 0xFF332709, 0xFF1F1908, 0xFFFACC15, 0xFF4F3E11),
    gradTheme("ROSE", 0xFF16050D, 0xFF360B20, 0xFF210915, 0xFFF43F5E, 0xFF571234),
    gradTheme("MINT", 0xFF041410, 0xFF0A3328, 0xFF082019, 0xFF6EE7B7, 0xFF134D3D),
    gradTheme("COBALT", 0xFF050A1F, 0xFF0D1D54, 0xFF0A1330, 0xFF60A5FA, 0xFF182E7A),
    gradTheme("COPPER", 0xFF140905, 0xFF33170C, 0xFF20100A, 0xFFD97706, 0xFF4F2413),
    gradTheme("JADE", 0xFF04130E, 0xFF0B2E22, 0xFF081E17, 0xFF10B981, 0xFF124735),
    gradTheme("PLUM", 0xFF120617, 0xFF2C0E38, 0xFF1C0B24, 0xFFD8B4FE, 0xFF47185C),
    gradTheme("STEEL", 0xFF090D12, 0xFF1A2430, 0xFF111820, 0xFF94A3B8, 0xFF273547),
    gradTheme("DUSK", 0xFF140819, 0xFF38142E, 0xFF200E24, 0xFFE879F9, 0xFF541F48),
    gradTheme("LAVA", 0xFF170302, 0xFF3D0905, 0xFF240605, 0xFFFF5722, 0xFF5C110B),
    gradTheme("AQUA", 0xFF031417, 0xFF07323B, 0xFF071F24, 0xFF22D3EE, 0xFF0F4C59),
    gradTheme("VELVET", 0xFF11030A, 0xFF2B0719, 0xFF1C0711, 0xFFEC4899, 0xFF4A0D2B)
)

private data class BgParticle(val xFrac: Float, val yFrac: Float, val radiusDp: Float, val speed: Float, val alpha: Float)
private data class StrokePoint(val xFrac: Float, val yFrac: Float)
private data class DrawStroke(val tool: BrushTool, val colorArgb: Int, val widthFrac: Float, val points: List<StrokePoint>)

private sealed interface HistoryEntry {
    val uri: Uri
    data class Kept(override val uri: Uri) : HistoryEntry
    data class QueuedDelete(override val uri: Uri) : HistoryEntry
}

private data class SfxBank(val pool: SoundPool, val keep: Int, val delete: Int, val allDelete: Int, val switchMode: Int, val undo: Int)

private fun createSfxBank(context: Context): SfxBank {
    val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    val pool = SoundPool.Builder().setMaxStreams(5).setAudioAttributes(attrs).build()
    fun safeLoad(resId: Int): Int = runCatching { pool.load(context, resId, 1) }.getOrDefault(0)
    return SfxBank(pool, safeLoad(R.raw.keep), safeLoad(R.raw.delete), safeLoad(R.raw.all_delete), safeLoad(R.raw.switch_mode), safeLoad(R.raw.undo))
}

private fun hasMediaReadPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val full = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        val partial = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        return full || partial
    }
    val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
}

private fun loadPhotos(context: Context, screenshotsOnly: Boolean, sortOrder: SortOrder): List<Uri> {
    val result = mutableListOf<Uri>()
    val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH)
    } else {
        arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATA)
    }
    val orderClause = when (sortOrder) {
        SortOrder.NEWEST -> "${MediaStore.Images.Media.DATE_ADDED} DESC"
        SortOrder.OLDEST -> "${MediaStore.Images.Media.DATE_ADDED} ASC"
        SortOrder.SHUFFLE -> "${MediaStore.Images.Media.DATE_ADDED} DESC"
    }
    runCatching {
        context.contentResolver.query(collection, projection, null, null, orderClause)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
            } else cursor.getColumnIndex(MediaStore.Images.Media.DATA)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val hint = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                if (!screenshotsOnly || hint.contains("Screenshot", ignoreCase = true)) {
                    result.add(ContentUris.withAppendedId(collection, id))
                }
            }
        }
    }
    return if (sortOrder == SortOrder.SHUFFLE) result.shuffled() else result
}

private fun readAspectRatio(context: Context, uri: Uri): Float {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
    val w = opts.outWidth
    val h = opts.outHeight
    return if (w > 0 && h > 0) (w.toFloat() / h.toFloat()).coerceIn(0.4f, 2.5f) else 3f / 4f
}

private fun buildColorMatrix(brightness: Float, contrast: Float, saturation: Float, filter: PhotoFilter): ColorMatrix {
    val combined = ColorMatrix()
    combined.postConcat(ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2f)) })
    val scale = contrast.coerceIn(0.5f, 2f)
    val translate = (-0.5f * scale + 0.5f) * 255f + (brightness * 255f)
    combined.postConcat(ColorMatrix(floatArrayOf(scale, 0f, 0f, 0f, translate, 0f, scale, 0f, 0f, translate, 0f, 0f, scale, 0f, translate, 0f, 0f, 0f, 1f, 0f)))
    val filterMatrix: ColorMatrix? = when (filter) {
        PhotoFilter.NONE -> null
        PhotoFilter.BW -> ColorMatrix().apply { setSaturation(0f) }
        PhotoFilter.SEPIA -> ColorMatrix(floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
        PhotoFilter.WARM -> ColorMatrix(floatArrayOf(1.12f, 0f, 0f, 0f, 10f, 0f, 1.02f, 0f, 0f, 4f, 0f, 0f, 0.88f, 0f, -8f, 0f, 0f, 0f, 1f, 0f))
        PhotoFilter.COOL -> ColorMatrix(floatArrayOf(0.90f, 0f, 0f, 0f, -6f, 0f, 1.02f, 0f, 0f, 4f, 0f, 0f, 1.16f, 0f, 12f, 0f, 0f, 0f, 1f, 0f))
        PhotoFilter.INVERT -> ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
    }
    if (filterMatrix != null) combined.postConcat(filterMatrix)
    return combined
}

private fun renderEditedBitmap(
    context: Context, uri: Uri, rotationDeg: Int, brightness: Float, contrast: Float,
    saturation: Float, filter: PhotoFilter, cropRatio: CropRatio, cropZoom: Float,
    rotX: Float, rotY: Float, rotZ: Float,
    overlayText: String, overlayColorArgb: Int, overlayXFrac: Float, overlayYFrac: Float,
    overlayScale: Float, overlayRotDeg: Float, strokes: List<DrawStroke>
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val sample = (maxOf(bounds.outWidth.coerceAtLeast(1), bounds.outHeight.coerceAtLeast(1)) / 1400).coerceAtLeast(1)
    val decoded = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null

    val rotated = if (rotationDeg % 360 != 0) {
        val m = Matrix().apply { postRotate((rotationDeg % 360).toFloat()) }
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also { if (it != decoded) decoded.recycle() }
    } else decoded

    val ratio = cropRatio.ratio
    val (baseW, baseH) = if (ratio == null) {
        rotated.width to rotated.height
    } else {
        val cur = rotated.width.toFloat() / rotated.height.coerceAtLeast(1)
        if (cur > ratio) (rotated.height * ratio).roundToInt().coerceAtLeast(1) to rotated.height
        else rotated.width to (rotated.width / ratio).roundToInt().coerceAtLeast(1)
    }
    val zoom = cropZoom.coerceIn(1f, 2.5f)
    val cropW = (baseW / zoom).roundToInt().coerceAtLeast(1)
    val cropH = (baseH / zoom).roundToInt().coerceAtLeast(1)
    val cropX = ((rotated.width - cropW) / 2).coerceIn(0, (rotated.width - 1).coerceAtLeast(0))
    val cropY = ((rotated.height - cropH) / 2).coerceIn(0, (rotated.height - 1).coerceAtLeast(0))
    val cropped = Bitmap.createBitmap(rotated, cropX, cropY, cropW.coerceAtMost(rotated.width - cropX), cropH.coerceAtMost(rotated.height - cropY))
    if (cropped != rotated) rotated.recycle()

    val out = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val cm = buildColorMatrix(brightness, contrast, saturation, filter)

    val cam = AndroidCamera().apply {
        rotateX(rotX)
        rotateY(rotY)
        rotateZ(rotZ)
    }
    val tMatrix = Matrix()
    cam.getMatrix(tMatrix)
    tMatrix.preTranslate(-cropped.width / 2f, -cropped.height / 2f)
    tMatrix.postTranslate(cropped.width / 2f, cropped.height / 2f)
    canvas.concat(tMatrix)
    canvas.drawBitmap(cropped, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })

    for (stroke in strokes) {
        if (stroke.points.isEmpty()) continue
        if (stroke.tool == BrushTool.MARKER) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = stroke.colorArgb
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = (out.width * stroke.widthFrac).coerceAtLeast(4f)
            }
            val path = AndroidPath().apply {
                moveTo(stroke.points.first().xFrac * out.width, stroke.points.first().yFrac * out.height)
                for (pt in stroke.points.drop(1)) lineTo(pt.xFrac * out.width, pt.yFrac * out.height)
            }
            canvas.drawPath(path, p)
        } else if (stroke.tool == BrushTool.BLUR) {
            val block = (out.width * stroke.widthFrac * 1.6f).roundToInt().coerceAtLeast(14)
            val mosaicPaint = Paint()
            for (pt in stroke.points) {
                val cx = (pt.xFrac * out.width).roundToInt()
                val cy = (pt.yFrac * out.height).roundToInt()
                val sx = ((cx - block / 2) / block) * block
                val sy = ((cy - block / 2) / block) * block
                val sxC = sx.coerceIn(0, (cropped.width - 1).coerceAtLeast(0))
                val syC = sy.coerceIn(0, (cropped.height - 1).coerceAtLeast(0))
                mosaicPaint.color = cropped.getPixel(sxC, syC)
                canvas.drawRect(sxC.toFloat(), syC.toFloat(), (sxC + block).toFloat(), (syC + block).toFloat(), mosaicPaint)
            }
        }
    }
    cropped.recycle()

    val trimmed = overlayText.trim()
    if (trimmed.isNotEmpty()) {
        val textSizePx = (out.width * 0.08f * overlayScale.coerceIn(0.4f, 2.5f)).coerceIn(18f, 220f)
        val xPos = out.width * overlayXFrac.coerceIn(0.05f, 0.95f)
        val yPos = out.height * overlayYFrac.coerceIn(0.08f, 0.95f)
        canvas.save()
        canvas.rotate(overlayRotDeg, xPos, yPos)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (overlayColorArgb == AndroidColor.BLACK) AndroidColor.WHITE else AndroidColor.BLACK
            textAlign = Paint.Align.CENTER; textSize = textSizePx; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.STROKE; strokeWidth = (textSizePx * 0.12f).coerceAtLeast(2.5f)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = overlayColorArgb; textAlign = Paint.Align.CENTER; textSize = textSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(trimmed, xPos, yPos, strokePaint)
        canvas.drawText(trimmed, xPos, yPos, fillPaint)
        canvas.restore()
    }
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
        resolver.openOutputStream(targetUri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) } ?: error("Null")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(targetUri, values, null, null)
        }
        true
    }.getOrElse { runCatching { resolver.delete(targetUri, null, null) }; false }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { EasyRemoveApp() }
    }
}

@Composable
private fun NeonTiltBar(progress: Float, neonColor: Color, trackColor: Color) {
    val animatedFill by animateFloatAsState(progress.coerceIn(0f, 1f), tween(70), label = "tiltFill")
    Box(Modifier.fillMaxWidth().height(18.dp), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier.fillMaxWidth(animatedFill.coerceAtLeast(0.02f)).height(14.dp).alpha(0.75f).blur(10.dp)
                .background(Brush.horizontalGradient(listOf(neonColor.copy(alpha = 0.45f), neonColor)), RoundedCornerShape(99.dp))
        )
        Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp)).background(trackColor).border(1.dp, neonColor.copy(alpha = 0.35f), RoundedCornerShape(99.dp)))
        Box(
            Modifier.fillMaxWidth(animatedFill).height(7.dp).clip(RoundedCornerShape(99.dp))
                .background(Brush.horizontalGradient(listOf(neonColor.copy(alpha = 0.7f), Color.White.copy(alpha = 0.9f), neonColor)))
        )
    }
}

@Composable
private fun TactileButton(
    text: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(stiffness = Spring.StiffnessHigh), label = "btnScale")
    Button(
        onClick = onClick,
        interactionSource = interaction,
        colors = ButtonDefaults.buttonColors(containerColor, contentColor),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.scale(scale)
    ) {
        Text(text, fontWeight = FontWeight.Black, fontSize = 12.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
fun EasyRemoveApp() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val activity = context as? ComponentActivity
    val scope = rememberCoroutineScope()

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var themesExpanded by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(AppMode.CLEANER) }
    var themeIndex by remember { mutableIntStateOf(0) }
    val theme = AppThemes[themeIndex]

    var particleStyle by remember { mutableStateOf(ParticleStyle.UP) }
    val particles = remember { List(32) { BgParticle(Random.nextFloat(), Random.nextFloat(), Random.nextFloat() * 2.2f + 1.1f, Random.nextFloat() * 0.002f + 0.0006f, Random.nextFloat() * 0.28f + 0.08f) } }
    var particleTick by remember { mutableLongStateOf(0L) }

    val permissionsToRequest = remember {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else ->
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    var hasPermission by remember { mutableStateOf(hasMediaReadPermission(context)) }

    var sfxReloadKey by remember { mutableIntStateOf(0) }
    val sfxBank = remember(sfxReloadKey) { createSfxBank(context) }
    DisposableEffect(sfxBank) { onDispose { runCatching { sfxBank.pool.release() } } }
    fun playSfx(id: Int) { if (id != 0 && runCatching { sfxBank.pool.play(id, 1f, 1f, 1, 0, 1f) }.getOrDefault(0) == 0) sfxReloadKey += 1 }

    var bgmEnabled by remember { mutableStateOf(true) }
    var bgmVolume by remember { mutableFloatStateOf(0.25f) }
    var showVolumeSlider by remember { mutableStateOf(false) }
    var isDuckingForRandomSong by remember { mutableStateOf(false) }
    var isAppInForeground by remember { mutableStateOf(true) }
    val bgmPlayer = remember { runCatching { MediaPlayer.create(context, R.raw.background_music)?.apply { isLooping = true; setVolume(0.25f, 0.25f) } }.getOrNull() }
    var activeRandomPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun applyBgmState() {
        val p = bgmPlayer ?: return
        val shouldPlay = bgmEnabled && isAppInForeground
        val vol = if (!shouldPlay) 0f else if (isDuckingForRandomSong) bgmVolume * 0.2f else bgmVolume
        runCatching { p.setVolume(vol, vol) }
        if (shouldPlay && !p.isPlaying) runCatching { p.start() } else if (!shouldPlay && p.isPlaying) runCatching { p.pause() }
    }
    LaunchedEffect(bgmEnabled, bgmVolume, isDuckingForRandomSong, isAppInForeground) { applyBgmState() }

    DisposableEffect(activity) {
        val lifecycle = activity?.lifecycle ?: return@DisposableEffect onDispose {}
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> { isAppInForeground = true; hasPermission = hasMediaReadPermission(context); sfxReloadKey += 1; applyBgmState(); activeRandomPlayer?.let { if (bgmEnabled) runCatching { it.start() } } }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> { isAppInForeground = false; runCatching { if (bgmPlayer?.isPlaying == true) bgmPlayer.pause() }; runCatching { if (activeRandomPlayer?.isPlaying == true) activeRandomPlayer?.pause() } }
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    DisposableEffect(Unit) { onDispose { runCatching { bgmPlayer?.release() }; runCatching { activeRandomPlayer?.release() } } }
    LaunchedEffect(isAppInForeground) { while (isAppInForeground) { delay(33L); particleTick += 1L } }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(180_000L, 600_000L))
            if (!isAppInForeground || !bgmEnabled) continue
            val rp = runCatching { MediaPlayer.create(context, R.raw.indian_song) }.getOrNull() ?: continue
            activeRandomPlayer = rp; isDuckingForRandomSong = true
            rp.setOnCompletionListener { mp -> runCatching { mp.release() }; if (activeRandomPlayer == mp) activeRandomPlayer = null; isDuckingForRandomSong = false }
            if (runCatching { rp.start() }.isFailure) { runCatching { rp.release() }; activeRandomPlayer = null; isDuckingForRandomSong = false }
        }
    }

    var screenshotsOnly by remember { mutableStateOf(true) }
    var sortOrder by remember { mutableStateOf(SortOrder.NEWEST) }
    var tiltEnabled by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var jumpInput by remember { mutableStateOf("") }
    var rawOffsetX by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var lastActionDir by remember { mutableIntStateOf(1) }
    var pendingDelete by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var history by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    var statusText by remember { mutableStateOf("LEFT: QUEUE DELETE  |  RIGHT: KEEP") }
    var pendingLegacyRecoverySender by remember { mutableStateOf<IntentSender?>(null) }

    var editorUri by remember { mutableStateOf<Uri?>(null) }
    var editorRotation by remember { mutableIntStateOf(0) }
    var editorBrightness by remember { mutableFloatStateOf(0f) }
    var editorContrast by remember { mutableFloatStateOf(1f) }
    var editorSaturation by remember { mutableFloatStateOf(1f) }
    var editorFilter by remember { mutableStateOf(PhotoFilter.NONE) }
    var editorCropRatio by remember { mutableStateOf(CropRatio.CUSTOM) }
    var editorZoom by remember { mutableFloatStateOf(1f) }
    var editorRotX by remember { mutableFloatStateOf(0f) }
    var editorRotY by remember { mutableFloatStateOf(0f) }
    var editorRotZ by remember { mutableFloatStateOf(0f) }
    var editorText by remember { mutableStateOf("") }
    var editorTextColorIndex by remember { mutableIntStateOf(0) }
    var editorTextX by remember { mutableFloatStateOf(0.5f) }
    var editorTextY by remember { mutableFloatStateOf(0.82f) }
    var editorTextScale by remember { mutableFloatStateOf(1f) }
    var editorTextRot by remember { mutableFloatStateOf(0f) }
    var brushTool by remember { mutableStateOf(BrushTool.NONE) }
    var strokes by remember { mutableStateOf<List<DrawStroke>>(emptyList()) }
    var editorPreview by remember { mutableStateOf<Bitmap?>(null) }
    var isSavingEdit by remember { mutableStateOf(false) }

    val palette = listOf(Color.White, Color.Black, theme.accent, Color(0xFFFF2A55), Color(0xFFFFB800), Color(0xFF38BDF8))
    val photoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            editorUri = uri; editorRotation = 0; editorBrightness = 0f; editorContrast = 1f; editorSaturation = 1f
            editorFilter = PhotoFilter.NONE; editorCropRatio = CropRatio.CUSTOM; editorZoom = 1f
            editorRotX = 0f; editorRotY = 0f; editorRotZ = 0f; editorText = ""; editorTextX = 0.5f; editorTextY = 0.82f
            editorTextScale = 1f; editorTextRot = 0f; strokes = emptyList(); brushTool = BrushTool.NONE
        }
    }

    var tiltHoldProgress by remember { mutableFloatStateOf(0f) }
    var tiltHoldDir by remember { mutableIntStateOf(0) }
    var tiltHoldStartMs by remember { mutableLongStateOf(0L) }
    var tiltArmed by remember { mutableStateOf(true) }
    val animatedOffsetX by animateFloatAsState(rawOffsetX, if (isDragging) spring(stiffness = Spring.StiffnessHigh) else spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "offsetX")

    fun reloadLibrary() {
        photos = loadPhotos(context, screenshotsOnly, sortOrder)
        currentIndex = 0; jumpInput = ""; rawOffsetX = 0f; pendingDelete = emptyList(); history = emptyList()
        tiltHoldProgress = 0f; tiltHoldDir = 0; tiltArmed = true
        if (editorUri == null) editorUri = photos.firstOrNull()
    }
    fun jumpToPhotoNumber() {
        val target = jumpInput.trim().toIntOrNull() ?: return
        if (photos.isEmpty()) return
        currentIndex = (target - 1).coerceIn(0, photos.lastIndex)
        rawOffsetX = 0f; statusText = "JUMPED TO ${currentIndex + 1}/${photos.size}"
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = hasMediaReadPermission(context)
        if (hasPermission) reloadLibrary()
    }
    val batchDeleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            playSfx(sfxBank.allDelete); haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            val deletedSet = pendingDelete.toSet()
            photos = photos.filterNot { it in deletedSet }; pendingDelete = emptyList(); history = history.filterNot { it.uri in deletedSet }
            currentIndex = currentIndex.coerceAtMost(photos.size); statusText = "BATCH DELETED"
        } else statusText = "DELETE CANCELLED — QUEUE KEPT"
        rawOffsetX = 0f
    }
    val legacyRecoveryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        pendingLegacyRecoverySender = null
        statusText = if (res.resultCode == Activity.RESULT_OK) "APPROVED — TAP DELETE QUEUED AGAIN" else "DELETE CANCELLED — QUEUE KEPT"
    }

    LaunchedEffect(hasPermission, screenshotsOnly, sortOrder) { if (hasPermission) reloadLibrary() }
    LaunchedEffect(editorUri, editorRotation, editorBrightness, editorContrast, editorSaturation, editorFilter, editorCropRatio, editorZoom, editorRotX, editorRotY, editorRotZ, editorText, editorTextColorIndex, editorTextX, editorTextY, editorTextScale, editorTextRot, strokes, mode) {
        val target = editorUri ?: return@LaunchedEffect
        if (mode != AppMode.EDITOR) return@LaunchedEffect
        val colorArgb = palette.getOrElse(editorTextColorIndex) { Color.White }.toArgb()
        editorPreview = withContext(Dispatchers.Default) {
            renderEditedBitmap(context, target, editorRotation, editorBrightness, editorContrast, editorSaturation, editorFilter, editorCropRatio, editorZoom, editorRotX, editorRotY, editorRotZ, editorText, colorArgb, editorTextX, editorTextY, editorTextScale, editorTextRot, strokes)
        }
    }

    fun queueDelete(uri: Uri) {
        playSfx(sfxBank.delete); haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        lastActionDir = -1; if (uri !in pendingDelete) pendingDelete = pendingDelete + uri
        history = history + HistoryEntry.QueuedDelete(uri); currentIndex += 1; rawOffsetX = 0f; tiltHoldProgress = 0f; tiltHoldDir = 0; statusText = "QUEUED (${pendingDelete.size})"
    }
    fun keepPhoto(uri: Uri) {
        playSfx(sfxBank.keep); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        lastActionDir = 1; history = history + HistoryEntry.Kept(uri); currentIndex += 1; rawOffsetX = 0f; tiltHoldProgress = 0f; tiltHoldDir = 0; statusText = "KEPT"
    }

    val currentPhotosState by rememberUpdatedState(photos)
    val currentIndexState by rememberUpdatedState(currentIndex)
    val hasPermissionState by rememberUpdatedState(hasPermission)
    DisposableEffect(tiltEnabled, mode) {
        if (!tiltEnabled || mode != AppMode.CLEANER) { tiltHoldProgress = 0f; tiltHoldDir = 0; tiltArmed = true; return@DisposableEffect onDispose {} }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return@DisposableEffect onDispose {}
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return@DisposableEffect onDispose {}
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (!hasPermissionState || isDragging) return
                val list = currentPhotosState; val idx = currentIndexState; if (idx >= list.size) return
                val x = event.values[0]; val now = System.currentTimeMillis()
                if (abs(x) < 1.8f) { tiltArmed = true; tiltHoldDir = 0; tiltHoldProgress = 0f; rawOffsetX = 0f; return }
                if (abs(x) < 2.2f) { tiltHoldDir = 0; tiltHoldProgress = 0f; rawOffsetX = 0f; return }
                if (!tiltArmed) return
                rawOffsetX = (-x * 40f).coerceIn(-280f, 280f)
                val dir = when { x > 4.0f -> -1; x < -4.0f -> 1; else -> 0 }
                if (dir == 0) { tiltHoldDir = 0; tiltHoldProgress = 0f; return }
                if (tiltHoldDir != dir) { tiltHoldDir = dir; tiltHoldStartMs = now; tiltHoldProgress = 0f; return }
                val p = ((now - tiltHoldStartMs).toFloat() / 340f).coerceIn(0f, 1f)
                tiltHoldProgress = p
                if (p >= 1f) { tiltArmed = false; tiltHoldProgress = 0f; tiltHoldDir = 0; if (dir == -1) queueDelete(list[idx]) else keepPhoto(list[idx]) }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { runCatching { sm.unregisterListener(listener) }; rawOffsetX = 0f; tiltHoldProgress = 0f; tiltHoldDir = 0; tiltArmed = true }
    }

    fun undoLast() {
        val last = history.lastOrNull() ?: return
        playSfx(sfxBank.undo); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        lastActionDir = if (last is HistoryEntry.QueuedDelete) 1 else -1; history = history.dropLast(1)
        if (last is HistoryEntry.QueuedDelete) pendingDelete = pendingDelete.filterNot { it == last.uri }
        currentIndex = (currentIndex - 1).coerceAtLeast(0); rawOffsetX = 0f; tiltHoldProgress = 0f; tiltHoldDir = 0; statusText = "UNDONE"
    }

    fun flushBatchDelete() {
        if (pendingDelete.isEmpty()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            batchDeleteLauncher.launch(IntentSenderRequest.Builder(MediaStore.createDeleteRequest(context.contentResolver, pendingDelete).intentSender).build())
        } else {
            var removed = 0; val remaining = mutableListOf<Uri>()
            for (uri in pendingDelete) {
                try { removed += context.contentResolver.delete(uri, null, null) }
                catch (secEx: SecurityException) {
                    remaining.add(uri)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && secEx is RecoverableSecurityException && pendingLegacyRecoverySender == null) {
                        pendingLegacyRecoverySender = secEx.userAction.actionIntent.intentSender
                    }
                } catch (_: Exception) { remaining.add(uri) }
            }
            val deletedSet = pendingDelete.toSet() - remaining.toSet()
            if (deletedSet.isNotEmpty()) playSfx(sfxBank.allDelete)
            photos = photos.filterNot { it in deletedSet }; history = history.filterNot { it.uri in deletedSet }; pendingDelete = remaining
            currentIndex = currentIndex.coerceAtMost(photos.size)
            val sender = pendingLegacyRecoverySender
            if (sender != null) { statusText = "APPROVE DELETE PROMPT"; legacyRecoveryLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
            else statusText = "DELETED $removed"
        }
    }

    val dragFraction = (abs(animatedOffsetX) / 260f).coerceIn(0f, 1f)
    val glowColor by animateColorAsState(when { animatedOffsetX < -80f || tiltHoldDir == -1 -> theme.delete; animatedOffsetX > 80f || tiltHoldDir == 1 -> theme.accent; pendingDelete.isNotEmpty() -> theme.amber.copy(alpha = 0.55f); else -> theme.accent.copy(alpha = 0.5f) }, tween(220), label = "glowColor")
    val glowAlpha by animateFloatAsState((0.28f + dragFraction * 0.52f).coerceIn(0f, 0.85f), tween(180), label = "glowAlpha")
    val cardScale by animateFloatAsState(1f - dragFraction * 0.04f, spring(stiffness = Spring.StiffnessMediumLow), label = "cardScale")

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = theme.card, drawerContentColor = theme.accent) {
                Column(Modifier.padding(18.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("EASYREMOVE", fontSize = 20.sp, fontWeight = FontWeight.Black, color = theme.accent)
                        Text("v$APP_VERSION_NAME", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = theme.accent.copy(alpha = 0.6f))
                    }
                    Text("MODES", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = theme.accent.copy(alpha = 0.65f))
                    NavigationDrawerItem(label = { Text("Photo Cleaner", fontWeight = FontWeight.Bold) }, selected = mode == AppMode.CLEANER, onClick = { mode = AppMode.CLEANER; scope.launch { drawerState.close() } })
                    NavigationDrawerItem(label = { Text("Photo Editor", fontWeight = FontWeight.Bold) }, selected = mode == AppMode.EDITOR, onClick = { if (editorUri == null) editorUri = photos.getOrNull(currentIndex) ?: photos.firstOrNull(); mode = AppMode.EDITOR; scope.launch { drawerState.close() } })

                    HorizontalDivider(color = theme.accent.copy(alpha = 0.2f))
                    Text("SORT ORDER", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = theme.accent.copy(alpha = 0.65f))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        SortOrder.entries.forEach { ord ->
                            FilterChip(selected = sortOrder == ord, onClick = { sortOrder = ord; statusText = "SORT: ${ord.label}" }, label = { Text(ord.label, fontSize = 10.sp) })
                        }
                    }

                    HorizontalDivider(color = theme.accent.copy(alpha = 0.2f))
                    Text("PARTICLES (${particleStyle.label})", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = theme.accent.copy(alpha = 0.65f))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        ParticleStyle.entries.forEach { st ->
                            FilterChip(selected = particleStyle == st, onClick = { particleStyle = st }, label = { Text(st.label, fontSize = 10.sp) })
                        }
                    }

                    HorizontalDivider(color = theme.accent.copy(alpha = 0.2f))
                    Row(Modifier.fillMaxWidth().clickable { themesExpanded = !themesExpanded }.padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("THEMES (${AppThemes.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = theme.accent)
                        Text(if (themesExpanded) "▲" else "▼", fontSize = 11.sp, color = theme.accent)
                    }
                    AnimatedVisibility(visible = themesExpanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            AppThemes.forEachIndexed { idx, t ->
                                NavigationDrawerItem(
                                    label = { Text(t.name, fontWeight = if (idx == themeIndex) FontWeight.Black else FontWeight.Medium) },
                                    selected = idx == themeIndex,
                                    onClick = { themeIndex = idx; playSfx(sfxBank.switchMode); statusText = "THEME: ${t.name}" }
                                )
                            }
                        }
                    }
                }
            }
        }
    ) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(theme.bg, theme.bgEnd)))) {
            if (particleStyle != ParticleStyle.OFF) {
                Canvas(Modifier.fillMaxSize()) {
                    val t = particleTick.toFloat()
                    for ((i, p) in particles.withIndex()) {
                        val phase = i * 0.37f
                        val (x, y) = when (particleStyle) {
                            ParticleStyle.UP -> p.xFrac * size.width to (((p.yFrac - t * p.speed) % 1f + 1f) % 1f) * size.height
                            ParticleStyle.DOWN -> p.xFrac * size.width to (((p.yFrac + t * p.speed) % 1f + 1f) % 1f) * size.height
                            ParticleStyle.LEFT -> (((p.xFrac - t * p.speed) % 1f + 1f) % 1f) * size.width to p.yFrac * size.height
                            ParticleStyle.RIGHT -> (((p.xFrac + t * p.speed) % 1f + 1f) % 1f) * size.width to p.yFrac * size.height
                            ParticleStyle.CURVE_CW -> (((p.xFrac + cos(t * 0.02f + phase) * 0.16f) % 1f + 1f) % 1f) * size.width to (((p.yFrac + sin(t * 0.02f + phase) * 0.16f + t * p.speed * 0.4f) % 1f + 1f) % 1f) * size.height
                            ParticleStyle.CURVE_CCW -> (((p.xFrac - cos(t * 0.02f + phase) * 0.16f) % 1f + 1f) % 1f) * size.width to (((p.yFrac - sin(t * 0.02f + phase) * 0.16f - t * p.speed * 0.4f) % 1f + 1f) % 1f) * size.height
                            ParticleStyle.WAVE -> (((p.xFrac + t * p.speed * 0.7f) % 1f + 1f) % 1f) * size.width to (p.yFrac + sin(t * 0.04f + phase) * 0.05f).coerceIn(0f, 1f) * size.height
                            ParticleStyle.SPIRAL -> (0.5f + cos(t * 0.025f + phase) * (0.15f + p.xFrac * 0.3f)) * size.width to (0.5f + sin(t * 0.025f + phase) * (0.15f + p.yFrac * 0.3f)) * size.height
                            ParticleStyle.FLOAT -> (p.xFrac + sin(t * 0.015f + phase) * 0.04f) * size.width to (p.yFrac + cos(t * 0.015f + phase) * 0.04f) * size.height
                            ParticleStyle.RISE_DRIFT -> (((p.xFrac + t * p.speed * 0.45f) % 1f + 1f) % 1f) * size.width to (((p.yFrac - t * p.speed) % 1f + 1f) % 1f) * size.height
                            ParticleStyle.FALL_SWAY -> (p.xFrac + sin(t * 0.03f + phase) * 0.08f) * size.width to (((p.yFrac + t * p.speed) % 1f + 1f) % 1f) * size.height
                            ParticleStyle.OFF -> 0f to 0f
                        }
                        drawCircle(theme.accent.copy(alpha = p.alpha), p.radiusDp.dp.toPx(), Offset(x, y))
                    }
                }
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { scope.launch { drawerState.open() } }, modifier = Modifier.size(34.dp)) {
                                Text("☰", color = theme.accent, fontSize = 18.sp, fontWeight = FontWeight.Black)
                            }
                            AnimatedContent(targetState = mode, transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) }, label = "modeTitle") { m ->
                                Text(if (m == AppMode.CLEANER) "EASYREMOVE" else "EDITOR", color = theme.accent, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                            }
                        }

                        if (mode == AppMode.CLEANER) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (pendingDelete.isNotEmpty()) {
                                    Box(Modifier.clip(CircleShape).background(theme.delete.copy(alpha = 0.2f)).border(1.dp, theme.delete, CircleShape).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                        Text("Q:${pendingDelete.size}", color = theme.delete, fontSize = 10.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                                    }
                                }
                                OutlinedTextField(
                                    value = jumpInput,
                                    onValueChange = { jumpInput = it.filter { ch -> ch.isDigit() } },
                                    placeholder = { Text("#", fontSize = 10.sp, color = theme.accent.copy(alpha = 0.5f)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(onGo = { jumpToPhotoNumber() }),
                                    textStyle = LocalTextStyle.current.copy(fontSize = 11.sp, color = theme.accent, fontWeight = FontWeight.Bold),
                                    modifier = Modifier.width(46.dp).height(42.dp)
                                )
                                Text(if (photos.isNotEmpty() && currentIndex < photos.size) "${currentIndex + 1}/${photos.size}" else "0/${photos.size}", color = theme.accent.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                TextButton(onClick = { undoLast() }, enabled = history.isNotEmpty(), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp), modifier = Modifier.height(32.dp)) {
                                    Text("UNDO", color = if (history.isNotEmpty()) theme.accent else theme.accent.copy(alpha = 0.3f), fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                                }
                            }
                        } else {
                            FilledTonalButton(onClick = { photoPickerLauncher.launch("image/*") }, colors = ButtonDefaults.filledTonalButtonColors(theme.dimAccent, theme.accent), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)) {
                                Text("PICK PHOTO", fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    if (mode == AppMode.CLEANER) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = screenshotsOnly, onClick = { playSfx(sfxBank.switchMode); screenshotsOnly = !screenshotsOnly }, label = { Text(if (screenshotsOnly) "SHOTS" else "ALL", fontSize = 10.sp, fontWeight = FontWeight.Bold) })
                                FilterChip(selected = tiltEnabled, onClick = { playSfx(sfxBank.switchMode); tiltEnabled = !tiltEnabled; statusText = if (tiltEnabled) "SOFT TILT ON" else "TILT OFF" }, label = { Text(if (tiltEnabled) "TILT ON" else "TILT OFF", fontSize = 10.sp, fontWeight = FontWeight.Bold) })
                                FilterChip(selected = false, onClick = { playSfx(sfxBank.switchMode); themeIndex = (themeIndex + 1) % AppThemes.size }, label = { Text(theme.name, fontSize = 10.sp, fontWeight = FontWeight.Bold, overflow = TextOverflow.Ellipsis) })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                FilledTonalIconButton(onClick = { bgmEnabled = !bgmEnabled }, modifier = Modifier.size(34.dp)) { Text(if (bgmEnabled) "♪" else "×", fontWeight = FontWeight.Black, fontSize = 14.sp) }
                                FilledTonalIconButton(onClick = { showVolumeSlider = !showVolumeSlider }, modifier = Modifier.size(34.dp)) { Text("${(bgmVolume * 100).roundToInt()}%", fontWeight = FontWeight.Bold, fontSize = 9.sp) }
                            }
                        }
                        AnimatedVisibility(visible = tiltEnabled && tiltHoldProgress > 0f, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            NeonTiltBar(tiltHoldProgress, if (tiltHoldDir == -1) theme.delete else theme.accent, theme.card)
                        }
                        AnimatedVisibility(visible = showVolumeSlider, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(theme.card).padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("BGM VOL", color = theme.accent, fontSize = 11.sp, fontWeight = FontWeight.Black)
                                Slider(value = bgmVolume, onValueChange = { bgmVolume = it; if (it > 0f) bgmEnabled = true }, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                if (!hasPermission && mode == AppMode.CLEANER) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("GRANT PHOTO ACCESS TO START", color = theme.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        TactileButton("ALLOW ACCESS", theme.accent, theme.bg, { permLauncher.launch(permissionsToRequest) })
                    }
                } else if (mode == AppMode.EDITOR) {
                    Column(Modifier.fillMaxSize().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                        Box(
                            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)).background(theme.card).border(1.dp, theme.accent.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                                .pointerInput(brushTool) {
                                    if (brushTool == BrushTool.NONE) return@pointerInput
                                    detectDragGestures(
                                        onDragStart = { start ->
                                            val pt = StrokePoint((start.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f), (start.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
                                            strokes = strokes + DrawStroke(brushTool, palette.getOrElse(editorTextColorIndex) { Color.White }.toArgb(), 0.03f, listOf(pt))
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val pt = StrokePoint((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f), (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
                                            val cur = strokes
                                            val last = cur.lastOrNull() ?: return@detectDragGestures
                                            strokes = cur.dropLast(1) + last.copy(points = last.points + pt)
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(targetState = editorPreview, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) }, label = "editorPreviewAnim") { bmp ->
                                if (bmp != null) {
                                    Image(bitmap = bmp.asImageBitmap(), contentDescription = "Edited photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                } else {
                                    Text("TAP 'PICK PHOTO' TO START", color = theme.accent.copy(alpha = 0.7f), fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        Column(Modifier.fillMaxWidth().heightIn(max = 310.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CropRatio.entries.forEach { cr -> FilterChip(selected = editorCropRatio == cr, onClick = { editorCropRatio = cr }, label = { Text(cr.label, fontSize = 10.sp) }) }
                            }
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PhotoFilter.entries.forEach { f -> FilterChip(selected = editorFilter == f, onClick = { editorFilter = f }, label = { Text(f.label, fontSize = 10.sp) }) }
                            }
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                BrushTool.entries.forEach { bt -> FilterChip(selected = brushTool == bt, onClick = { brushTool = bt }, label = { Text(bt.label, fontSize = 10.sp) }) }
                                TextButton(onClick = { if (strokes.isNotEmpty()) strokes = strokes.dropLast(1) }) { Text("UNDO STROKE", fontSize = 10.sp, color = theme.accent) }
                            }

                            Text("BRIGHT ${(editorBrightness * 100).roundToInt()}%  CONTRAST ${(editorContrast * 100).roundToInt()}%  SAT ${(editorSaturation * 100).roundToInt()}%  ZOOM ${String.format(Locale.US, "%.1fx", editorZoom)}", color = theme.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Slider(value = editorBrightness, onValueChange = { editorBrightness = it }, valueRange = -0.5f..0.5f, modifier = Modifier.weight(1f))
                                Slider(value = editorContrast, onValueChange = { editorContrast = it }, valueRange = 0.5f..2f, modifier = Modifier.weight(1f))
                                Slider(value = editorSaturation, onValueChange = { editorSaturation = it }, valueRange = 0f..2f, modifier = Modifier.weight(1f))
                                Slider(value = editorZoom, onValueChange = { editorZoom = it }, valueRange = 1f..2.5f, modifier = Modifier.weight(1f))
                            }

                            Text("FREE TRANSFORM  X:${editorRotX.roundToInt()}°  Y:${editorRotY.roundToInt()}°  Z:${editorRotZ.roundToInt()}°", color = theme.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Slider(value = editorRotX, onValueChange = { editorRotX = it }, valueRange = -35f..35f, modifier = Modifier.weight(1f))
                                Slider(value = editorRotY, onValueChange = { editorRotY = it }, valueRange = -35f..35f, modifier = Modifier.weight(1f))
                                Slider(value = editorRotZ, onValueChange = { editorRotZ = it }, valueRange = -45f..45f, modifier = Modifier.weight(1f))
                            }

                            OutlinedTextField(value = editorText, onValueChange = { editorText = it }, placeholder = { Text("Caption text...", fontSize = 12.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                palette.forEachIndexed { idx, col ->
                                    Box(Modifier.size(22.dp).clip(CircleShape).background(col).border(if (idx == editorTextColorIndex) 2.5.dp else 1.dp, theme.accent, CircleShape).clickable { editorTextColorIndex = idx })
                                }
                                Slider(value = editorTextX, onValueChange = { editorTextX = it }, valueRange = 0.05f..0.95f, modifier = Modifier.weight(1f))
                                Slider(value = editorTextY, onValueChange = { editorTextY = it }, valueRange = 0.08f..0.95f, modifier = Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("SCALE", color = theme.accent, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterVertically))
                                Slider(value = editorTextScale, onValueChange = { editorTextScale = it }, valueRange = 0.4f..2.5f, modifier = Modifier.weight(1f))
                                Text("ROT", color = theme.accent, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterVertically))
                                Slider(value = editorTextRot, onValueChange = { editorTextRot = it }, valueRange = -180f..180f, modifier = Modifier.weight(1f))
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                TactileButton("ROT 90°", theme.dimAccent, theme.accent, { editorRotation = (editorRotation + 90) % 360 }, Modifier.weight(1f))
                                TactileButton("RESET", theme.card, theme.accent, {
                                    editorRotation = 0; editorBrightness = 0f; editorContrast = 1f; editorSaturation = 1f
                                    editorFilter = PhotoFilter.NONE; editorCropRatio = CropRatio.CUSTOM; editorZoom = 1f
                                    editorRotX = 0f; editorRotY = 0f; editorRotZ = 0f; editorText = ""; editorTextX = 0.5f; editorTextY = 0.82f
                                    editorTextScale = 1f; editorTextRot = 0f; strokes = emptyList(); brushTool = BrushTool.NONE
                                }, Modifier.weight(1f))
                                TactileButton(if (isSavingEdit) "..." else "SAVE", theme.accent, theme.bg, {
                                    if (isSavingEdit) return@TactileButton
                                    val bmp = editorPreview ?: return@TactileButton
                                    isSavingEdit = true
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) { saveEditedBitmapToGallery(context, bmp) }
                                        isSavingEdit = false; statusText = if (ok) "SAVED TO PICTURES/EASYREMOVE" else "SAVE FAILED"; mode = AppMode.CLEANER
                                    }
                                }, Modifier.weight(1f))
                            }
                        }
                    }
                } else if (currentIndex >= photos.size) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (photos.isEmpty()) "NO PHOTOS FOUND" else "REVIEW DONE!", color = theme.accent, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        if (pendingDelete.isNotEmpty()) TactileButton("DELETE QUEUED (${pendingDelete.size})", theme.delete, theme.bg, { flushBatchDelete() })
                        TactileButton("RELOAD", theme.dimAccent, theme.accent, { reloadLibrary() })
                    }
                } else {
                    val borderColor by animateColorAsState(when { animatedOffsetX < -100f || tiltHoldDir == -1 -> theme.delete; animatedOffsetX > 100f || tiltHoldDir == 1 -> theme.accent; else -> theme.accent.copy(alpha = 0.45f) }, tween(160), label = "border")
                    BoxWithConstraints(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 8.dp)
                            .clipToBounds(),
                        contentAlignment = Alignment.Center
                    ) {
                        val slotW = maxWidth
                        val slotH = maxHeight
                        AnimatedContent(targetState = currentIndex, transitionSpec = {
                            val d = lastActionDir
                            (slideInHorizontally(tween(220)) { w -> if (d < 0) w / 3 else -w / 3 } + fadeIn(tween(160))) togetherWith (slideOutHorizontally(tween(220)) { w -> if (d < 0) -w / 2 else w / 2 } + fadeOut(tween(140)))
                        }, label = "photoTransition") { idx ->
                            val uri = photos.getOrNull(idx) ?: return@AnimatedContent
                            var aspect by remember(uri) { mutableFloatStateOf(readAspectRatio(context, uri)) }
                            val fittedSize = remember(aspect, slotW, slotH) {
                                val safeAspect = aspect.coerceIn(0.35f, 2.8f)
                                val byWidthH = slotW / safeAspect
                                if (byWidthH <= slotH) slotW to byWidthH else (slotH * safeAspect) to slotH
                            }
                            Box(
                                Modifier
                                    .size(width = fittedSize.first, height = fittedSize.second)
                                    .offset { IntOffset((animatedOffsetX * 0.65f).roundToInt(), 0) }
                                    .scale(cardScale)
                                    .rotate((animatedOffsetX / 75f).coerceIn(-8f, 8f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    Modifier
                                        .matchParentSize()
                                        .padding(4.dp)
                                        .alpha(glowAlpha)
                                        .blur(24.dp)
                                        .background(Brush.radialGradient(listOf(glowColor, Color.Transparent)), RoundedCornerShape(22.dp))
                                )
                                Box(
                                    Modifier
                                        .matchParentSize()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(theme.card)
                                        .border(2.dp, borderColor, RoundedCornerShape(18.dp))
                                        .pointerInput(uri) {
                                            detectHorizontalDragGestures(
                                                onDragStart = { isDragging = true },
                                                onDragEnd = { isDragging = false; when { rawOffsetX < -210f -> queueDelete(uri); rawOffsetX > 210f -> keepPhoto(uri); else -> rawOffsetX = 0f } },
                                                onDragCancel = { isDragging = false; rawOffsetX = 0f },
                                                onHorizontalDrag = { _, amt -> rawOffsetX += amt }
                                            )
                                        }
                                ) {
                                    AsyncImage(
                                        model = uri,
                                        contentDescription = "Photo to review",
                                        contentScale = ContentScale.Fit,
                                        onSuccess = { st ->
                                            val w = st.result.drawable.intrinsicWidth
                                            val h = st.result.drawable.intrinsicHeight
                                            if (w > 0 && h > 0) aspect = w.toFloat() / h.toFloat()
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (animatedOffsetX < -100f || tiltHoldDir == -1) Text("QUEUE DELETE", color = theme.delete, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp))
                                    else if (animatedOffsetX > 100f || tiltHoldDir == 1) Text("KEEP", color = theme.accent, fontSize = 24.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.TopStart).padding(16.dp))
                                }
                            }
                        }
                    }
                }

                if (mode == AppMode.CLEANER) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                    ) {
                        Text(statusText, color = theme.accent.copy(alpha = 0.75f), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        if (hasPermission && currentIndex < photos.size && pendingDelete.isNotEmpty()) {
                            TactileButton("DELETE QUEUED (${pendingDelete.size})", theme.delete, theme.bg, { flushBatchDelete() }, Modifier.fillMaxWidth().height(44.dp))
                        }
                        if (hasPermission && currentIndex < photos.size) {
                            val uri = photos[currentIndex]
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TactileButton("QUEUE DELETE", theme.delete.copy(alpha = 0.2f), theme.delete, { queueDelete(uri) }, Modifier.weight(1f).height(48.dp))
                                TactileButton("KEEP", theme.dimAccent, theme.accent, { keepPhoto(uri) }, Modifier.weight(1f).height(48.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
