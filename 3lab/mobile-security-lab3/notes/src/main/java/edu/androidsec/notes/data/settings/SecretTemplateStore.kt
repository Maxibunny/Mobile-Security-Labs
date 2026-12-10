package edu.androidsec.notes.data.settings

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import edu.androidsec.notes.domain.Note
import edu.androidsec.notes.domain.NoteValidator
import edu.androidsec.notes.security.FieldCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

// Preferences DataStore сохраняет ключи и значения в файле secret_template.preferences_pb.
private val Context.templateDataStore by preferencesDataStore(name = "secret_template")

class SecretTemplateStore(context: Context) {
    private val store = context.applicationContext.templateDataStore
    // На каждое из трёх полей приходится два ключа настроек: cipher и iv.
    private fun cipherKey(field: String) = stringPreferencesKey("${field}_cipher")
    private fun ivKey(field: String) = stringPreferencesKey("${field}_iv")

    // Отсутствие обеих частей означает пустое поле; отсутствие только одной — повреждённые данные.
    suspend fun load(): Note = withContext(Dispatchers.IO) {
        val prefs = store.data.first()
        fun read(field: String): String {
            val c = prefs[cipherKey(field)]
            val iv = prefs[ivKey(field)]
            if (c == null && iv == null) return ""
            check(c != null && iv != null) { "Повреждённый шаблон" }
            // Base64 — лишь кодирование байтов для строковых Preferences; шифрование выполняет FieldCrypto.
            return FieldCrypto.decrypt(Base64.decode(c, Base64.NO_WRAP),
                Base64.decode(iv, Base64.NO_WRAP), "template.$field")
        }
        Note(title = read("title"), body = read("body"), tags = read("tags"), isSecret = true)
    }

    // Сначала проверяем поля, затем шифруем все три и сохраняем одним edit DataStore.
    suspend fun save(note: Note) = withContext(Dispatchers.IO) {
        val error = NoteValidator.validate(note)
        require(error == null) { error ?: "Некорректный шаблон" }
        val fields = mapOf("title" to note.title, "body" to note.body, "tags" to note.tags)
        // AAD template.* отделяет шаблоны от заметок note.* даже при использовании одного ключа.
        val encrypted = fields.mapValues { (field, value) -> FieldCrypto.encrypt(value, "template.$field") }
        store.edit { prefs ->
            encrypted.forEach { (field, value) ->
                prefs[cipherKey(field)] = Base64.encodeToString(value.cipher, Base64.NO_WRAP)
                prefs[ivKey(field)] = Base64.encodeToString(value.iv, Base64.NO_WRAP)
            }
        }
        Unit
    }

    // Удаляем настройки шаблона, но не ключ AndroidKeyStore и не сохранённые заметки.
    suspend fun reset() { store.edit { it.clear() } }
}
