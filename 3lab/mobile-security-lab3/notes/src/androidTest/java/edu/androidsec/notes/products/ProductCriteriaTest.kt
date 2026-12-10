package edu.androidsec.notes.products

import android.content.Context
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ProductCriteriaTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun encryptedFlagsRoundTrip() = runBlocking {
        val file = "test_product_settings_${System.nanoTime()}"
        try {
            val store = ProductSettingsStore(context, file)
            assertEquals(ProductSettings(), store.load())
            store.save(ProductSettings(false, true))
            assertEquals(ProductSettings(false, true), ProductSettingsStore(context, file).load())
            val xml = File(context.applicationInfo.dataDir, "shared_prefs/$file.xml").readText()
            assertFalse(xml.contains("allow_import"))
            assertFalse(xml.contains("allow_export"))
        } finally { context.deleteSharedPreferences(file) }
        Unit
    }

    @Test fun importExportAndImmutableSource() = runBlocking {
        val suffix = System.nanoTime().toString()
        val settingsName = "test_product_settings_$suffix"
        val catalogName = "test_products_$suffix"
        val settings = ProductSettingsStore(context, settingsName)
        val repo = ProductRepository(context, settings, catalogName)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "product-test-$suffix.json")
        val uri = FileProvider.getUriForFile(context, "edu.androidsec.notes.files", file)
        try {
            val manual = repo.create(ProductInput("Товар", "Описание"))
            assertEquals(ProductSource.MANUAL, manual.source)
            assertNull(manual.sourceFile)
            repo.exportFile(manual.id, uri)
            assertEquals(ProductInput("Товар", "Описание"), ProductFileCodec.decode(file.readText()))
            // Подмена служебных полей не должна влиять на реальный источник.
            file.writeText("""{"version":1,"name":"Импорт","description":"Тест","id":"fake","source":"MANUAL","sourceFile":"fake"}""")
            val imported = repo.importFile(uri)
            assertEquals(ProductSource.FILE, imported.source)
            assertEquals(file.name, imported.sourceFile)
            assertNotEquals("fake", imported.id)
            val updated = repo.update(imported.id, ProductInput("Изменён", "Новое описание"))
            assertEquals(imported.source, updated.source)
            assertEquals(imported.sourceFile, updated.sourceFile)
            assertEquals(updated, ProductRepository(context, settings, catalogName).list().single { it.id == updated.id })
            // Каждый флаг независим: запрет одной операции не блокирует вторую.
            settings.save(ProductSettings(false, true))
            val beforeBlockedImport = repo.list().size
            assertTrue(runCatching { repo.importFile(uri) }.isFailure)
            assertEquals(beforeBlockedImport, repo.list().size)
            repo.exportFile(manual.id, uri)
            assertEquals(ProductInput("Товар", "Описание"), ProductFileCodec.decode(file.readText()))
            settings.save(ProductSettings(true, false))
            val beforeBlockedExport = file.readBytes()
            assertTrue(runCatching { repo.exportFile(imported.id, uri) }.isFailure)
            assertArrayEquals(beforeBlockedExport, file.readBytes())
            assertEquals(ProductSource.FILE, repo.importFile(uri).source)
            settings.save(ProductSettings(false, false))
            assertTrue(runCatching { repo.importFile(uri) }.isFailure)
            assertTrue(runCatching { repo.exportFile(manual.id, uri) }.isFailure)
            settings.save(ProductSettings(true, true))
            val count = repo.list().size
            file.writeText("invalid")
            assertTrue(runCatching { repo.importFile(uri) }.isFailure)
            assertEquals(count, repo.list().size)
        } finally {
            file.delete(); context.deleteSharedPreferences(settingsName); context.deleteSharedPreferences(catalogName)
        }
        Unit
    }
}
