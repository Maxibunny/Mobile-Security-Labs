package ru.lab.photoexif

import android.graphics.Bitmap
import android.net.Uri

/** Запись MediaStore: content:// URI, имя и MIME-тип, без доступа к абсолютному пути. */
data class MediaPhoto(val uri: Uri, val name: String, val mime: String)

/** Данные для экрана, заново полученные из файла; GPS может быть скрыт системой. */
data class PhotoSnapshot(
    val photo: MediaPhoto, val preview: Bitmap, val tags: ExifDraft,
    val gpsVisible: Boolean, val exifReadable: Boolean
)

