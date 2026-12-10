package edu.androidsec.notes.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import edu.androidsec.notes.security.FieldCrypto

/** ЛР4: версия 3; сохраняем путь обновления 1 → 2 → 3 без пересоздания таблицы. */
@Database(entities = [NoteEntity::class], version = 3, exportSchema = true)
abstract class NotesDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    companion object {
        const val NAME = "notes.db"
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notes ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN is_secret INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE notes ADD COLUMN pending_delete_at INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Room выполняет upgrade в транзакции. При исключении откатываются и ALTER, и UPDATE.
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Шесть новых колонок допускают NULL: обычные строки не нужно изменять.
                db.execSQL("ALTER TABLE notes ADD COLUMN title_cipher BLOB")
                db.execSQL("ALTER TABLE notes ADD COLUMN title_iv BLOB")
                db.execSQL("ALTER TABLE notes ADD COLUMN body_cipher BLOB")
                db.execSQL("ALTER TABLE notes ADD COLUMN body_iv BLOB")
                db.execSQL("ALTER TABLE notes ADD COLUMN tags_cipher BLOB")
                db.execSQL("ALTER TABLE notes ADD COLUMN tags_iv BLOB")
                // Включая записи, ожидающие окончательного удаления (Undo).
                // Порции по одной записи: курсор закрывается до UPDATE, не копим весь открытый текст.
                while (true) {
                    val row = db.query("SELECT id, title, body, tags FROM notes WHERE is_secret = 1 AND title_cipher IS NULL LIMIT 1").use { c ->
                        if (!c.moveToFirst()) null else NoteEntity(id = c.getLong(0), title = c.getString(1),
                            body = c.getString(2), tags = c.getString(3), photoPath = null, updatedAt = 0, isSecret = true)
                    } ?: break
                    // Шифруем исходные значения до их очистки. При ошибке транзакция не завершится.
                    val t = FieldCrypto.encrypt(row.title, "note.title")
                    val b = FieldCrypto.encrypt(row.body, "note.body")
                    val g = FieldCrypto.encrypt(row.tags, "note.tags")
                    // Одним UPDATE записываем пары cipher/IV и стираем открытые поля. id, даты и флаги не меняем.
                    db.execSQL("""UPDATE notes SET title='', body='', tags='', title_cipher=?, title_iv=?,
                        body_cipher=?, body_iv=?, tags_cipher=?, tags_iv=? WHERE id=?""",
                        arrayOf(t.cipher, t.iv, b.cipher, b.iv, g.cipher, g.iv, row.id))
                }
            }
        }

        fun create(context: Context): NotesDatabase =
            Room.databaseBuilder(context.applicationContext, NotesDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3) // Ни в коем случае не destructive migration.
                .addCallback(SeedCallback)
                .build()
    }

    /** Образцы только при ПЕРВОМ создании, не при миграции. */
    private object SeedCallback : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            val now = System.currentTimeMillis()
            db.execSQL(
                "INSERT INTO notes (id, title, body, photo_path, updated_at) VALUES " +
                    "(1, 'Подготовиться к защите ЛР2', " +
                    "'Проверить каждую точку входа через adb: am start, am broadcast, content query.', NULL, ${now - 2000}), " +
                    "(2, 'Прочитать лекцию 6', " +
                    "'Явные и неявные интенты, android:exported, PendingIntent и FLAG_IMMUTABLE.', NULL, ${now - 1000}), " +
                    "(3, 'Список покупок', 'Молоко, хлеб, кофе.', NULL, $now)"
            )
        }
    }
}
