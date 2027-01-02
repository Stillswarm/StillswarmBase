package com.stillswarm.base.shell.feedback

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import com.stillswarm.base.feedback.FeedbackScreenshot
import com.stillswarm.base.shell.LocalShellAnalytics
import com.stillswarm.base.shell.ShellAction
import com.stillswarm.base.shell.shellClick
import com.stillswarm.base.shell.R
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class ScreenshotPreview(val bitmap: Bitmap, val jpeg: ByteArray)

@Composable
internal fun FeedbackScreenshotPicker(
    enabled: Boolean,
    preview: ScreenshotPreview?,
    onChange: (ScreenshotPreview?) -> Unit,
    onLoading: (Boolean) -> Unit,
) {
    val analytics = LocalShellAnalytics.current
    val resolver = LocalContext.current.contentResolver
    var selected by remember { mutableStateOf<Uri?>(null) }
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) {
            onLoading(true)
            selected = uri
        }
    }
    LaunchedEffect(selected) {
        val uri = selected ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) { prepareScreenshot(resolver, uri) }
        failed = result == null
        onChange(result)
        onLoading(false)
        selected = null
    }
    if (preview != null) {
        Image(
            bitmap = preview.bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.stillswarm_screenshot_preview),
            modifier = Modifier.fillMaxWidth().heightIn(max = dimensionResource(R.dimen.stillswarm_screenshot_height)),
        )
        Text(
            text = stringResource(R.string.stillswarm_screenshot_warning),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    TextButton(
        onClick = {
            if (preview != null) {
                analytics.shellClick(ShellAction.RemoveScreenshot)
                onChange(null)
            } else {
                analytics.shellClick(ShellAction.ChooseScreenshot)
                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }
        },
        enabled = enabled,
    ) {
        Text(
            text = stringResource(
                if (preview == null) R.string.stillswarm_screenshot_add else R.string.stillswarm_screenshot_remove,
            ),
        )
    }
    if (failed) {
        Text(
            text = stringResource(R.string.stillswarm_screenshot_invalid),
            color = MaterialTheme.colorScheme.error,
        )
    }
}

private const val MAX_INPUT_BYTES = 12 * 1024 * 1024
private const val MAX_INPUT_SIDE = 16_384
private const val MAX_SIDE = 2048
private const val QUALITY = 85

private fun prepareScreenshot(resolver: ContentResolver, uri: Uri): ScreenshotPreview? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
    return try {
        val bytes = resolver.openInputStream(uri)?.use(::readBounded) ?: return null
        encodeScreenshot(bytes)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun readBounded(stream: InputStream): ByteArray? {
    val data = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = stream.read(buffer)
        if (count < 0) break
        if (data.size() + count > MAX_INPUT_BYTES) return null
        data.write(buffer, 0, count)
    }
    return data.toByteArray()
}

private fun encodeScreenshot(bytes: ByteArray): ScreenshotPreview? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val side = maxOf(options.outWidth, options.outHeight)
    if (side !in 1..MAX_INPUT_SIDE || options.outMimeType !in setOf("image/png", "image/jpeg", "image/webp")) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (side > MAX_SIDE * options.inSampleSize) options.inSampleSize *= 2
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    val output = ByteArrayOutputStream()
    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, output) || output.size() > FeedbackScreenshot.MAX_BYTES) {
        bitmap.recycle()
        return null
    }
    return ScreenshotPreview(bitmap, output.toByteArray())
}
