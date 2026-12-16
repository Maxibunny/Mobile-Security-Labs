package ru.lab.photoexif

import android.Manifest
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Интеграционная проверка реального файла в MediaStore. Нужен Android 11+. */
@RunWith(AndroidJUnit4::class)
class MediaRepositoryTest {
    @Test fun jpegRoundTripInMediaStore() {
        // Используем контекст приложения, чтобы тест работал с его разрешениями и хранилищем.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val resolver = context.contentResolver
        // Только в инструментальном тесте выдаём разрешение через UiAutomation.
        // В приложении это разрешение запрашивает обычный системный диалог.
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_MEDIA_LOCATION)
        val repository = MediaRepository(resolver)
        val name = "exif_lab_${UUID.randomUUID()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ExifLabTest")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        // Создаём собственный временный JPEG; для своих медиа отдельный write consent не нужен.
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values))
        try {
            val source = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            try {
                source.eraseColor(Color.BLUE)
                requireNotNull(resolver.openOutputStream(uri, "w")).use { stream ->
                    assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 95, stream))
                }
            } finally { source.recycle() }
            // Снимаем флаг IS_PENDING: файл появляется в обычной коллекции MediaStore.
            assertEquals(1, resolver.update(uri, ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }, null, null))
            // Проверяем критерий выбора: repository.listImages возвращает именно этот URI.
            val photo = repository.listImages().single { it.uri == uri }
            assertEquals(name, photo.name)
            assertTrue(repository.supportsWrite(photo))
            val original = repository.load(photo, true)
            // Изначально фото не имеет даты съёмки, GPS, производителя и модели.
            assertEquals(ExifDraft(), original.tags)
            assertEquals(64, original.preview.width)
            assertEquals(48, original.preview.height)
            // Добавляем не редактируемый приложением тег для проверки его сохранности.
            requireNotNull(resolver.openFileDescriptor(uri, "rw")).use { fd ->
                ExifInterface(fd.fileDescriptor).apply {
                    setAttribute(ExifInterface.TAG_ARTIST, "Lab Test")
                    saveAttributes()
                }
            }
            // Вводим все пять полей и записываем их в тот же URI.
            val first = ExifDraft("2024:02:29 12:30:00", "-47.5", "39.75", "Canon", "EOS R50")
            repository.save(photo, ExifValidator.validate(first), true)
            val updated = repository.load(photo, true)
            assertEquals(uri, updated.photo.uri)
            assertEquals(first.date, updated.tags.date)
            assertEquals(-47.5, updated.tags.latitude.toDouble(), 0.00001)
            assertEquals(39.75, updated.tags.longitude.toDouble(), 0.00001)
            assertEquals(first.make, updated.tags.make)
            assertEquals(first.model, updated.tags.model)
            assertTrue(original.preview.sameAs(updated.preview))
            // Независимое чтение EXIF проверяет фактические данные, а не модель интерфейса.
            requireNotNull(resolver.openInputStream(MediaStore.setRequireOriginal(uri))).use { stream ->
                val exif = ExifInterface(stream)
                assertEquals("S", exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF))
                assertEquals("E", exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF))
                assertEquals("Lab Test", exif.getAttribute(ExifInterface.TAG_ARTIST))
            }
            // Негативные проверки: прямой вызов слоя данных не обходит правила формы и GPS.
            expectFailure<IllegalStateException> { repository.save(photo, ExifValidator.validate(ExifDraft()), false) }
            expectFailure<FieldError> { repository.save(photo, ValidatedTags(null, 91.0, 0.0, null, null), true) }
            expectFailure<IllegalArgumentException> { repository.save(photo.copy(mime = "image/gif"), ExifValidator.validate(ExifDraft()), true) }
            // После отклонённых операций пять исходных значений не изменились.
            assertTrue(ExifValidator.validate(first).matches(repository.load(photo, true).tags))
            // Повторная запись проверяет замену уже существующих тегов и смену полушарий.
            val second = ExifDraft("2026:12:11 17:00:00", "12.25", "-30.5", "Google", "Pixel")
            repository.save(photo, ExifValidator.validate(second), true)
            val reloaded = repository.load(photo, true)
            assertEquals(second.date, reloaded.tags.date)
            assertEquals(12.25, reloaded.tags.latitude.toDouble(), 0.00001)
            assertEquals(-30.5, reloaded.tags.longitude.toDouble(), 0.00001)
            assertEquals(second.make, reloaded.tags.make)
            assertEquals(second.model, reloaded.tags.model)
            // Без GPS-доступа координаты не должны попадать в модель экрана.
            val hidden = repository.load(photo, false)
            assertFalse(hidden.gpsVisible)
            assertEquals("", hidden.tags.latitude)
            assertEquals("", hidden.tags.longitude)
            // Пустая форма удаляет только пять редактируемых значений.
            repository.save(photo, ExifValidator.validate(ExifDraft()), true)
            assertEquals(ExifDraft(), repository.load(photo, true).tags)
            requireNotNull(resolver.openInputStream(MediaStore.setRequireOriginal(uri))).use { stream ->
                assertEquals("Lab Test", ExifInterface(stream).getAttribute(ExifInterface.TAG_ARTIST))
            }
        } finally {
            // Удаляем исключительно созданный тестом файл, даже при падении assertion.
            resolver.delete(uri, null, null)
        }
    }
    // Проверяем конкретный тип ошибки, чтобы случайное исключение не считалось успехом.
    private inline fun <reified T : Throwable> expectFailure(block: () -> Unit) {
        try { block() } catch (e: Throwable) {
            if (e is T) return
            throw e
        }
        fail("Expected ${T::class.java.simpleName}")
    }
}
