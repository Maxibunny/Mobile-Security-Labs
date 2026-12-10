package edu.androidsec.notes.data

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import edu.androidsec.notes.data.db.NotesDatabase
import edu.androidsec.notes.data.db.toDomain
import edu.androidsec.notes.data.settings.SecretTemplateStore
import edu.androidsec.notes.domain.Note
import edu.androidsec.notes.security.FieldCrypto
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

// Инструментальные тесты используют настоящий Room и AndroidKeyStore на устройстве.
@RunWith(AndroidJUnit4::class)
class Lab4EncryptionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    // Создаём временную БД v2 с обычной, секретной и ожидающей удаления записью; открываем как v3.
    @Test fun v2MigrationPreservesOrdinarySecretAndPendingRows() = runBlocking {
        val name = "lab4-migration-${System.nanoTime()}.db"
        val old = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        old.execSQL("""CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            title TEXT NOT NULL, body TEXT NOT NULL, photo_path TEXT, updated_at INTEGER NOT NULL,
            tags TEXT NOT NULL DEFAULT '', is_secret INTEGER NOT NULL DEFAULT 0,
            pending_delete_at INTEGER NOT NULL DEFAULT 0)""")
        old.execSQL("INSERT INTO notes VALUES(41,'Public','public body',NULL,123,'public',0,0)")
        old.execSQL("INSERT INTO notes VALUES(42,'Secret','private body','/private/photo.jpg',456,'private',1,0)")
        old.execSQL("INSERT INTO notes VALUES(43,'Pending','pending body',NULL,789,'pending',1,999)")
        old.version = 2
        old.close()
        val db = Room.databaseBuilder(context, NotesDatabase::class.java, name)
            .addMigrations(NotesDatabase.MIGRATION_1_2, NotesDatabase.MIGRATION_2_3).build()
        try {
            val dao = db.noteDao()
            val ordinary = requireNotNull(dao.getById(41))
            assertEquals(Note(41, "Public", "public body", null, 123, "public"), ordinary.toDomain())
            assertNull(ordinary.titleCipher); assertNull(ordinary.titleIv)
            assertNull(ordinary.bodyCipher); assertNull(ordinary.bodyIv)
            assertNull(ordinary.tagsCipher); assertNull(ordinary.tagsIv)
            val secret = requireNotNull(dao.getById(42))
            assertEncrypted(secret.title, secret.body, secret.tags, secret.titleIv, secret.bodyIv, secret.tagsIv)
            assertEquals(Note(42, "Secret", "private body", "/private/photo.jpg", 456, "private", true), secret.toDomain())
            val pending = dao.observePending().first().single()
            assertEncrypted(pending.title, pending.body, pending.tags, pending.titleIv, pending.bodyIv, pending.tagsIv)
            assertEquals(Note(43, "Pending", "pending body", null, 789, "pending", true, 999), pending.toDomain())
            assertEquals(3, db.openHelper.readableDatabase.version)
        } finally { db.close(); context.deleteDatabase(name) }
        Unit
    }

    // Искусственный сбой ПОСЛЕ настоящего шифрования и ALTER/UPDATE проверяет откат Room.
    @Test fun failedMigrationRollsBackSchemaAndPlaintext() = runBlocking {
        val name = "lab4-rollback-${System.nanoTime()}.db"
        val old = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        old.use {
            it.execSQL("""CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                title TEXT NOT NULL, body TEXT NOT NULL, photo_path TEXT, updated_at INTEGER NOT NULL,
                tags TEXT NOT NULL DEFAULT '', is_secret INTEGER NOT NULL DEFAULT 0,
                pending_delete_at INTEGER NOT NULL DEFAULT 0)""")
            it.execSQL("INSERT INTO notes VALUES(8,'Secret','body',NULL,123,'tag',1,0)")
            it.version = 2
        }
        val failing = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                NotesDatabase.MIGRATION_2_3.migrate(db)
                error("Test rollback")
            }
        }
        try {
            val broken = Room.databaseBuilder(context, NotesDatabase::class.java, name)
                .addMigrations(failing).build()
            try {
                assertTrue(runCatching { broken.noteDao().getById(8) }.isFailure)
            } finally { broken.close() }
            // Смотрим v2 напрямую, не запуская другую миграцию.
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null,
                SQLiteDatabase.OPEN_READONLY).use { raw ->
                assertEquals(2, raw.version)
                raw.rawQuery("SELECT * FROM notes WHERE id=8", null).use { row ->
                    assertTrue(row.moveToFirst())
                    assertEquals(8, row.columnCount)
                    assertEquals("Secret", row.getString(row.getColumnIndexOrThrow("title")))
                    assertEquals("body", row.getString(row.getColumnIndexOrThrow("body")))
                    assertEquals("tag", row.getString(row.getColumnIndexOrThrow("tags")))
                }
            }
            // Повторный запуск с нормальной миграцией восстанавливает доступ без потери данных.
            val recovered = Room.databaseBuilder(context, NotesDatabase::class.java, name)
                .addMigrations(NotesDatabase.MIGRATION_2_3).build()
            try {
                assertEquals("Secret", recovered.noteDao().getById(8)?.toDomain()?.title)
                assertEquals(3, recovered.openHelper.readableDatabase.version)
            } finally { recovered.close() }
        } finally { context.deleteDatabase(name) }
        Unit
    }

    // Проверяем обе смены секретности, отсутствие в поиске и новые IV после редактирования.
    @Test fun repositoryEncryptsNewEditsAndBothSecretTransitions() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, NotesDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dao = db.noteDao()
            val repo = RoomNotesRepository(dao, scope)
            val id = repo.save(Note(title = "public", body = "text", tags = "tag"))
            assertNull(dao.getById(id)?.titleCipher)
            repo.save(requireNotNull(repo.get(id)).copy(isSecret = true))
            val first = requireNotNull(dao.getById(id))
            assertEncrypted(first.title, first.body, first.tags, first.titleIv, first.bodyIv, first.tagsIv)
            assertEquals("public", repo.get(id)?.title)
            assertTrue(repo.search("public", NoteSort.NEWEST).first().isEmpty())
            repo.save(requireNotNull(repo.get(id)).copy(body = "edited"))
            val second = requireNotNull(dao.getById(id))
            assertFalse(requireNotNull(first.titleIv).contentEquals(requireNotNull(second.titleIv)))
            assertFalse(requireNotNull(first.bodyIv).contentEquals(requireNotNull(second.bodyIv)))
            assertFalse(requireNotNull(first.tagsIv).contentEquals(requireNotNull(second.tagsIv)))
            assertEquals("edited", repo.get(id)?.body)
            repo.save(requireNotNull(repo.get(id)).copy(isSecret = false))
            val plain = requireNotNull(dao.getById(id))
            assertEquals("public", plain.title); assertEquals("edited", plain.body)
            assertNull(plain.titleCipher); assertNull(plain.titleIv)
            assertNull(plain.bodyCipher); assertNull(plain.bodyIv)
            assertNull(plain.tagsCipher); assertNull(plain.tagsIv)
            val newId = repo.save(Note(title = "new secret", isSecret = true))
            assertEquals("", dao.getById(newId)?.title)
            assertEquals("new secret", repo.get(newId)?.title)
        } finally { scope.cancel(); db.close() }
        Unit
    }

    // Проверяем целостность: чужое имя поля (AAD) или изменение байта должны мешать расшифрованию.
    @Test fun gcmRejectsTamperedCiphertextAndWrongField() {
        val field = FieldCrypto.encrypt("secret", "note.title")
        assertEquals("secret", FieldCrypto.decrypt(field.cipher, field.iv, "note.title"))
        assertTrue(runCatching { FieldCrypto.decrypt(field.cipher, field.iv, "note.body") }.isFailure)
        val tampered = field.cipher.copyOf()
        tampered[0] = (tampered[0].toInt() xor 1).toByte()
        assertTrue(runCatching { FieldCrypto.decrypt(tampered, field.iv, "note.title") }.isFailure)
    }

    // Проверяем сохранение, чтение, повторное шифрование и сброс шаблона в DataStore.
    @Test fun encryptedPreferencesRoundTripAndReset() = runBlocking {
        val store = SecretTemplateStore(context)
        // Восстанавливаем прежнее значение после теста; лучше запускать на тестовом эмуляторе.
        val previous = store.load()
        try {
            val note = Note(title = "template test marker", body = "private template marker", tags = "test", isSecret = true)
            store.save(note)
            assertEquals(note, store.load())
            val file = context.filesDir.resolve("datastore/secret_template.preferences_pb")
            val first = file.readBytes()
            assertFalse(first.toString(Charsets.UTF_8).contains(note.title))
            assertFalse(first.toString(Charsets.UTF_8).contains(note.body))
            store.save(note)
            assertFalse(first.contentEquals(file.readBytes()))
            store.reset()
            assertEquals(Note(isSecret = true), store.load())
        } finally { store.save(previous) }
    }

    // Открытые поля пусты; у каждого поля 12-байтовый IV, все три IV различаются.
    private fun assertEncrypted(title: String, body: String, tags: String,
        titleIv: ByteArray?, bodyIv: ByteArray?, tagsIv: ByteArray?) {
        assertEquals("", title); assertEquals("", body); assertEquals("", tags)
        val ivs = listOf(titleIv, bodyIv, tagsIv).map { requireNotNull(it) }
        assertTrue(ivs.all { it.size == 12 })
        assertEquals(3, ivs.map { it.toList() }.distinct().size)
    }
}
