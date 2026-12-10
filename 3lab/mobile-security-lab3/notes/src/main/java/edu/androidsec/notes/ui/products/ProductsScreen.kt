package edu.androidsec.notes.ui.products

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import android.net.Uri
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import edu.androidsec.notes.appContainer
import edu.androidsec.notes.products.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductsScreen(onBack: () -> Unit) {
    val container = LocalContext.current.appContainer
    val repository = container.productRepository
    val settingsStore = container.productSettingsStore
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(ProductSettings(false, false)) }
    var products by remember { mutableStateOf(emptyList<Product>()) }
    var selected by remember { mutableStateOf<Product?>(null) }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(true) }
    var ready by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    // Запоминаем id при открытии системного диалога, чтобы экспортировать именно выбранный товар.
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingImport by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExport by rememberSaveable { mutableStateOf<String?>(null) }

    fun show(product: Product?) {
        selected = product
        name = product?.name.orEmpty()
        description = product?.description.orEmpty()
    }
    fun runTask(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message ?: "Ошибка операции" }
            finally { busy = false }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingImport = uri?.toString()
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        pendingExport = uri?.toString()
        if (uri == null) exportId = null
    }
    // Если Activity пересоздалась во время системного диалога, сначала загружаем настройки,
    // затем обрабатываем результат. Проверку разрешения операции повторяет репозиторий.
    LaunchedEffect(ready, busy, pendingImport, pendingExport) {
        if (ready && !busy) {
            val importUri = pendingImport
            val exportUri = pendingExport
            if (importUri != null) {
                pendingImport = null
                runTask {
                    val p = repository.importFile(Uri.parse(importUri))
                    products = repository.list(); show(p); message = "Товар импортирован"
                }
            } else if (exportUri != null) {
                val id = exportId
                exportId = null; pendingExport = null
                if (id != null) runTask {
                    repository.exportFile(id, Uri.parse(exportUri)); message = "Файл сохранён"
                }
            }
        }
    }
    LaunchedEffect(repository) {
        try { settings = settingsStore.load(); products = repository.list(); ready = true }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { message = e.message ?: "Не удалось открыть каталог" }
        finally { busy = false }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Товары") }, navigationIcon = {
        TextButton(onClick = onBack, enabled = !busy) { Text("Назад") }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Настройки операций", style = MaterialTheme.typography.titleLarge)
            // Флаг сохраняется сразу; при ошибке старое значение остаётся в UI.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Разрешить импорт", Modifier.weight(1f))
                Switch(checked = settings.allowImport, enabled = ready && !busy, onCheckedChange = { value ->
                    runTask { val next = settings.copy(allowImport = value); settingsStore.save(next); settings = next }
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Разрешить экспорт", Modifier.weight(1f))
                Switch(checked = settings.allowExport, enabled = ready && !busy, onCheckedChange = { value ->
                    runTask { val next = settings.copy(allowExport = value); settingsStore.save(next); settings = next }
                })
            }
            HorizontalDivider()
            Text("Каталог", style = MaterialTheme.typography.titleLarge)
            Button(enabled = ready && !busy, onClick = { show(null); message = "" }) { Text("Новый товар") }
            OutlinedButton(enabled = ready && !busy && settings.allowImport,
                onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) }) { Text("Загрузить из файла") }
            if (products.isEmpty()) Text("Каталог пока пуст")
            products.forEach { p ->
                OutlinedButton(enabled = ready && !busy, modifier = Modifier.fillMaxWidth(), onClick = { show(p); message = "" }) {
                    Text(p.name)
                }
            }
            HorizontalDivider()
            Text(if (selected == null) "Новый товар" else "Данные товара", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(name, { name = it }, label = { Text("Название") }, enabled = ready && !busy,
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(description, { description = it }, label = { Text("Описание") }, enabled = ready && !busy,
                modifier = Modifier.fillMaxWidth(), minLines = 2)
            // Источник — обычный Text, нет поля ввода и нет обработчика изменения.
            Text(if (selected?.source == ProductSource.FILE) "Источник: файл" else "Источник: ручной ввод")
            selected?.sourceFile?.let { Text("Имя исходного файла: $it") }
            Button(enabled = ready && !busy, onClick = {
                val input = ProductInput(name, description)
                val id = selected?.id
                runTask {
                    val p = if (id == null) repository.create(input) else repository.update(id, input)
                    products = repository.list(); show(p); message = "Товар сохранён"
                }
            }) { Text("Сохранить товар") }
            OutlinedButton(enabled = ready && !busy && settings.allowExport && selected != null,
                onClick = {
                    exportId = selected?.id
                    exportLauncher.launch("product.json")
                }) { Text("Сохранить в файл") }
            Text("Экспортируется сохранённая версия товара, без внутреннего идентификатора и источника.",
                style = MaterialTheme.typography.bodySmall)
            if (busy) CircularProgressIndicator()
            if (message.isNotBlank()) Text(message)
        }
    }
}
