package ru.lab.photoexif

import org.junit.Assert.*
import org.junit.Test

/** JVM-тесты проверки формы: Android и доступ к фотографиям здесь не нужны. */
class ExifValidatorTest {
    @Test fun validDateAndSignedCoordinates() {
        // Високосная дата, отрицательная широта и десятичная запятая должны приниматься.
        val tags = ExifValidator.validate(ExifDraft("2024:02:29 12:30:00", "-47,5", "39.7", "Canon", "EOS R50"))
        assertEquals("2024:02:29 12:30:00", tags.date)
        assertEquals(-47.5, tags.latitude!!, 0.0)
        assertEquals(39.7, tags.longitude!!, 0.0)
        assertEquals("Canon", tags.make)
        assertEquals("EOS R50", tags.model)
    }

    @Test fun blanksRemoveTags() {
        // Пустые поля превращаются в null: именно такие значения удаляют теги при записи.
        val tags = ExifValidator.validate(ExifDraft())
        assertNull(tags.date); assertNull(tags.latitude); assertNull(tags.longitude); assertNull(tags.make); assertNull(tags.model)
    }

    @Test fun invalidInputs() {
        // Каждая пара содержит неправильный черновик и ожидаемый индекс ошибочного поля.
        val cases = listOf(ExifDraft(date = "2025:02:29 00:00:00") to 0,
            ExifDraft(date = "2026:12:11 24:00:00") to 0,
            ExifDraft(date = "2026-12-11 12:00:00") to 0,
            ExifDraft(latitude = "91", longitude = "0") to 1,
            ExifDraft(latitude = "0", longitude = "181") to 2,
            ExifDraft(latitude = "NaN", longitude = "0") to 1,
            ExifDraft(latitude = "0", longitude = "Infinity") to 2,
            ExifDraft(latitude = "0") to 2,
            ExifDraft(longitude = "0") to 1,
            ExifDraft(make = "Камера") to 3,
            ExifDraft(model = "A\u0000B") to 4)
        for ((draft, field) in cases) {
            // Ошибка должна возникнуть до обращения к Android и исходному файлу.
            try { ExifValidator.validate(draft); fail("Expected FieldError: $draft") }
            catch (e: FieldError) { assertEquals(field, e.field) }
        }
    }

    @Test fun boundaryCoordinates() {
        // Проверяем допустимые крайние точки и ноль (не равен отсутствующему GPS).
        val tags = ExifValidator.validate(ExifDraft(latitude = "-90", longitude = "180"))
        assertEquals(-90.0, tags.latitude!!, 0.0); assertEquals(180.0, tags.longitude!!, 0.0)
        val other = ExifValidator.validate(ExifDraft(latitude = "90", longitude = "-180"))
        assertEquals(90.0, other.latitude!!, 0.0); assertEquals(-180.0, other.longitude!!, 0.0)
        val zero = ExifValidator.validate(ExifDraft(latitude = "0", longitude = "0"))
        assertEquals(0.0, zero.latitude!!, 0.0); assertEquals(0.0, zero.longitude!!, 0.0)
    }

    @Test fun draftRoundTripAndTrimming() {
        // Проверяем восстановление формы и удаление лишних пробелов перед записью.
        val draft = ExifDraft(" 2026:12:11 12:00:00 ", " 0 ", " -1 ", " Canon ", " EOS R50 ")
        assertEquals(draft, ExifDraft.from(draft.values()))
        val tags = ExifValidator.validate(draft)
        assertEquals("2026:12:11 12:00:00", tags.date)
        assertEquals(0.0, tags.latitude!!, 0.0)
        assertEquals(-1.0, tags.longitude!!, 0.0)
        assertEquals("Canon", tags.make)
        assertEquals("EOS R50", tags.model)
    }

    @Test fun savedTagsMustMatchAllFiveFields() {
        // Допустимое округление GPS не должно приводить к ложной ошибке сохранения.
        val draft = ExifDraft("2026:12:16 12:30:00", "-47.5", "-39.75", "Canon", "EOS R50")
        val expected = ExifValidator.validate(draft)
        assertTrue(expected.matches(draft.copy(latitude = "-47.500001")))
        // Любое несовпадение пяти полей означает, что подтверждать сохранение нельзя.
        listOf(draft.copy(date = "2025:01:01 00:00:00"), draft.copy(latitude = "47.5"),
            draft.copy(longitude = "39.75"), draft.copy(make = "Apple"), draft.copy(model = "Pixel"),
            draft.copy(latitude = ""), draft.copy(longitude = "NaN")).forEach {
            assertFalse(expected.matches(it))
        }
        val empty = ExifValidator.validate(ExifDraft())
        assertTrue(empty.matches(ExifDraft()))
        assertFalse(empty.matches(ExifDraft(latitude = "0", longitude = "0")))
    }
    @Test fun limitsTextLength() {
        // Ограничение объёма ввода защищает от избыточных метаданных; 256 символов разрешены.
        assertEquals(256, ExifValidator.validate(ExifDraft(make = "A".repeat(256))).make!!.length)
        for ((draft, field) in listOf(ExifDraft(make = "A".repeat(257)) to 3, ExifDraft(model = "B".repeat(257)) to 4)) {
            try { ExifValidator.validate(draft); fail("Expected FieldError") }
            catch (e: FieldError) { assertEquals(field, e.field) }
        }
    }
}
