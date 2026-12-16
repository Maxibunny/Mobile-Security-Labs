package ru.lab.photoexif

import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView

/** Собственная галерея: отображает записи MediaStore, не открывает произвольные URI. */
class GalleryScreen(private val ui: UiKit) {
    fun show(canReselect: Boolean, onBack: () -> Unit, onReselect: () -> Unit): ListView = with(ui) {
        val root = page("Галерея MediaStore", "Выберите изображение из доступных файлов", false)
        button(root, "Назад к просмотру", false) { onBack() }
        if (canReselect) {
            button(root, "Изменить доступные фотографии", false) { onReselect() }
        }
        // ListView переиспользует строки, а запрос к MediaStore выполняется в фоне.
        val list = ListView(activity).apply { dividerHeight = dp(1) }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        list
    }

    // Порядок строк соответствует переданному списку и его URI.
    fun bind(list: ListView, photos: List<MediaPhoto>, onSelect: (MediaPhoto) -> Unit) {
        ui.status.text = if (photos.isEmpty()) "Нет доступных фотографий. Добавьте JPEG в галерею устройства." else "Доступно: ${photos.size}"
        list.adapter = ArrayAdapter(ui.activity, android.R.layout.simple_list_item_1, photos.map { "${it.name}\n${it.mime}" })
        list.setOnItemClickListener { _, _, position, _ -> photos.getOrNull(position)?.let(onSelect) }
    }
}
