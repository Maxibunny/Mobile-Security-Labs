package ru.lab.photoexif

import android.graphics.Color
import android.widget.ImageView
import android.widget.LinearLayout

/** Главный экран только отображает данные, а действия передаёт координатору. */
class ViewerScreen(private val ui: UiKit) {
    fun show(selected: MediaPhoto?, snapshot: PhotoSnapshot?, canRead: Boolean, gpsGranted: Boolean,
             note: String, onGallery: () -> Unit, onSettings: () -> Unit,
             onReload: (MediaPhoto) -> Unit, onGps: (MediaPhoto) -> Unit, onEdit: (ExifDraft) -> Unit) = with(ui) {
        val root = page("EXIF Редактор", "Просмотр метаданных фотографии")
        button(root, "Выбрать фото", true) { onGallery() }
        // Системные настройки нужны, если пользователь ранее запретил разрешение навсегда.
        if (!canRead || !gpsGranted) button(root, "Настройки разрешений", false) {
            onSettings()
        }
        val current = snapshot
        if (current == null) {
            val empty = card(root)
            text(empty, selected?.name ?: "Фото не выбрано", 21, ink, true)
            text(empty, "Выберите локальное изображение, чтобы посмотреть его EXIF-теги.", 15, muted)
            selected?.let { photo -> button(empty, "Перезагрузить фото", false) { onReload(photo) } }
        } else {
            val photoCard = card(root)
            text(photoCard, current.photo.name, 17, ink, true)
            // ImageView вписывает превью без обрезки и изменения исходного файла.
            val image = ImageView(activity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER; setImageBitmap(current.preview)
                contentDescription = "Выбранное изображение ${current.photo.name}"
                background = rounded(Color.rgb(229, 235, 243), 12)
                clipToOutline = true
            }
            photoCard.addView(image, LinearLayout.LayoutParams(-1, dp(260)).apply { topMargin = dp(10) })
            text(photoCard, current.photo.mime, 13, muted)
            val tagsCard = card(root)
            text(tagsCard, "EXIF · метаданные", 21, ink, true)
            // Не подменяем отсутствующий GPS нулями: 0° — действительная координата.
            current.tags.values().forEachIndexed { index, value ->
                text(tagsCard, labels[index], 13, muted)
                val display = if (!current.exifReadable) "EXIF не поддерживается" else if (index in 1..2 && !current.gpsVisible) "Доступ не предоставлен" else value.ifBlank { "Не задано" }
                text(tagsCard, display, 17, ink, true)
            }
            // Теги изменяемы: они не являются доказательством места, времени или автора съёмки.
            text(tagsCard, "EXIF может содержать личные данные и не подтверждает подлинность фотографии.", 13, muted)
            if (!current.exifReadable) {
                text(root, "Этот формат не поддерживает чтение EXIF. Доступен только просмотр.", 14, muted)
            } else if (!current.gpsVisible || !gpsGranted) {
                text(root, "Android скрывает исходные GPS-данные без разрешения. Для безопасного изменения файла предоставьте доступ.", 14, muted)
                button(root, "Разрешить доступ к GPS-тегам", false) {
                    onGps(current.photo)
                }
            } else if (ExifFileStore.supportsWrite(current.photo)) {
                button(root, "Редактировать теги", true) { onEdit(current.tags) }
            } else text(root, "Этот формат доступен для просмотра. Запись EXIF поддерживается для JPEG, PNG и WebP.", 14, muted)
            button(root, "Перезагрузить фото", false) { onReload(current.photo) }
        }
        status.text = note
    }
}
