package ru.lab.photoexif

import android.content.ContentResolver
import android.content.ContentUris
import android.provider.MediaStore
import java.io.IOException

/** Все операции с общим хранилищем и EXIF; вызываются в фоновом потоке. */
class MediaRepository(private val resolver: ContentResolver) {
    private val exif = ExifFileStore(resolver)
    private val preview = PreviewDecoder(resolver)

    // Запрашиваем только необходимые столбцы, чтобы построить список фотографий.
    fun listImages(): List<MediaPhoto> {
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE, MediaStore.Images.Media.VOLUME_NAME)
        // VOLUME_EXTERNAL объединяет доступные внешние тома, включая основное хранилище.
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val result = mutableListOf<MediaPhoto>()
        val cursor = resolver.query(collection, columns, null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC") ?: throw IOException("MediaStore недоступен")
        // use автоматически закрывает Cursor, даже если чтение завершилось ошибкой.
        cursor.use {
            while (it.moveToNext()) {
                val volume = it.getString(3) ?: continue
                // Для записи нужен URI конкретного тома и ID, а не объединённой коллекции.
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(volume), it.getLong(0))
                MediaUriPolicy.requireImage(uri)
                result.add(MediaPhoto(uri, it.getString(1) ?: "Изображение", it.getString(2) ?: resolver.getType(uri).orEmpty()))
            }
        }
        return result
    }

    // Согласно документации ExifInterface, saveAttributes поддерживает эти три формата.
    fun supportsWrite(photo: MediaPhoto) = ExifFileStore.supportsWrite(photo)

    // Android разрешает изменять собственные медиа без диалога. Если владелец
    // скрыт или неизвестен, безопасно запрашиваем системное подтверждение.
    fun isOwnedBy(photo: MediaPhoto, packageName: String): Boolean = try {
        MediaUriPolicy.requireImage(photo.uri)
        resolver.query(photo.uri, arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME),
            null, null, null)?.use { cursor ->
            cursor.moveToFirst() && cursor.getString(0) == packageName
        } ?: false
    } catch (_: SecurityException) {
        false // При отсутствии доступа не считаем файл своим.
    } catch (_: IllegalArgumentException) {
        false // Неизвестный столбец/URI: используем системный запрос записи.
    }

    // Новый снимок UI всегда читается с исходного URI; не используем старые данные формы.
    fun load(photo: MediaPhoto, gpsVisible: Boolean): PhotoSnapshot {
        MediaUriPolicy.requireImage(photo.uri)
        val readable = ExifFileStore.supportsRead(photo)
        val tags = if (readable) exif.readTags(photo, gpsVisible) else ExifDraft()
        return PhotoSnapshot(photo, preview.decode(photo), tags, gpsVisible, readable)
    }

    // Запись разрешена Android только владельцу файла или после системного подтверждения.
    fun save(photo: MediaPhoto, tags: ValidatedTags, gpsVisible: Boolean) = exif.save(photo, tags, gpsVisible)
}
