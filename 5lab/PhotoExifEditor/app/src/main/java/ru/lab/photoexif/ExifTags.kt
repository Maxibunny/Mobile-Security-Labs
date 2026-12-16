package ru.lab.photoexif

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/** Текст пяти полей редактора. Не зависит от Android, поэтому легко тестируется на JVM. */
data class ExifDraft(
    val date: String = "", val latitude: String = "", val longitude: String = "",
    val make: String = "", val model: String = ""
) {
    // Единый порядок полей для формы и сохранения состояния Activity.
    fun values() = arrayOf(date, latitude, longitude, make, model)
    companion object {
        // Восстанавливаем объект из пяти значений формы.
        fun from(values: Array<String>) = ExifDraft(values[0], values[1], values[2], values[3], values[4])
    }
}

/** Проверенные значения для записи: null означает отсутствие соответствующего тега. */
data class ValidatedTags(
    val date: String?, val latitude: Double?, val longitude: Double?,
    val make: String?, val model: String?
) {
    // EXIF хранит GPS как дроби: сравниваем координаты с допустимой погрешностью.
    // Отсутствие координаты не равно нулю; остальные поля должны совпасть точно.
    fun matches(actual: ExifDraft): Boolean {
        fun coordinateMatches(value: String, expected: Double?): Boolean =
            if (expected == null) value.isEmpty()
            else value.toDoubleOrNull()?.let { kotlin.math.abs(it - expected) <= 0.00001 } == true
        return actual.date == date.orEmpty() && actual.make == make.orEmpty() &&
            actual.model == model.orEmpty() && coordinateMatches(actual.latitude, latitude) &&
            coordinateMatches(actual.longitude, longitude)
    }
}

// Индекс поля позволяет показать ошибку непосредственно в нужном EditText.
class FieldError(val field: Int, message: String) : IllegalArgumentException(message)

/** Проверяет значения до получения разрешения на изменение файла. */
object ExifValidator {
    // Строгий формат EXIF: не исправляет автоматически несуществующие даты.
    private val format = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss", Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT)

    // Преобразуем черновик в типизированные данные для ExifInterface.
    fun validate(draft: ExifDraft): ValidatedTags {
        val date = draft.date.trim().ifEmpty { null }
        if (date != null) {
            try {
                val parsed = LocalDateTime.parse(date, format)
                require(parsed.year in 1..9999 && format.format(parsed) == date)
            } catch (_: Exception) {
                throw FieldError(0, "Введите корректную дату в формате ГГГГ:ММ:ДД ЧЧ:ММ:СС")
            }
        }
        // GPS записывается парой: широта [-90; 90], долгота [-180; 180].
        val lat = coordinate(draft.latitude, 90.0, 1)
        val lon = coordinate(draft.longitude, 180.0, 2)
        if ((lat == null) != (lon == null)) {
            throw FieldError(if (lat == null) 1 else 2, "Укажите обе координаты или оставьте обе пустыми")
        }
        return ValidatedTags(date, lat, lon, text(draft.make, 3), text(draft.model, 4))
    }

    // Принимаем десятичную точку и запятую; исключаем NaN, бесконечность и выход за диапазон.
    private fun coordinate(raw: String, limit: Double, field: Int): Double? {
        val input = raw.trim().replace(',', '.')
        if (input.isEmpty()) return null
        val value = input.toDoubleOrNull()
        if (value == null || !value.isFinite() || value !in -limit..limit) {
            throw FieldError(field, "Допустимый диапазон: −${limit.toInt()} … ${limit.toInt()}")
        }
        return value
    }

    // Пустой текст удаляет тег; печатный ASCII соответствует типу полей Make и Model.
    private fun text(raw: String, field: Int): String? {
        val value = raw.trim().ifEmpty { return null }
        // Ограничиваем объём пользовательского ввода; это лимит приложения, не стандарта EXIF.
        if (value.length > 256) throw FieldError(field, "Максимум 256 символов")
        if (value.any { it !in ' '..'~' }) throw FieldError(field, "Используйте латиницу, цифры и символы ASCII")
        return value
    }
}
