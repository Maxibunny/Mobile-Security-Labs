package ru.lab.photoexif

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout

/** Форма пяти EXIF-тегов. Черновик не изменяет фотографию до сохранения. */
class EditorScreen(private val ui: UiKit) {
    fun show(name: String, draft: ExifDraft, onSave: () -> Unit, onCancel: () -> Unit): List<EditText> = with(ui) {
        val root = page("Редактирование EXIF", name)
        val form = card(root)
        val hints = listOf("2026:12:16 12:30:00", "47.2357", "39.7015", "Canon", "EOS R50")
        val fields = draft.values().mapIndexed { index, value ->
            text(form, labels[index], 15, ink, true)
            EditText(activity).apply {
                setSingleLine(true); setText(value); hint = hints[index]
                // Текстовый ввод допускает минус, точку и запятую независимо от локали клавиатуры.
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                // Просим клавиатуру не обучаться на личных метаданных и отключаем автозаполнение.
                imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                setTextColor(ink); setHintTextColor(muted); textSize = 16f
                setPadding(dp(12), dp(10), dp(12), dp(10)); background = rounded(ui.background, 10)
                contentDescription = labels[index]
                form.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            }
        }
        text(root, "Дата: ГГГГ:ММ:ДД ЧЧ:ММ:СС. Координаты: десятичные градусы; обе или ни одной. Пустое поле удаляет соответствующий тег. Производитель и модель — ASCII, до 256 символов.", 14, muted)
        text(root, "Внимание: EXIF может раскрывать место съёмки. Очистка двух координат не удаляет все возможные сведения о местоположении (например, XMP).", 14, muted)
        button(root, "Сохранить в исходный файл", true) { onSave() }
        button(root, "Отмена", false) { onCancel() }
        fields
    }
}
