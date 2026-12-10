package edu.androidsec.notes.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import edu.androidsec.notes.domain.Note
import edu.androidsec.notes.security.FieldCrypto

/** Схема v3: у секретных записей открытые поля пусты, шифротексты и IV хранятся отдельно. */
@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val body: String,
    @ColumnInfo(name = "photo_path") val photoPath: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(defaultValue = "''") val tags: String = "",
    @ColumnInfo(name = "is_secret", defaultValue = "0") val isSecret: Boolean = false,
    @ColumnInfo(name = "pending_delete_at", defaultValue = "0") val pendingDeleteAt: Long = 0L,
    // ЛР4: шесть nullable BLOB-колонок. У обычных заметок все они NULL.
    @ColumnInfo(name = "title_cipher") val titleCipher: ByteArray? = null,
    @ColumnInfo(name = "title_iv") val titleIv: ByteArray? = null,
    @ColumnInfo(name = "body_cipher") val bodyCipher: ByteArray? = null,
    @ColumnInfo(name = "body_iv") val bodyIv: ByteArray? = null,
    @ColumnInfo(name = "tags_cipher") val tagsCipher: ByteArray? = null,
    @ColumnInfo(name = "tags_iv") val tagsIv: ByteArray? = null,
)

// Чтение: из формата SQLite в модель UI; секретные поля расшифровываем только в памяти.
fun NoteEntity.toDomain(): Note {
    if (!isSecret) return Note(id, title, body, photoPath, updatedAt, tags, false, pendingDeleteAt)
    return Note(id, FieldCrypto.decrypt(titleCipher, titleIv, "note.title"),
        FieldCrypto.decrypt(bodyCipher, bodyIv, "note.body"), photoPath, updatedAt,
        FieldCrypto.decrypt(tagsCipher, tagsIv, "note.tags"), true, pendingDeleteAt)
}

// Запись: модель UI преобразуется в строку Room с учётом текущего флага isSecret.
fun Note.toEntity(): NoteEntity {
    val plain = NoteEntity(id, title, body, photoPath, updatedAt, tags, isSecret, pendingDeleteAt)
    if (!isSecret) return plain
    // Три независимых вызова encrypt дают три отдельных случайных IV.
    val t = FieldCrypto.encrypt(title, "note.title")
    val b = FieldCrypto.encrypt(body, "note.body")
    val g = FieldCrypto.encrypt(tags, "note.tags")
    // В Room передаём только шифротексты; старые NOT NULL-поля заменяем пустыми строками.
    return plain.copy(title = "", body = "", tags = "", titleCipher = t.cipher, titleIv = t.iv,
        bodyCipher = b.cipher, bodyIv = b.iv, tagsCipher = g.cipher, tagsIv = g.iv)
}
