package edu.androidsec.notes.data

import android.util.Log
import edu.androidsec.notes.data.db.NoteDao
import edu.androidsec.notes.data.db.toDomain
import edu.androidsec.notes.data.db.toEntity
import edu.androidsec.notes.domain.Note
import edu.androidsec.notes.domain.NoteValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn

/** Варианты сортировки фиксированы; пользователь никогда не вводит SQL. */
enum class NoteSort { TITLE, NEWEST, OLDEST }

data class DeleteTicket(val id: Long, val deadline: Long)

interface NotesRepository {
    fun observeAll(): Flow<List<Note>>
    fun observePending(): Flow<List<DeleteTicket>>
    fun search(text: String, sort: NoteSort): Flow<List<Note>>
    suspend fun get(id: Long): Note?
    suspend fun save(note: Note): Long
    suspend fun requestDelete(id: Long): DeleteTicket?
    suspend fun undoDelete(ticket: DeleteTicket): Boolean
}

/** Слой между UI и Room: повторная валидация, шифрование через преобразования модели, отложенное удаление. */
class RoomNotesRepository(
    private val dao: NoteDao,
    scope: CoroutineScope,
    private val onFinalized: (Long, String?) -> Unit = { _, _ -> },
    private val onOrphanedPhoto: (String) -> Unit = {},
    private val onMarkedForDeletion: (Long) -> Unit = {},
) : NotesRepository {
    init {
        // Flow подхватывает tombstone после перезапуска процесса: удаление не теряется и не бывает «наполовину».
        scope.launch {
            dao.observePending().retryWhen { cause, _ ->
                // Ошибка открытия БД (например, миграция не завершилась): данные не удаляем.
                if (cause is CancellationException || cause !is Exception) return@retryWhen false
                Log.e("NotesRepository", "Cannot observe pending deletions", cause)
                delay(5000L)
                true
            }.collectLatest { entries ->
                coroutineScope {
                    entries.forEach { entry ->
                        launch {
                            delay((entry.pendingDeleteAt - System.currentTimeMillis()).coerceAtLeast(0))
                            // После DB-DELETE доводим очистку до конца, даже если Flow уже переиздал список.
                            withContext(NonCancellable) {
                                try {
                                    if (dao.finalizeDeletion(entry.id, entry.pendingDeleteAt) == 1) {
                                        val unusedPath = entry.photoPath?.takeIf {
                                            dao.countPhotoReferences(it) == 0
                                        }
                                        runCatching { onFinalized(entry.id, unusedPath) }
                                    }
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) {
                                    Log.e("NotesRepository", "Cannot finalize deletion", e)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ЛР4: DAO возвращает хранимые строки, toDomain расшифровывает секретные поля на IO-потоке.
    override fun observeAll() = dao.observeAll().map { rows -> rows.map { it.toDomain() } }.flowOn(Dispatchers.IO)

    override fun observePending(): Flow<List<DeleteTicket>> = dao.observePending().map { rows ->
        rows.map { DeleteTicket(it.id, it.pendingDeleteAt) }
    }

    override fun search(text: String, sort: NoteSort): Flow<List<Note>> {
        val pattern = escapeLike(text)
        val records = when (sort) {
            NoteSort.TITLE -> dao.searchByTitle(pattern)
            NoteSort.NEWEST -> dao.searchNewest(pattern)
            NoteSort.OLDEST -> dao.searchOldest(pattern)
        }
        return records.map { rows -> rows.map { it.toDomain() } }
    }

    // Чтение одной записи для редактора: преобразование и криптография выполняются вне UI-потока.
    override suspend fun get(id: Long) = withContext(Dispatchers.IO) { dao.getById(id)?.toDomain() }

    override suspend fun save(note: Note): Long {
        // Даже если UI обойдён, недопустимые данные не попадут в Room.
        val error = NoteValidator.validate(note)
        require(error == null) { error ?: "Некорректная заметка" }
        require(note.pendingDeleteAt == 0L) { "Нельзя изменять удаляемую заметку" }
        val stamped = note.copy(updatedAt = System.currentTimeMillis(), tags = note.tags.trimEnd())
        // toEntity выбирает открытое или зашифрованное представление по текущему isSecret.
        val stored = withContext(Dispatchers.IO) { stamped.toEntity() }
        if (note.isNew) return dao.insert(stored)
        // UPDATE не воскрешает tombstone; прежнее фото удаляем только если никто на него не ссылается.
        val previousPhoto = dao.getById(note.id)?.photoPath
        // При снятии секретности новые BLOB равны NULL, при включении открытые поля пусты.
        require(dao.updateActive(note.id, stored.title, stored.body, stored.photoPath,
            stored.updatedAt, stored.tags, stored.isSecret, stored.titleCipher, stored.titleIv,
            stored.bodyCipher, stored.bodyIv, stored.tagsCipher, stored.tagsIv) == 1) { "Заметка не найдена" }
        if (previousPhoto != null && previousPhoto != stamped.photoPath &&
            dao.countPhotoReferences(previousPhoto) == 0) {
            runCatching { onOrphanedPhoto(previousPhoto) }
        }
        return note.id
    }

    override suspend fun requestDelete(id: Long): DeleteTicket? {
        if (id <= 0) return null
        val deadline = System.currentTimeMillis() + 5000L
        return if (dao.markForDeletion(id, deadline) == 1) {
            // Уже показанное напоминание больше не должно оставаться на экране блокировки.
            runCatching { onMarkedForDeletion(id) }
            DeleteTicket(id, deadline)
        } else null
    }

    override suspend fun undoDelete(ticket: DeleteTicket): Boolean {
        if (System.currentTimeMillis() >= ticket.deadline) return false
        return dao.undoDeletion(ticket.id, ticket.deadline) == 1
    }

    companion object {
        /** % _ и обратная косая черта превращаются в литералы, а не wildcard. */
        fun escapeLike(text: String): String = "%" + buildString {
            for (c in text) {
                if (c == '%' || c == '_' || c == '\\') append('\\')
                append(c)
            }
        } + "%"
    }
}
