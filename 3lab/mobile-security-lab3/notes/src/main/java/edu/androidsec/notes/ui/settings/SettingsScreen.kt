package edu.androidsec.notes.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import edu.androidsec.notes.appContainer
import edu.androidsec.notes.domain.Note
import edu.androidsec.notes.domain.NoteValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
// Экран редактирования личного шаблона. Здесь нет прямой записи открытого текста в DataStore.
fun SettingsScreen(onBack: () -> Unit, onProducts: () -> Unit = {}) {
    val context = LocalContext.current
    val store = context.appContainer.secretTemplateStore
    val scope = rememberCoroutineScope()
    // remember хранит введённый текст в памяти Compose, не в SavedState.
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    // На экране виден расшифрованный шаблон, поэтому блокируем системные снимки экрана.
    DisposableEffect(context) {
        var c: Context? = context
        while (c is ContextWrapper && c !is Activity) c = c.baseContext
        val window = (c as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    // При открытии читаем и расшифровываем шаблон; ошибка чтения блокирует сохранение до сброса.
    LaunchedEffect(store) {
        try {
            val note = store.load()
            title = note.title; body = note.body; tags = note.tags
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { failed = true; message = "Не удалось прочитать шаблон" }
        finally { busy = false }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Настройки") }, navigationIcon = {
        TextButton(onClick = onBack, enabled = !busy) { Text("Назад") }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Шаблон секретной заметки", style = MaterialTheme.typography.titleLarge)
            Text("Поля автоматически подставляются при создании заметки через значок замка.")
            OutlinedTextField(title, { title = it }, label = { Text("Заголовок") }, singleLine = true,
                enabled = !busy && !failed, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(body, { body = it }, label = { Text("Текст") },
                enabled = !busy && !failed, modifier = Modifier.fillMaxWidth(), minLines = 4)
            OutlinedTextField(tags, { tags = it }, label = { Text("Теги") }, singleLine = true,
                enabled = !busy && !failed, modifier = Modifier.fillMaxWidth())
            // Проверяем те же ограничения, что в редакторе; store.save шифрует данные до записи.
            Button(enabled = !busy && !failed, onClick = {
                val note = Note(title = title, body = body, tags = tags, isSecret = true)
                val error = NoteValidator.validate(note)
                if (error != null) message = error else {
                    busy = true
                    scope.launch {
                        try { store.save(note); message = "Шаблон сохранён" }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { message = "Не удалось сохранить шаблон" }
                        finally { busy = false }
                    }
                }
            }) { Text("Сохранить шаблон") }
            // Сброс удаляет только шаблон и очищает форму; существующие заметки не меняются.
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { store.reset(); title = ""; body = ""; tags = ""; failed = false; message = "Шаблон сброшен" }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { message = "Не удалось сбросить шаблон" }
                    finally { busy = false }
                }
            }) { Text("Сбросить шаблон") }
            HorizontalDivider()
            Text("Дополнительные критерии", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(enabled = !busy, onClick = onProducts) { Text("Товары и настройки импорта/экспорта") }
            if (busy) CircularProgressIndicator()
            if (message.isNotEmpty()) Text(message)
        }
    }
}
