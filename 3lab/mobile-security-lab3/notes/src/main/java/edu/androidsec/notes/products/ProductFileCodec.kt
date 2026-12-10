package edu.androidsec.notes.products

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Обмен одним товаром через JSON. Идентификатор и источник не импортируются из файла. */
object ProductFileCodec {
    const val MAX_BYTES = 64 * 1024

    fun encode(product: Product): String = JSONObject()
        .put("version", 1).put("name", product.name).put("description", product.description).toString(2)

    fun decode(text: String): ProductInput {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Файл слишком большой" }
        val parser = JSONTokener(text)
        val json = parser.nextValue() as? JSONObject ?: error("Ожидается JSON-объект")
        require(parser.nextClean() == '\u0000') { "Лишние данные после JSON" }
        require(json.opt("version") == 1) { "Неподдерживаемая версия файла" }
        val name = json.opt("name") as? String ?: error("Отсутствует строка name")
        val description = json.opt("description") as? String ?: error("Отсутствует строка description")
        // Поля id/source/sourceFile из внешнего JSON намеренно игнорируются.
        return ProductInput(name, description).validated()
    }

    fun read(resolver: ContentResolver, uri: Uri): ProductInput {
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                require(out.size() + count <= MAX_BYTES) { "Файл больше 64 КБ" }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        } ?: error("Не удалось открыть файл")
        // Некорректный UTF-8 отвергаем вместо незаметной подмены символов.
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        return decode(text)
    }

    fun displayName(resolver: ContentResolver, uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0)?.take(200) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Имя файла не предоставлено"

    fun write(resolver: ContentResolver, uri: Uri, product: Product) {
        // SAF предоставляет URI выбранного пользователем документа; пути вручную не строятся.
        val stream = resolver.openOutputStream(uri, "wt") ?: error("Не удалось открыть файл для записи")
        stream.use { it.write(encode(product).toByteArray(Charsets.UTF_8)) }
    }
}
