package com.ytdsedutech.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.roundToInt

/** One file per student, so a shared phone never shows another student's photo. */
internal fun profilePhotoFileName(email: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(email.trim().lowercase().toByteArray())
    return "profile-photo-" + digest.take(16).joinToString("") { "%02x".format(it) } + ".jpg"
}

/** The student's photo, kept on this phone. Tapping it lets them choose or remove one; that is saved at once. */
@Composable
internal fun ProfilePhoto(
    email: String,
    size: Dp = 64.dp,
    background: Color = Color.White.copy(alpha = 0.17f)
) {
    // The email is not known for a moment after the app starts.
    if (email.isBlank()) {
        Box(Modifier.size(size).clip(CircleShape).background(background))
    } else {
        key(email) { StudentPhoto(email, size, background) }
    }
}

@Composable
private fun StudentPhoto(email: String, size: Dp, background: Color) {
    val context = LocalContext.current.applicationContext
    val file = remember(context) { AtomicFile(File(context.noBackupFilesDir, profilePhotoFileName(email))) }
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var pickedPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var selectedUri by rememberSaveable { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showError by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(file) {
        photo = photoOperation {
            if (file.baseFile.exists()) file.openRead().use { BitmapFactory.decodeStream(it) } else null
        }
        loading = false
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        selectedUri = uri?.toString()
    }
    LaunchedEffect(selectedUri) {
        val uri = selectedUri ?: return@LaunchedEffect
        val bitmap = photoOperation { decodePhoto(context.contentResolver, Uri.parse(uri)) }
        if (bitmap == null) {
            selectedUri = null
            showError = true
        } else {
            pickedPhoto = bitmap
        }
    }

    val label = stringResource(R.string.profile_photo_options)
    Box {
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(background)
                .clickable(
                    enabled = !loading && selectedUri == null && !saving,
                    role = Role.Button,
                    onClick = { menuOpen = true }
                )
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center
        ) {
            val currentPhoto = photo
            if (loading || (selectedUri != null && pickedPhoto == null)) {
                CircularProgressIndicator(Modifier.size(26.dp), color = Color.White)
            } else if (currentPhoto != null) {
                Image(remember(currentPhoto) { currentPhoto.asImageBitmap() }, null,
                    Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Icon(painterResource(R.drawable.ic_profile_person), null, Modifier.size(size * 0.53f), Color.White)
            }
        }
        Icon(
            painterResource(R.drawable.ic_profile_edit), null,
            Modifier.align(Alignment.BottomEnd).size(size * 0.33f)
                .background(Color(0xFF244DD6), CircleShape).padding(4.dp),
            Color.White
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.profile_photo_choose)) },
                onClick = {
                    menuOpen = false
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            )
            if (photo != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.profile_photo_remove)) },
                    onClick = {
                        menuOpen = false
                        saving = true
                        scope.launch {
                            val removed = photoOperation {
                                file.delete()
                                !file.baseFile.exists()
                            } == true
                            if (removed) photo = null else showError = true
                            saving = false
                        }
                    }
                )
            }
        }
    }
    val source = pickedPhoto
    if (source != null) {
        ProfilePhotoCrop(
            source, saving,
            onCancel = {
                selectedUri = null
                pickedPhoto = null
            },
            onSave = { left, top, side ->
                saving = true
                scope.launch {
                    val result = photoOperation { savePhoto(file, source, left, top, side) }
                    if (result != null) {
                        photo = result
                        selectedUri = null
                        pickedPhoto = null
                    } else {
                        showError = true
                    }
                    saving = false
                }
            }
        )
    }
    if (showError) {
        AlertDialog(
            onDismissRequest = { showError = false },
            text = { Text(stringResource(R.string.profile_photo_error)) },
            confirmButton = {
                TextButton(onClick = { showError = false }) { Text(stringResource(android.R.string.ok)) }
            }
        )
    }
}

@Composable
private fun ProfilePhotoCrop(
    photo: Bitmap,
    saving: Boolean,
    onCancel: () -> Unit,
    onSave: (left: Int, top: Int, side: Int) -> Unit
) {
    val image = remember(photo) { photo.asImageBitmap() }
    val baseSide = minOf(photo.width, photo.height)
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var centerX by rememberSaveable { mutableFloatStateOf(photo.width / 2f) }
    var centerY by rememberSaveable { mutableFloatStateOf(photo.height / 2f) }
    var previewWidth by remember { mutableIntStateOf(1) }
    val side = (baseSide / zoom).roundToInt().coerceAtLeast(1)
    val left = (centerX - side / 2f).roundToInt().coerceIn(0, photo.width - side)
    val top = (centerY - side / 2f).roundToInt().coerceIn(0, photo.height - side)
    val transform = rememberTransformableState { scale, pan, _ ->
        zoom = (zoom * scale).coerceIn(1f, 4f)
        val half = (baseSide / zoom).roundToInt().coerceAtLeast(1) / 2f
        val sourcePerPixel = 2f * half / previewWidth
        centerX = (centerX - pan.x * sourcePerPixel).coerceIn(half, photo.width - half)
        centerY = (centerY - pan.y * sourcePerPixel).coerceIn(half, photo.height - half)
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onCancel() },
        title = { Text(stringResource(R.string.profile_photo_crop)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.profile_photo_crop_hint))
                Spacer(Modifier.height(12.dp))
                Canvas(
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape)
                        .background(Color.White).onSizeChanged { previewWidth = it.width.coerceAtLeast(1) }
                        .transformable(transform, enabled = !saving)
                ) {
                    drawImage(
                        image, srcOffset = IntOffset(left, top), srcSize = IntSize(side, side),
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                    )
                }
                val zoomLabel = stringResource(R.string.profile_photo_zoom)
                Text(zoomLabel, Modifier.padding(top = 12.dp))
                Slider(
                    value = zoom,
                    onValueChange = {
                        zoom = it
                        val half = (baseSide / zoom).roundToInt().coerceAtLeast(1) / 2f
                        centerX = centerX.coerceIn(half, photo.width - half)
                        centerY = centerY.coerceIn(half, photo.height - half)
                    },
                    valueRange = 1f..4f,
                    enabled = !saving,
                    modifier = Modifier.semantics { contentDescription = zoomLabel }
                )
                TextButton(
                    enabled = !saving,
                    onClick = {
                        zoom = 1f
                        centerX = photo.width / 2f
                        centerY = photo.height / 2f
                    }
                ) { Text(stringResource(R.string.profile_photo_reset)) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = { onSave(left, top, side) }) {
                Text(stringResource(if (saving) R.string.profile_photo_saving else R.string.profile_photo_use))
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onCancel) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private suspend fun <T> photoOperation(block: () -> T): T? {
    return try {
        withContext(Dispatchers.IO) { block() }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}

private const val MaxPhotoDimension = 2048

private fun decodePhoto(resolver: ContentResolver, uri: Uri): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val ratio = MaxPhotoDimension.toFloat() / maxOf(info.size.width, info.size.height)
            if (ratio < 1f) {
                decoder.setTargetSize(
                    (info.size.width * ratio).roundToInt().coerceAtLeast(1),
                    (info.size.height * ratio).roundToInt().coerceAtLeast(1)
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > MaxPhotoDimension) {
            inSampleSize *= 2
        }
    }
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: return null
    val orientation = try {
        resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
    } catch (_: IOException) {
        null
    }
    val matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
        }
    }
    return if (matrix.isIdentity) bitmap else {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}

private fun savePhoto(file: AtomicFile, source: Bitmap, left: Int, top: Int, side: Int): Bitmap {
    val crop = Bitmap.createBitmap(source, left, top, side, side)
    val dimension = minOf(512, side)
    val photo = Bitmap.createBitmap(dimension, dimension, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(photo).apply {
        drawColor(android.graphics.Color.WHITE)
        drawBitmap(crop, null, android.graphics.Rect(0, 0, dimension, dimension),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    }
    val stream = file.startWrite()
    try {
        if (!photo.compress(Bitmap.CompressFormat.JPEG, 92, stream)) {
            throw IOException("Could not encode profile photo")
        }
        file.finishWrite(stream)
    } catch (error: Exception) {
        file.failWrite(stream)
        throw error
    }
    return photo
}
