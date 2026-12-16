package ru.lab.photoexif

import android.Manifest
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Проверка полного сценария задания через настоящие View и MediaStore. */
@RunWith(AndroidJUnit4::class)
class EditorFlowTest {
    @Test fun selectEditSaveAndReload() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val resolver = context.contentResolver
        // Разрешения выдаёт тестовая инфраструктура; обычный пользователь даёт их в диалоге.
        val readPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
            else Manifest.permission.READ_EXTERNAL_STORAGE
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, readPermission)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_MEDIA_LOCATION)
        val name = "exif_ui_${UUID.randomUUID()}.jpg"
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ExifLabTest")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }))
        try {
            // Создаём только собственный тестовый JPEG, не затрагивая фото пользователя.
            val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.BLUE)
                requireNotNull(resolver.openOutputStream(uri, "w")).use {
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it))
                }
            } finally { bitmap.recycle() }
            assertEquals(1, resolver.update(uri, ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }, null, null))
            val repository = MediaRepository(resolver)
            val photo = repository.listImages().single { it.uri == uri }
            assertTrue(repository.isOwnedBy(photo, context.packageName))
            val before = ExifDraft("2025:01:15 10:20:30", "10.5", "20.25", "Example Camera", "Lab Model 01")
            val after = ExifDraft("2026:12:16 12:30:00", "-47.5", "-39.75", "Canon", "EOS R50")
            repository.save(photo, ExifValidator.validate(before), true)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                // Критерий 1: открываем галерею кнопкой и выбираем именно созданную запись.
                scenario.onActivity { click(it, "Выбрать фото") }
                await(scenario, "Заполнение списка MediaStore") { activity ->
                    views(activity).filterIsInstance<ListView>().any { list -> findPosition(list, name) >= 0 }
                }
                scenario.onActivity { activity ->
                    val list = views(activity).filterIsInstance<ListView>().single()
                    val position = findPosition(list, name)
                    assertTrue(list.performItemClick(list, position, list.adapter.getItemId(position)))
                }
                // Критерии 2–3: ожидаем реальное превью и исходные EXIF на главном экране.
                await(scenario, "Отображение исходного фото и тегов") { showsPhoto(it, before) }
                // Критерии 4–5: открываем форму, проверяем ровно пять предзаполненных полей.
                scenario.onActivity { activity ->
                    click(activity, "Редактировать теги")
                    val fields = views(activity).filterIsInstance<EditText>()
                    assertEquals(before.values().toList(), fields.map { it.text.toString() })
                    // Невозможная дата не должна запускать сохранение.
                    fields[0].setText("2026:02:30 12:00:00")
                    click(activity, "Сохранить в исходный файл")
                    assertNotNull(fields[0].error)
                }
                assertEquals(before, repository.load(photo, true).tags)
                // Отмена корректного черновика не изменяет исходный файл.
                scenario.onActivity { activity ->
                    views(activity).filterIsInstance<EditText>()[0].setText(after.date)
                    click(activity, "Отмена")
                }
                await(scenario, "Отмена без записи") { showsPhoto(it, before) }
                assertEquals(before, repository.load(photo, true).tags)
                scenario.onActivity { click(it, "Редактировать теги") }
                scenario.onActivity { activity ->
                    val fields = views(activity).filterIsInstance<EditText>()
                    after.values().forEachIndexed { index, value -> fields[index].setText(value) }
                    click(activity, "Сохранить в исходный файл")
                }
                // Критерии 6–9: редактор исчез, вернулись в главное окно, видны новые теги и фото.
                await(scenario, "Сохранение и возврат к обновлённому фото") { activity ->
                    showsPhoto(activity, after) && views(activity).none { it is EditText } &&
                        texts(activity).contains("Файл сохранён. EXIF повторно прочитан из оригинала.")
                }
                // Повторная загрузка через кнопку подтверждает чтение, а не только смену текста.
                scenario.onActivity { click(it, "Перезагрузить фото") }
                await(scenario, "Повторная загрузка после сохранения") { showsPhoto(it, after) }
            }
            // Независимое чтение исходного URI: не опираемся на данные экрана.
            requireNotNull(resolver.openFileDescriptor(MediaStore.setRequireOriginal(uri), "r")).use { fd ->
                val exif = ExifInterface(fd.fileDescriptor)
                assertEquals(after.date, exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
                assertEquals(after.make, exif.getAttribute(ExifInterface.TAG_MAKE))
                assertEquals(after.model, exif.getAttribute(ExifInterface.TAG_MODEL))
                val gps = requireNotNull(exif.latLong)
                assertEquals(-47.5, gps[0], 0.00001)
                assertEquals(-39.75, gps[1], 0.00001)
            }
        } finally {
            // Закрытие ActivityScenario происходит до удаления только нашего тестового JPEG.
            resolver.delete(uri, null, null)
        }
    }

    // Все обращения к View выполняются внутри onActivity, то есть в главном потоке.
    private fun views(activity: MainActivity): List<View> {
        fun walk(view: View): List<View> = listOf(view) + if (view is ViewGroup)
            (0 until view.childCount).flatMap { walk(view.getChildAt(it)) } else emptyList()
        return walk(activity.window.decorView)
    }
    private fun texts(activity: MainActivity) = views(activity).filterIsInstance<TextView>().map { it.text.toString() }
    private fun click(activity: MainActivity, label: String) {
        assertTrue("Кнопка: $label", views(activity).filterIsInstance<Button>().single { it.text.toString() == label }.performClick())
    }
    private fun findPosition(list: ListView, name: String): Int {
        val adapter = list.adapter ?: return -1
        return (0 until adapter.count).firstOrNull { adapter.getItem(it).toString().substringBefore('\n') == name } ?: -1
    }
    private fun showsPhoto(activity: MainActivity, draft: ExifDraft): Boolean =
        views(activity).filterIsInstance<ImageView>().any { it.drawable != null && it.contentDescription?.startsWith("Выбранное изображение") == true } &&
            texts(activity).containsAll(draft.values().toList()) && texts(activity).contains("Редактировать теги")

    // Асинхронное чтение/запись не тестируем фиксированной задержкой: ждём нужное состояние с тайм-аутом.
    private fun await(scenario: ActivityScenario<MainActivity>, description: String, condition: (MainActivity) -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        do {
            var ready = false
            scenario.onActivity { ready = condition(it) }
            if (ready) return
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail("Не дождались: $description")
    }
}
