package edu.androidsec.notes.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.androidsec.notes.data.NotesRepository
import edu.androidsec.notes.domain.Note
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Ошибка чтения/шифрования не означает пустую БД: показываем её и предлагаем повторить. */
@OptIn(ExperimentalCoroutinesApi::class)
class NotesListViewModel(private val repository: NotesRepository) : ViewModel() {
    private val reload = MutableStateFlow(0)
    val error = MutableStateFlow<String?>(null)
    val notes = reload.flatMapLatest {
        repository.observeAll().onStart { error.value = null }.catch {
            error.value = "Не удалось прочитать заметки. Повторите попытку."
            emit(emptyList<Note>())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList<Note>())

    fun retry() { reload.update { it + 1 } }

    fun delete(id: Long) { viewModelScope.launch {
        try { repository.requestDelete(id) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error.value = "Не удалось удалить заметку" }
    } }
}
