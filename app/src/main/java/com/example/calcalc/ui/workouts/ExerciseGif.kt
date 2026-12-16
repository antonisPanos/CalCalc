package com.example.calcalc.ui.workouts

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.provider.OpenableColumns
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.calcalc.ServiceLocator
import com.example.calcalc.data.model.Exercise
import com.example.calcalc.domain.GifChunks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

/** Reads at most [limit] bytes; one past the cap is enough for the size check to reject it. */
private fun readAtMost(input: InputStream, limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val n = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

private sealed interface GifLoad {
    data object Loading : GifLoad
    data object Missing : GifLoad
    data class Ready(val bytes: ByteArray) : GifLoad
}

@Composable
private fun rememberGifBytes(gifId: String?): GifLoad {
    val state by produceState<GifLoad>(GifLoad.Loading, gifId) {
        value = if (gifId == null) GifLoad.Missing
        else runCatching { ServiceLocator.gifRepository().load(gifId) }.getOrNull()
            ?.let { GifLoad.Ready(it) } ?: GifLoad.Missing
    }
    return state
}

/** The GIF's first frame, decoded off the main thread; null if it can't be decoded. */
private suspend fun firstFrame(bytes: ByteArray, sizePx: Int): Bitmap? = withContext(Dispatchers.Default) {
    runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val scale = sizePx.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
    }.getOrNull()
}

private suspend fun animated(bytes: ByteArray): Drawable? = withContext(Dispatchers.Default) {
    runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) }.getOrNull()
}

/**
 * A still thumbnail (the first frame), or the exercise's initial when there is no GIF yet. Like
 * web, thumbnails don't animate, so a list of exercises stays calm.
 */
@Composable
fun ExerciseGifThumb(gifId: String?, name: String, size: Dp, modifier: Modifier = Modifier) {
    val load = rememberGifBytes(gifId)
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<Bitmap?>(null, load) {
        value = (load as? GifLoad.Ready)?.let { firstFrame(it.bytes, px * 2) }
    }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription = "$name demonstration", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (gifId == null) {
            Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Add a GIF for $name", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Full-size, animated exercise GIF with upload, replace and remove. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseGifSheet(exercise: Exercise, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    val load = rememberGifBytes(exercise.gifId)
    val drawable by produceState<Drawable?>(null, load) {
        value = (load as? GifLoad.Ready)?.let { animated(it.bytes) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            // Check the size before reading, so a huge file is never pulled into memory.
            val declaredSize = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
                    }
                }.getOrNull()
            }
            if (declaredSize != null && declaredSize > GifChunks.MAX_BYTES) {
                error = GifChunks.message(GifChunks.Problem.TOO_LARGE)
                return@launch
            }
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { readAtMost(it, GifChunks.MAX_BYTES + 1) } }.getOrNull()
            }
            if (bytes == null) {
                error = "Couldn't read that file."
                return@launch
            }
            GifChunks.check(bytes)?.let {
                error = GifChunks.message(it)
                return@launch
            }
            error = null
            progress = 0f
            runCatching {
                ServiceLocator.gifRepository().upload(exercise.id, bytes, exercise.gifId, onProgress = { progress = it })
            }.onFailure { error = "Upload failed: ${it.message ?: "unknown error"}" }
            progress = null
        }
    }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { progress == null },
    )

    ModalBottomSheet(onDismissRequest = { if (progress == null) onDismiss() }, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(exercise.name, style = MaterialTheme.typography.titleLarge)
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                val d = drawable
                when {
                    d != null -> AnimatedGif(d, Modifier.fillMaxSize())
                    exercise.gifId != null && load is GifLoad.Loading -> Text("Loading GIF…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    exercise.gifId != null -> Text(
                        "This GIF couldn't be loaded. Try replacing it.",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "Add a GIF that shows how you do this exercise. Up to 5 MB.",
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            progress?.let {
                LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                Text("Uploading… ${(it * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { error = null; picker.launch("image/gif") }, enabled = progress == null) {
                    Icon(Icons.Default.Upload, contentDescription = null)
                    Text(if (exercise.gifId != null) "  Replace GIF" else "  Upload GIF")
                }
                val gifId = exercise.gifId
                if (gifId != null && progress == null) {
                    if (!confirmRemove) {
                        TextButton(onClick = { confirmRemove = true }) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Text("  Remove")
                        }
                    } else {
                        Text("Remove this GIF?", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = {
                            confirmRemove = false
                            scope.launch {
                                runCatching { ServiceLocator.gifRepository().remove(exercise.id, gifId) }
                                    .onFailure { error = it.message ?: "Couldn't remove the GIF." }
                            }
                        }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = { confirmRemove = false }) { Text("Keep") }
                    }
                }
            }
            error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(12.dp),
                )
            }
        }
    }
}

/** Plays an [AnimatedImageDrawable] (or shows a still) in an ImageView. */
@Composable
private fun AnimatedGif(drawable: Drawable, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
        update = { view ->
            view.setImageDrawable(drawable)
            (drawable as? AnimatedImageDrawable)?.apply {
                repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                start()
            }
        },
        onRelease = { (drawable as? AnimatedImageDrawable)?.stop() },
        modifier = modifier,
    )
    LaunchedEffect(drawable) { (drawable as? AnimatedImageDrawable)?.start() }
}
