package ru.lab.photoexif

import org.junit.Assert.*
import org.junit.Test

/** Проверяем границы доступа: только одиночные изображения MediaStore. */
class ImageUriRulesTest {
    @Test fun acceptsImageOnRealStorageVolumes() {
        assertTrue(ImageUriRules.isImage("content", "media", listOf("external_primary", "images", "media", "123")))
        assertTrue(ImageUriRules.isImage("content", "media", listOf("abcd-1234", "images", "media", "456")))
    }

    @Test fun rejectsForeignProvidersAndNonImageCollections() {
        val valid = listOf("external_primary", "images", "media", "123")
        assertFalse(ImageUriRules.isImage("file", "media", valid))
        assertFalse(ImageUriRules.isImage("https", "media", valid))
        assertFalse(ImageUriRules.isImage("content", "other.provider", valid))
        assertFalse(ImageUriRules.isImage("content", "media", listOf("external_primary", "video", "media", "1")))
        assertFalse(ImageUriRules.isImage("content", "media", valid.dropLast(1)))
    }

    @Test fun rejectsMalformedIdsAndPathTraversal() {
        for (id in listOf("-1", "abc", "1/2", "..", "9223372036854775808")) {
            assertFalse(ImageUriRules.isImage("content", "media", listOf("external_primary", "images", "media", id)))
        }
        assertFalse(ImageUriRules.isImage("content", "media", listOf("..", "images", "media", "1")))
    }
}
