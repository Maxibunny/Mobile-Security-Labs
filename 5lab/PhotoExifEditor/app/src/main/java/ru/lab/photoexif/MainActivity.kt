package ru.lab.photoexif

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.*
import java.util.concurrent.Executors

/** Управляет тремя экранами: просмотром, галереей MediaStore и редактором EXIF. */
class MainActivity : Activity() {
    // Один фоновый поток для файловых операций: интерфейс не зависает, операции не пересекаются.
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var repository: MediaRepository
    // URI выбранного файла и последний снимок данных, считанный с устройства.
    private var selected: MediaPhoto? = null
    private var snapshot: PhotoSnapshot? = null
    // Состояние навигации и блокировки повторных действий во время записи.
    private var screen = "viewer"
    private var busy = false
    private var awaitingConsent = false
    // Черновик сохраняется до ответа системного диалога на запись.
    private var pendingDraft: ExifDraft? = null
    private var fields = emptyList<EditText>()
    private lateinit var ui: UiKit
    private val status: TextView get() = ui.status
    private lateinit var access: MediaAccess
    private lateinit var viewer: ViewerScreen
    private lateinit var editor: EditorScreen
    private lateinit var gallery: GalleryScreen

    // Коды позволяют различать ответы Android на три независимых запроса.
    companion object {
        private const val READ_REQUEST = 101
        private const val GPS_REQUEST = 102
        private const val WRITE_REQUEST = 103
    }

    // При пересоздании Activity восстанавливаем URI, форму и незавершённый запрос записи.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = MediaRepository(contentResolver)
        access = MediaAccess(this)
        ui = UiKit(this) { !busy && !awaitingConsent }
        viewer = ViewerScreen(ui)
        editor = EditorScreen(ui)
        gallery = GalleryScreen(ui)
        selected = savedInstanceState?.getString("uri")?.let {
            MediaPhoto(Uri.parse(it), savedInstanceState?.getString("name").orEmpty(), savedInstanceState?.getString("mime").orEmpty())
        }
        val draft = savedInstanceState?.getStringArray("draft")?.takeIf { it.size == 5 }?.let { ExifDraft.from(it) }
        pendingDraft = savedInstanceState?.getStringArray("pending")?.takeIf { it.size == 5 }?.let { ExifDraft.from(it) }
        awaitingConsent = savedInstanceState?.getBoolean("awaiting") == true && pendingDraft != null
        if (selected != null && draft != null && canRead() && gpsGranted() && savedInstanceState?.getString("screen") == "editor") {
            showEditor(draft)
        } else {
            pendingDraft = null; awaitingConsent = false
            showViewer()
            selected?.let { loadPhoto(it) }
        }
    }

    // Сохраняем только URI и текст, а не большой Bitmap в Bundle.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selected?.let {
            outState.putString("uri", it.uri.toString()); outState.putString("name", it.name); outState.putString("mime", it.mime)
        }
        outState.putString("screen", screen)
        if (screen == "editor" && fields.size == 5) outState.putStringArray("draft", collectDraft().values())
        pendingDraft?.let { outState.putStringArray("pending", it.values()) }
        outState.putBoolean("awaiting", awaitingConsent)
    }

    // После возврата из настроек проверяем разрешения и актуальность выбранного файла.
    override fun onResume() {
        super.onResume()
        if (busy || awaitingConsent) return
        if (screen == "gallery") {
            if (canRead()) showGallery() else clearSelection("Разрешение на чтение фотографий отозвано.")
            return
        }
        if (screen == "editor" && (!canRead() || !gpsGranted())) {
            clearSelection("Доступ отозван. Черновик не сохранён.")
            return
        }
        val current = snapshot ?: return
        if (screen != "viewer") return
        if (!canRead()) {
            clearSelection("Разрешение на чтение фотографий отозвано.")
        } else if ((partialRead() && !fullRead()) || current.gpsVisible != gpsGranted()) {
            loadPhoto(current.photo)
        }
    }

    private fun gpsGranted() = access.gpsGranted()
    private fun fullRead() = access.fullRead()
    private fun partialRead() = access.partialRead()
    private fun canRead() = access.canRead()
    private fun requestLibrary() = access.requestLibrary(READ_REQUEST)

    // Если доступ уже выдан, сразу открываем собственную галерею.
    private fun openGallery() {
        if (canRead()) showGallery() else requestLibrary()
    }

    // После ответа системы открываем галерею или повторно читаем исходный EXIF.
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            READ_REQUEST -> if (canRead()) showGallery() else {
                clearSelection("Доступ к фотографиям не предоставлен. Вы можете разрешить его в настройках.")
            }
            GPS_REQUEST -> if (gpsGranted()) selected?.let { loadPhoto(it) } else {
                message("Доступ к GPS-тегам не предоставлен. Редактирование отключено.")
            }
        }
    }

    // Список строится из записей MediaStore; позиция строки соответствует URI фотографии.
    private fun showGallery() {
        if (busy) return
        screen = "gallery"; fields = emptyList()
        val list = gallery.show(Build.VERSION.SDK_INT >= 34 && !fullRead(),
            onBack = { returnViewer() }, onReselect = { requestLibrary() })
        task("Чтение MediaStore…", { repository.listImages() }) { photos ->
            if (!canRead()) {
                clearSelection("Доступ к фотографиям отозван.")
                return@task
            }
            gallery.bind(list, photos) { photo -> if (!busy && !awaitingConsent) loadPhoto(photo) }
        }
    }

    // После отзыва разрешений убираем из интерфейса также ранее прочитанные данные.
    private fun clearSelection(note: String) {
        selected = null; snapshot = null; pendingDraft = null; awaitingConsent = false
        showViewer(note)
    }

    // Отмена не записывает черновик; заново читаем фото с учётом актуальных разрешений.
    private fun returnViewer() {
        val photo = selected
        if (photo != null && canRead()) loadPhoto(photo)
        else {
            selected = null; snapshot = null
            showViewer()
        }
    }

    // Всегда создаём новый снимок данных из файла, в том числе после сохранения.
    private fun loadPhoto(photo: MediaPhoto, saved: Boolean = false) {
        if (!canRead()) { clearSelection("Нет разрешения на чтение фото."); return }
        selected = photo; snapshot = null
        showViewer()
        val gps = gpsGranted()
        task(if (saved) "Повторное чтение сохранённого файла…" else "Загрузка изображения и EXIF…",
            { repository.load(photo, gps) },
            onError = { error -> message((if (saved) "Запись завершена, но повторное чтение не удалось: " else "Не удалось загрузить фото: ") + detail(error)) }
        ) { result ->
            if (!canRead() || result.gpsVisible != gpsGranted()) {
                snapshot = null
                if (canRead()) loadPhoto(photo) else { selected = null; showViewer("Доступ к фото отозван.") }
                return@task
            }
            snapshot = result
            showViewer(if (saved) "Файл сохранён. EXIF повторно прочитан из оригинала." else "")
        }
    }

    // Главный экран показывает фото, реальные теги и доступные действия.
    private fun showViewer(note: String = "") {
        screen = "viewer"; fields = emptyList()
        viewer.show(selected, snapshot, canRead(), gpsGranted(), note,
            onGallery = { openGallery() }, onSettings = { access.openSettings() },
            onReload = { loadPhoto(it) }, onGps = { photo ->
                if (gpsGranted()) loadPhoto(photo) else access.requestGps(GPS_REQUEST)
            }, onEdit = { showEditor(it) })
    }

    // Пять полей предзаполняются текущими тегами, чтобы можно было изменить любое из них.
    private fun showEditor(draft: ExifDraft) {
        screen = "editor"
        fields = editor.show(selected?.name.orEmpty(), draft,
            onSave = { requestSave() }, onCancel = { pendingDraft = null; returnViewer() })
        if (awaitingConsent) {
            fields.forEach { it.isEnabled = false }
            status.text = "Ожидание системного подтверждения записи…"
        }
    }

    // Забираем текст всех полей в объект, не меняя оригинал.
    private fun collectDraft() = ExifDraft.from(fields.map { it.text.toString() }.toTypedArray())

    // Сначала проверяем ввод и владельца, затем при необходимости запрашиваем запись у Android.
    private fun requestSave() {
        val photo = selected ?: return
        if (!canRead() || !gpsGranted()) { message("Доступ отозван. Вернитесь к просмотру и обновите разрешения."); return }
        val draft = collectDraft()
        fields.forEach { it.error = null }
        try { ExifValidator.validate(draft) } catch (e: FieldError) {
            fields[e.field].error = e.message; fields[e.field].requestFocus(); return
        }
        // Проверка владельца идёт в фоне; неизвестный владелец требует согласия.
        task("Проверка доступа к файлу…", {
            repository.isOwnedBy(photo, packageName)
        }) { owned ->
            if (owned) saveDraft(photo, draft) else requestWriteConsent(photo, draft)
        }
    }

    // Scoped Storage: разрешение выдаётся только для выбранного чужого файла.
    private fun requestWriteConsent(photo: MediaPhoto, draft: ExifDraft) {
        try {
            pendingDraft = draft
            awaitingConsent = true
            fields.forEach { it.isEnabled = false }
            status.text = "Ожидание системного подтверждения записи…"
            access.requestWrite(photo, WRITE_REQUEST)
        } catch (e: Exception) {
            awaitingConsent = false; pendingDraft = null
            fields.forEach { it.isEnabled = true }
            message("Не удалось запросить запись: ${detail(e)}")
        }
    }

    // RESULT_OK разрешает запись; при отказе оставляем редактор и исходный файл без изменений.
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != WRITE_REQUEST) return
        awaitingConsent = false
        fields.forEach { it.isEnabled = true }
        val draft = pendingDraft; pendingDraft = null
        val photo = selected
        if (resultCode != RESULT_OK || draft == null || photo == null) {
            message("Запись отменена. Исходный файл не изменён приложением."); return
        }
        saveDraft(photo, draft)
    }

    // Единый путь записи для собственного файла и файла с подтверждённым доступом.
    private fun saveDraft(photo: MediaPhoto, draft: ExifDraft) {
        if (!canRead() || !gpsGranted()) {
            clearSelection("Доступ отозван. Запись не выполнялась."); return
        }
        val tags = try { ExifValidator.validate(draft) } catch (e: FieldError) { message(e.message.orEmpty()); return }
        val gps = gpsGranted()
        task("Сохранение EXIF…", { repository.save(photo, tags, gps) }, onError = {
            message("Ошибка записи: ${detail(it)}. Проверьте исходный файл перед повтором.")
        }) {
            // После успешной записи закрываем редактор и заново читаем тот же URI.
            loadPhoto(photo, saved = true)
        }
    }

    // Универсальная фоновая операция: результат или ошибка возвращаются в UI-поток.
    private fun <T> task(label: String, work: () -> T, onError: (Exception) -> Unit = { message(detail(it)) }, success: (T) -> Unit) {
        if (busy) return
        busy = true; status.text = label
        // Блокируем редактирование текста на время проверки/записи черновика.
        fields.forEach { it.isEnabled = false }
        worker.execute {
            try {
                val result = work()
                runOnUiThread { if (!isDestroyed) { busy = false; fields.forEach { it.isEnabled = true }; status.text = ""; success(result) } }
            } catch (e: Exception) {
                runOnUiThread { if (!isDestroyed) { busy = false; fields.forEach { it.isEnabled = true }; onError(e) } }
            }
        }
    }

    // Ошибка видна и в строке состояния, и во всплывающем сообщении.
    private fun message(value: String) { status.text = value; Toast.makeText(this, value, Toast.LENGTH_LONG).show() }
    // Не показываем сырые исключения: они могут содержать путь или URI личного файла.
    private fun detail(error: Exception) = when (error) {
        is SecurityException -> "Android не предоставил доступ к файлу"
        is java.io.IOException -> "Ошибка чтения или записи файла; проверьте доступ и состояние фотографии"
        is IllegalArgumentException -> "Некорректный файл или параметры"
        else -> "Операция не выполнена (${error.javaClass.simpleName})"
    }
    // Системная кнопка «Назад» работает как отмена редактора/галереи.
    @Deprecated("Legacy navigation is used with the platform Activity for this small lab")
    override fun onBackPressed() {
        if (busy || awaitingConsent) return
        if (screen != "viewer") { pendingDraft = null; returnViewer() } else super.onBackPressed()
    }
    // Освобождаем исполнитель при закрытии Activity.
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}
