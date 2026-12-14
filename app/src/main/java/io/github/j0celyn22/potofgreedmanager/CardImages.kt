package io.github.j0celyn22.potofgreedmanager

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.j0celyn22.potofgreedmanager.carddata.CardImageSource
import io.github.j0celyn22.potofgreedmanager.carddata.ImageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CARD_ASPECT = 614f / 421f

/** Decoded card images, shared by the whole app. Images are decoded at (about) the size they are shown at, to keep memory small. */
object CardImageCache {
    private const val MAXIMUM_BYTES = 24 * 1024 * 1024
    private val cache = object : LruCache<String, ImageBitmap>(MAXIMUM_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return value.width * value.height * 4
        }
    }

    /** Blocking (reads the ZIP and decodes): call it off the main thread. Null when the pack has no such image. */
    fun get(source: CardImageSource, imageId: String, size: ImageSize, targetWidthPixels: Int): ImageBitmap? {
        val key = "$imageId/${size.name}/$targetWidthPixels"
        val cached = cache.get(key)
        if (cached != null) {
            return cached
        }
        val bytes = source.load(imageId, size) ?: return null
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= targetWidthPixels) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options()
        options.inSampleSize = sampleSize
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val image = bitmap.asImageBitmap()
        cache.put(key, image)
        return image
    }

    /** After a new card pack was imported. */
    fun clear() {
        cache.evictAll()
    }
}

private sealed interface ImageLoad

private object ImageLoading : ImageLoad

private class ImageLoaded(val image: ImageBitmap) : ImageLoad

private object ImageMissing : ImageLoad

/** A card image of the pack at the given width (height from the card ratio); the placeholder text shows while loading or when the pack has no image. */
@Composable
fun CardImage(
    imageId: String?,
    pack: CardPack?,
    size: ImageSize,
    width: Dp,
    modifier: Modifier = Modifier,
    borderColor: Color = Color(0x66FFFFFF),
    borderWidth: Dp = 1.dp,
    placeholder: String = "",
) {
    val widthPixels = with(LocalDensity.current) { width.roundToPx() }
    val load by produceState<ImageLoad>(ImageLoading, imageId, pack, size, widthPixels) {
        value = ImageLoading
        if (imageId == null || pack == null) {
            value = ImageMissing
        } else {
            val image = withContext(Dispatchers.IO) { CardImageCache.get(pack.images, imageId, size, widthPixels) }
            value = if (image != null) ImageLoaded(image) else ImageMissing
        }
    }
    Box(
        modifier.width(width).height(width * CARD_ASPECT).border(borderWidth, borderColor),
        contentAlignment = Alignment.Center,
    ) {
        val current = load
        if (current is ImageLoaded) {
            Image(bitmap = current.image, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.matchParentSize())
        } else if (current is ImageMissing) {
            val reason = when {
                pack == null -> "no card pack"
                imageId == null -> placeholder.ifEmpty { "no image" }
                else -> "no image in the pack"
            }
            Text(reason, color = Color.White, fontSize = 10.sp, textAlign = TextAlign.Center, maxLines = 3)
        }
    }
}
