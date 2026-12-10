package edu.androidsec.notes.products

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Отдельный каталог в приватном хранилище; Room заметок и её миграции не меняются. */
class ProductRepository(context: Context, private val settings: ProductSettingsStore,
    fileName: String = "products_catalog") {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(fileName, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private fun readAll(): List<Product> {
        val array = JSONArray(prefs.getString("products", "[]") ?: "[]")
        return List(array.length()) { i ->
            val obj = array.getJSONObject(i)
            Product(obj.getString("id"), obj.getString("name"), obj.getString("description"),
                ProductSource.valueOf(obj.getString("source")),
                if (obj.isNull("sourceFile")) null else obj.getString("sourceFile"))
        }
    }

    private fun writeAll(products: List<Product>) {
        val array = JSONArray()
        products.forEach { p -> array.put(JSONObject().put("id", p.id).put("name", p.name)
            .put("description", p.description).put("source", p.source.name)
            .put("sourceFile", p.sourceFile ?: JSONObject.NULL)) }
        check(prefs.edit().putString("products", array.toString()).commit()) { "Не удалось сохранить каталог" }
    }

    suspend fun list(): List<Product> = withContext(Dispatchers.IO) { mutex.withLock { readAll() } }

    suspend fun create(input: ProductInput): Product = withContext(Dispatchers.IO) {
        mutex.withLock {
            val clean = input.validated()
            val product = Product(UUID.randomUUID().toString(), clean.name, clean.description, ProductSource.MANUAL)
            writeAll(readAll() + product)
            product
        }
    }

    suspend fun update(id: String, input: ProductInput): Product = withContext(Dispatchers.IO) {
        mutex.withLock {
            val all = readAll()
            val old = all.firstOrNull { it.id == id } ?: error("Товар не найден")
            val clean = input.validated()
            // Сохраняем исходные id, source и sourceFile: изменить их через update невозможно.
            val updated = old.copy(name = clean.name, description = clean.description)
            writeAll(all.map { if (it.id == id) updated else it })
            updated
        }
    }

    suspend fun importFile(uri: Uri): Product = withContext(Dispatchers.IO) {
        check(settings.load().allowImport) { "Импорт отключён в настройках" }
        val input = ProductFileCodec.read(app.contentResolver, uri)
        val name = ProductFileCodec.displayName(app.contentResolver, uri)
        mutex.withLock {
            check(settings.load().allowImport) { "Импорт отключён в настройках" }
            // Импорт всегда создаёт новую запись; происхождение берём из факта импорта, а не JSON.
            val product = Product(UUID.randomUUID().toString(), input.name, input.description, ProductSource.FILE, name)
            writeAll(readAll() + product)
            product
        }
    }

    suspend fun exportFile(id: String, uri: Uri): Unit = withContext(Dispatchers.IO) {
        check(settings.load().allowExport) { "Экспорт отключён в настройках" }
        val product = mutex.withLock { readAll().firstOrNull { it.id == id } ?: error("Товар не найден") }
        ProductFileCodec.write(app.contentResolver, uri, product)
    }
}
