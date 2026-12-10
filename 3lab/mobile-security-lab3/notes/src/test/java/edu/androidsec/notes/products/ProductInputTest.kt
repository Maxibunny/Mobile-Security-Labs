package edu.androidsec.notes.products

import org.junit.Assert.*
import org.junit.Test

class ProductInputTest {
    @Test fun validatesAndTrimsEditableFields() {
        assertEquals(ProductInput("Товар", "Описание"), ProductInput(" Товар ", " Описание ").validated())
        assertTrue(runCatching { ProductInput(" ", "").validated() }.isFailure)
        assertTrue(runCatching { ProductInput("x".repeat(101), "").validated() }.isFailure)
        assertTrue(runCatching { ProductInput("x", "x".repeat(2001)).validated() }.isFailure)
    }
}
