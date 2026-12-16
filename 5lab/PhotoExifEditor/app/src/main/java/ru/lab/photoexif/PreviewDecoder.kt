package ru.lab.photoexif

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import kotlin.math.max
import kotlin.math.roundToInt

/** Декодирует ограниченное по размеру превью, не меняет исходные пиксели файла. */
class PreviewDecoder(private val resolver: ContentResolver) {
    fun decode(photo: MediaPhoto): Bitmap {
        MediaUriPolicy.requireImage(photo.uri)
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, photo.uri)) { decoder, info, _ ->
            val w = info.size.width; val h = info.size.height
            val ratio = minOf(1.0, 1400.0 / max(w, h))
            decoder.setTargetSize(max(1, (w * ratio).roundToInt()), max(1, (h * ratio).roundToInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
}
