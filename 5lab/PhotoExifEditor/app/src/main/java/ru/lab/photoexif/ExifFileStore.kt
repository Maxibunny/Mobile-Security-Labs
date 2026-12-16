package ru.lab.photoexif

import android.content.ContentResolver
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import java.util.Locale

/** Чтение и запись EXIF. Не знает об экранах, никогда не получает путь к файлу. */
class ExifFileStore(private val resolver: ContentResolver) {
    companion object {
        // Документация AndroidX: чтение и запись поддерживают разные наборы форматов.
        fun isWritableMime(mime: String) = mime.lowercase(Locale.ROOT) in setOf("image/jpeg", "image/png", "image/webp")
        fun supportsWrite(photo: MediaPhoto) = isWritableMime(photo.mime)
        fun supportsRead(photo: MediaPhoto) = ExifInterface.isSupportedMimeType(photo.mime)
    }

    // Читаем пять полей напрямую из изображения, а не из столбцов базы MediaStore.
    fun readTags(photo: MediaPhoto, gpsVisible: Boolean): ExifDraft {
        MediaUriPolicy.requireImage(photo.uri)
        // Без ACCESS_MEDIA_LOCATION Android может скрыть GPS; оригинал запрашиваем только с разрешением.
        val uri = if (gpsVisible) MediaStore.setRequireOriginal(photo.uri) else photo.uri
        // Дескриптор r соответствует рекомендации MediaStore.setRequireOriginal;
        // use закрывает его, не оставляя открытым файл фотографии.
        return resolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            val exif = ExifInterface(descriptor.fileDescriptor)
            // latLong возвращает десятичные градусы со знаками: юг и запад отрицательные.
            val coords = if (gpsVisible) exif.latLong else null
            ExifDraft(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL).orEmpty(),
                coords?.get(0)?.toString().orEmpty(), coords?.get(1)?.toString().orEmpty(),
                exif.getAttribute(ExifInterface.TAG_MAKE).orEmpty(),
                exif.getAttribute(ExifInterface.TAG_MODEL).orEmpty())
        } ?: throw IOException("Не удалось прочитать EXIF")
    }

    /** Вызывается после разрешения Android на запись выбранного URI. */
    fun save(photo: MediaPhoto, tags: ValidatedTags, gpsVisible: Boolean) {
        MediaUriPolicy.requireImage(photo.uri)
        // MIME из ContentResolver проверяем повторно: модель UI не является источником доверия.
        val actualMime = resolver.getType(photo.uri)
        require(supportsWrite(photo) && actualMime != null && isWritableMime(actualMime) && photo.mime.equals(actualMime, ignoreCase = true)) { "Формат не поддерживает запись EXIF" }
        check(gpsVisible) { "Нужен доступ к оригинальным GPS-метаданным" }
        // Проверяем типизированные данные даже при прямом вызове репозитория мимо UI.
        val checked = ExifValidator.validate(ExifDraft(tags.date.orEmpty(), tags.latitude?.toString().orEmpty(),
            tags.longitude?.toString().orEmpty(), tags.make.orEmpty(), tags.model.orEmpty()))
        // До изменения проверяем, что Android отдаёт оригинал без GPS-редактирования.
        readTags(photo, true)
        // Открываем ровно тот URI, для которого выдано согласие на запись, без query-параметров.
        // rw сохраняет содержимое при открытии; w может обнулить файл.
        // FileDescriptor нужен для записи: ExifInterface(InputStream) предназначен только для чтения.
        resolver.openFileDescriptor(photo.uri, "rw")?.use { descriptor ->
            val exif = ExifInterface(descriptor.fileDescriptor)
            // DateTimeOriginal — дата съёмки, а не дата добавления файла в MediaStore.
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, checked.date)
            exif.setAttribute(ExifInterface.TAG_MAKE, checked.make)
            exif.setAttribute(ExifInterface.TAG_MODEL, checked.model)
            if (checked.latitude != null && checked.longitude != null) {
                // setLatLong сам записывает координаты в EXIF и направления N/S, E/W.
                exif.setLatLong(checked.latitude, checked.longitude)
            } else {
                // Если оба поля пусты, удаляем координаты и их направления, а не весь GPS-блок.
                listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                    ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF)
                    .forEach { exif.setAttribute(it, null) }
            }
            // Один вызов сохраняет все изменения в исходный файл без пересжатия Bitmap приложением.
            exif.saveAttributes()
        } ?: throw IOException("Не удалось открыть оригинал для записи")
        // После закрытия дескриптора проверяем сохранение, открывая файл заново.
        // GPS хранится дробями, поэтому допускаем малую погрешность преобразования.
        val actual = readTags(photo, true)
        if (!checked.matches(actual)) {
            throw IOException("Повторное чтение обнаружило несовпадение EXIF. Проверьте файл.")
        }
    }
}
