# Мобильная безопасность — лабораторная работа №4 «Шифрование»

## 1. Как запустить приложение

Через терминал из корня проекта:

```powershell
.\gradlew.bat :notes:assembleDebug :client:assembleDebug
adb devices
adb install -r notes/build/outputs/apk/debug/notes-debug.apk
adb install -r client/build/outputs/apk/debug/client-debug.apk
adb shell am start -n edu.androidsec.notes/.MainActivity
```

## 2. Главная демонстрация — миграция Room 2 → 3

### Этап A. Сборка ЛР3

Сохрани изменения в `lab4`, затем:

```powershell
git switch main
.\gradlew.bat :notes:assembleDebug
adb install -r notes/build/outputs/apk/debug/notes-debug.apk
adb shell am start -n edu.androidsec.notes/.MainActivity
```

При переходе на `main` Android Studio может потребовать Sync. На старой версии нажми «+», заполни поля, сохрани, вернись назад. Повтори для секретной заметки, включив переключатель «Секретная заметка» перед сохранением.

| Поле | Обычная | Секретная |
|---|---|---|
| Заголовок | `PUBLIC_LAB4` | `SECRET_LAB4` |
| Текст | `public marker 123` | `private marker 456` |
| Теги | `public` | `private-tag` |
| Секретность | Выкл. | Вкл. |

### Этап B. Показать старую БД

Android Studio → View → Tool Windows → App Inspection → Database Inspector. Выбери работающий процесс `edu.androidsec.notes`, базу `notes.db`. Открой New Query. На поддерживаемом устройстве (API 26+) выполни запросы отдельно:

```sql
PRAGMA user_version;
```

Ожидается `2`.

```sql
SELECT id, title, body, tags, is_secret, updated_at, photo_path, pending_delete_at
FROM notes
ORDER BY id;
```

Запиши id и даты двух тестовых заметок или сделай снимок Database Inspector. В ЛР3 обе записи ещё содержат открытый текст. `is_secret=1` — признак секретности, но не шифрование.

### Этап C. Обновить до ЛР4 поверх ЛР3

```powershell
adb shell am force-stop edu.androidsec.notes
git switch lab4
.\gradlew.bat :notes:assembleDebug
adb install -r notes/build/outputs/apk/debug/notes-debug.apk
adb shell am start -n edu.androidsec.notes/.MainActivity
```

После переключения при необходимости выполни Gradle Sync. `adb install -r` сохраняет данные установленного приложения при совместимой подписи. `versionCode` в исходных архивах повышен с 1 до 2. Нажимать Uninstall или Clear data нельзя. При `INSTALL_FAILED_UPDATE_INCOMPATIBLE` проверь подпись и используй ту же среду сборки, а не удаляй старое приложение.

### Этап D. Проверить новую БД

Снова подключи Database Inspector к работающему процессу. Выполни:

```sql
PRAGMA user_version;
```

Ожидается `3`. Затем:

```sql
SELECT id, title, body, tags, is_secret, updated_at, photo_path, pending_delete_at,
       title_cipher IS NULL AS title_cipher_is_null,
       hex(title_cipher) AS title_cipher_hex, hex(title_iv) AS title_iv_hex,
       hex(body_cipher) AS body_cipher_hex, hex(body_iv) AS body_iv_hex,
       hex(tags_cipher) AS tags_cipher_hex, hex(tags_iv) AS tags_iv_hex
FROM notes ORDER BY id;
```

| Что сравнить | Обычная | Секретная |
|---|---|---|
| `id`, `updated_at`, `photo_path`, `pending_delete_at`, `is_secret` | Без изменений | Без изменений |
| `title`, `body`, `tags` | Исходный текст | Пустые строки `''` |
| `*_cipher`, `*_iv` | SQL NULL (`title_cipher_is_null=1`) | BLOB, не NULL |
| Что видно в приложении | Исходные данные | Исходные данные после расшифрования; замок в списке |

`hex(NULL)` в SQLite может отображаться пустой строкой, поэтому для доказательства NULL используется `IS NULL`. В списке секретный заголовок отображается, текст тела скрыт. Открой обе заметки и проверь содержимое и теги. Не сохраняй их повторно до сравнения `updated_at`: обычное сохранение специально обновляет дату.

Дополнительный контроль:

```sql
SELECT COUNT(*) AS bad_secret_rows
FROM notes
WHERE is_secret = 1 AND (
    title <> '' OR body <> '' OR tags <> ''
    OR title_cipher IS NULL OR body_cipher IS NULL OR tags_cipher IS NULL
    OR title_iv IS NULL OR body_iv IS NULL OR tags_iv IS NULL
    OR length(title_iv) <> 12 OR length(body_iv) <> 12 OR length(tags_iv) <> 12
);
```

Ожидается `0`. Это контроль логических строк, а не гарантия физического стирания старых страниц SQLite/WAL. Ключ в AndroidKeyStore не хранится в БД.

## 3. Проверка шифрования при обычной работе (пункты 1 и 3 задания)

### 3.1. Проверка создания и повторного сохранения

В ЛР4 на главном экране нажми верхний замок («Новая секретная заметка»), введи `NEW_SECRET`, текст `new private text`, тег `private`, нажми «Сохранить». Вернись в список: заголовок и замок видны, тело скрыто. Открой запись: все поля читаются. В Database Inspector выполни:

```sql
SELECT id, length(title_iv), length(body_iv), length(tags_iv),
       hex(title_iv), hex(body_iv), hex(tags_iv)
FROM notes WHERE is_secret=1 ORDER BY id;
```

У каждого поля ожидается IV длиной 12 байт (24 шестнадцатеричных символа). Запиши IV новой заметки, измени только тело, нажми «Сохранить» и повтори запрос. **Все три IV должны измениться**, потому что `toEntity()` шифрует заново каждое поле при любом сохранении секретной заметки. В GCM случайный IV генерируется при `Cipher.init(ENCRYPT_MODE, key)`; IV не является ключом и может храниться рядом с шифротекстом.

### 3.2. Перевод обычной заметки в секретную и обратно

Открой `PUBLIC_LAB4`, включи «Секретная заметка», сохрани. SQL из раздела 2, этап D, должен показать пустые открытые поля, BLOB и `is_secret=1`; id сохраняется, `updated_at` меняется. Открой заметку: текст доступен. Затем выключи переключатель и сохрани. Открытые значения вернутся, шесть криптографических полей станут SQL NULL, `is_secret=0`. Без нажатия «Сохранить» переключатель меняет только черновик.

### 3.3. Поиск и сортировка

Нажми лупу, введи `PUBLIC_LAB4` либо часть обычного текста. Ожидается обычная запись. Введи `SECRET_LAB4` — секретной записи в результатах нет, даже если заголовок виден в главном списке. Создай ещё две обычные заметки с разными заголовками, сохраняй их в разное время; через меню сортировки выбери «По заголовку», «Сначала новые», «Сначала старые». Поиск по заголовку и телу, не по тегам; символы `%`, `_`, `\` экранируются. Все три SQL-запроса содержат `is_secret=0` и `pending_delete_at=0`.

## 4. Настройки и личный шаблон

1. На главном экране нажми шестерёнку → «Настройки» → «Шаблон секретной заметки».
2. Введи заголовок `TEMPLATE_TITLE_123`, текст `TEMPLATE_BODY_456`, теги `template-private`. Нажми «Сохранить шаблон». Ожидается сообщение «Шаблон сохранён».
3. Вернись назад и нажми верхний замок. Поля должны заполниться автоматически, переключатель секретности включён. Сохрани заметку. Обычный «+» создаёт пустую заметку; переключение обычного черновика не подставляет шаблон задним числом.
4. Закрой приложение и снова открой: шаблон должен сохраниться. В настройках нажми «Сбросить шаблон». После этого новая заметка через замок пустая, но секретная. Уже сохранённые заметки остаются неизменными.
5. Для проверки хранилища до сброса открой Device Explorer (в некоторых версиях Device File Explorer) → `/data/data/edu.androidsec.notes/files/datastore/secret_template.preferences_pb` (также `/data/user/0/...`). В debug-сборке можно экспортировать файл и убедиться, что он не содержит введённых маркеров. Это бинарный protobuf Preferences, не обычный текстовый файл. Имена ключей `title_cipher`, `title_iv`, `body_cipher`, `body_iv`, `tags_cipher`, `tags_iv` могут быть видны; значения — Base64 шифротекста/IV. Base64 сама по себе не шифрование.

Дополнительная локальная проверка после сохранения шаблона (PowerShell; читает байты на устройстве через run-as, ничего не изменяет):

```powershell
adb shell run-as edu.androidsec.notes ls files/datastore
adb shell run-as edu.androidsec.notes cat files/datastore/secret_template.preferences_pb
```

Во второй команде бинарный вывод может быть нечитаемым; для анализа байтов лучше экспортировать файл через Device Explorer. Доказательство реального шифрования: исходник `SecretTemplateStore.save()` и инструментальный тест `encryptedPreferencesRoundTripAndReset()`, а не только отсутствие читаемого текста. Настройки блокируют скриншоты через `FLAG_SECURE`.

## 5. Резервное копирование

Открой `notes/src/main/AndroidManifest.xml`, тег `<application>`. Покажи три атрибута:

```xml
android:allowBackup="false"
android:fullBackupContent="@xml/backup_rules"
android:dataExtractionRules="@xml/data_extraction_rules"
```

Первый отключает Auto Backup; следующие подключают правила для соответствующих версий Android. В `notes/src/main/res/xml/backup_rules.xml` и `data_extraction_rules.xml` перечислены `notes.db`, `notes.db-wal`, `notes.db-shm`, `notes.db-journal`, каталоги `datastore/` и `photos/`, а также `product_settings.xml` и `products_catalog.xml` в shared preferences. Новые правила Android 12+ задают исключения и для cloud-backup, и для device-transfer. Исключается вся БД, так как секретные и обычные записи хранятся вместе. Ключ AndroidKeyStore привязан к установке/устройству, перенос одного шифротекста без ключа не даст расшифровать его.

Для защиты достаточно показать исходники и Merged Manifest (Android Studio → AndroidManifest.xml → Merged Manifest); это проверка конфигурации, не фактическое испытание облачного сервиса. Старые облачные копии, созданные до таких правил, этим тестом не проверяются.

## 6. Проверка функций ЛР2–ЛР3

| Действие в приложении | Ожидаемое поведение / где проверить |
|---|---|
| «+», ввести заголовок, тело, теги и сохранить | До 100/5000 символов, до 5 тегов длиной 1–20 из `a-z`, `0-9`, дефиса; недопустимый ввод отклоняется. `NoteValidator.kt`, `NoteScreen.kt`. |
| Удалить заметку корзиной в списке или редакторе | Нажать «Отменить» в течение 5 секунд: запись возвращается; без отмены удаляется. `NotesRepository.kt`, `PendingDeletionNotice.kt`, `NoteDao.kt`. |
| Открыть секретную и обычную заметки, попробовать сделать скриншот | Для секретного редактора блокировка снимка; обычный редактор доступен для снимка. `NoteScreen.kt`, `DisposableEffect`. |
| «Копировать текст» | Буфер обмена получает чувствительную метку. `NoteScreen.kt`, `copySensitive()`. |
| «Прикрепить фото», сохранить, открыть, убрать фото | Системный выбор фото и приватное хранилище. `PhotoPicker.kt`, `PhotoStore.kt`, `NoteViewModel.kt`. Фото не шифруются. |
| «Напомнить через 10 секунд» (после сохранения) | Разреши уведомления, если Android просит. Для обычной заметки — заголовок; для секретной — обобщённое уведомление без заголовка; «Готово» закрывает его. `ReminderScheduler.kt`, `ReminderPermission.kt`, `ReminderActionReceiver.kt`. |
| «Поделиться файлом» (после сохранения) | Системный chooser и временный текстовый файл через FileProvider. Проверяй на вымышленных данных: ручной экспорт не зашифрован, это прежняя функция. `NoteExporter.kt`, `ShareNote.kt`, `file_paths.xml`. |
| Deep link | `adb shell am start -a android.intent.action.VIEW -d "notes://note/1" edu.androidsec.notes` (подставь существующий id); неверный id/URI обработается как ошибка либо отсутствующая заметка. `MainActivity.kt`, `NoteDeepLink.kt`, `NotesNavHost.kt`. |
| «Клиент заметок» | Установи оба модуля с одинаковой debug-подписью, открой клиент и нажми «Повторить запрос». Видны лишь заголовки обычных активных заметок; секретные не публикуются даже после расшифрования в основном приложении. `TitlesProvider.kt`, `NoteDao.titlesBlocking()`, `TitlesClient.kt`. |

**Ограничение:** цель ЛР4 — шифрование полей в БД и шаблоне, а не полное предотвращение утечки при пользовательском экспорте. Заголовок секретной заметки по заданию виден в списке; ручное копирование/экспорт сохранены. Метка буфера обмена не шифрует текст. Не используй настоящие секреты для демонстрации.

## 7. Автоматические тесты и проверки

На тестовом AVD, из корня проекта на ветке `lab4`. Удобный запуск полной проверки одной командой (сначала сборка обоих APK и unit-тесты, затем тесты устройства; остановка при любой ошибке):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify_lab4.ps1 -Device
```

Без параметра `-Device` выполняется только сборка и unit-тесты. Эквивалентные отдельные команды:

```powershell
.\gradlew.bat :notes:testDebugUnitTest
.\gradlew.bat :notes:connectedDebugAndroidTest
```

В Android Studio можно открыть `notes/src/androidTest/java/edu/androidsec/notes/data/Lab4EncryptionTest.kt` и нажать зелёную стрелку рядом с классом или отдельным `@Test`. Только новые тесты:

```powershell
.\gradlew.bat :notes:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=edu.androidsec.notes.data.Lab4EncryptionTest"
```

| Тест | Что доказывает при прохождении |
|---|---|
| `Lab4EncryptionTest.v2MigrationPreservesOrdinarySecretAndPendingRows()` | Создаёт v2 с обычной, секретной и ожидающей удаления заметкой, открывает v3 через Room; проверяет метаданные, расшифрование, пустые поля, отдельные IV. |
| `Lab4EncryptionTest.failedMigrationRollsBackSchemaAndPlaintext()` | Искусственный сбой после реальной миграции: проверка отката версии, схемы и открытых данных v2; повторное открытие нормальной миграцией. |
| `Lab4EncryptionTest.repositoryEncryptsNewEditsAndBothSecretTransitions()` | Создание, редактирование, обычная ↔ секретная, исключение из поиска, новые IV. |
| `Lab4EncryptionTest.gcmRejectsTamperedCiphertextAndWrongField()` | GCM отклоняет изменённый шифротекст и неподходящее AAD поля. |
| `Lab4EncryptionTest.encryptedPreferencesRoundTripAndReset()` | Чтение/запись шаблона, отсутствие открытых маркеров заголовка/тела в файле, изменение байтов после повторного сохранения, сброс. |
| `NotesMigrationTest.migrationKeepsExistingNotesAndSetsNewDefaults()` | Совместимость с более ранней БД v1 по цепочке 1→2→3. |

Ожидается `BUILD SUCCESSFUL`, тесты без failures. Отчёты обычно находятся в `notes/build/reports/tests/testDebugUnitTest/` и `notes/build/reports/androidTests/connected/` (точный подкаталог зависит от AGP). Тесты работают на временных БД; тест DataStore временно меняет шаблон и пытается восстановить прежнее значение, поэтому используй тестовый AVD.

Дополнительные проверки без Android SDK:

```powershell
python scripts/static_and_sql_checks.py
python scripts/lab4_sql_checks.py
```

Второй скрипт использует условные BLOB, проверяет SQL миграции, откат, сохранность строк, поиск и смену секретности. Он не запускает AndroidKeyStore и Room. Проверки IPC из ЛР2: при настроенных `adb` и `apkanalyzer` запусти `bash scripts/check.sh all` в Git Bash; для ручной проверки см. раздел 6.

## 8. Сводная таблица по требованиям лабораторной №4

### 8.1. Шифрование полей

**1. Шифрование полей. Используйте `AES/GCM/NoPadding` и ключ из `AndroidKeyStore`. Для каждой операции шифрования используйте новый IV. Для заголовка, текста и тегов секретной заметки храните результат шифрования и IV каждого поля.**

| Название файла (ссылка на код) | Что открыть и как работает |
|---|---|
| [FieldCrypto.kt](notes/src/main/java/edu/androidsec/notes/security/FieldCrypto.kt) | `key()` — ключ AES-256 в AndroidKeyStore; `encrypt()` — новый Cipher, IV и AAD; `decrypt()` — проверка тега GCM. |
| [NoteEntity.kt](notes/src/main/java/edu/androidsec/notes/data/db/NoteEntity.kt) | `toEntity()` — три независимых шифрования и пустые открытые поля; `toDomain()` — расшифрование. Шесть `@ColumnInfo` для cipher/IV. |
| [Lab4EncryptionTest.kt](notes/src/androidTest/java/edu/androidsec/notes/data/Lab4EncryptionTest.kt) | `gcmRejectsTamperedCiphertextAndWrongField()` — проверка целостности и AAD. `assertEncrypted()` — проверка полей и IV. |

**Показать:** Создать секретную заметку, проверить длины IV и повторное сохранение (раздел 3.1).

### 8.2. Миграция Room

**2. Миграция Room. Поднимите версию базы и напишите миграцию. При первом запуске после обновления зашифруйте поля всех заметок с признаком «секретная». В той же транзакции очистите их прежние поля с открытым текстом. Сохраните id, даты и признак секретности. Строки обычных заметок оставьте с исходными значениями. Напишите тест миграции с обычной и секретной заметками.**

| Название файла (ссылка на код) | Что открыть и как работает |
|---|---|
| [NotesDatabase.kt](notes/src/main/java/edu/androidsec/notes/data/db/NotesDatabase.kt) | `version = 3`, `MIGRATION_2_3.migrate()` — ALTER TABLE, выборка секретных строк, три encrypt, один UPDATE. Room выполняет upgrade транзакционно. `create()` регистрирует обе миграции. |
| [NoteEntity.kt](notes/src/main/java/edu/androidsec/notes/data/db/NoteEntity.kt) | Шесть nullable BLOB: `title_cipher/title_iv`, `body_cipher/body_iv`, `tags_cipher/tags_iv`. Обычные строки сохраняют NULL. |
| [AppContainer.kt](notes/src/main/java/edu/androidsec/notes/di/AppContainer.kt) | `database` и `notesRepository` — открытие Room и передача DAO репозиторию. |
| [build.gradle.kts](notes/build.gradle.kts) | `versionCode = 2`, прежний `applicationId`, `room.schemaLocation` — экспорт схем. |
| [2.json](notes/schemas/edu.androidsec.notes.data.db.NotesDatabase/2.json) | Сохранённая схема Room v2. Схема 3.json генерируется KSP после сборки. |
| [Lab4EncryptionTest.kt](notes/src/androidTest/java/edu/androidsec/notes/data/Lab4EncryptionTest.kt) | `v2MigrationPreservesOrdinarySecretAndPendingRows()` — обычная, секретная и ожидающая удаления записи; сравнение метаданных и текста. `failedMigrationRollsBackSchemaAndPlaintext()` — откат при сбое и повторное успешное открытие. |
| [NotesMigrationTest.kt](notes/src/androidTest/java/edu/androidsec/notes/data/NotesMigrationTest.kt) | `migrationKeepsExistingNotesAndSetsNewDefaults()` — цепочка 1 → 2 → 3. |
| [lab4_sql_checks.py](scripts/lab4_sql_checks.py) | SQL миграции, откат, сохранность записей; BLOB условные, не проверяют AndroidKeyStore. |

**Показать:** Установить ЛР3, создать записи, обновить APK и сравнить SQL до и после (раздел 2).

### 8.3. Чтение и сохранение

**3. Чтение и сохранение. Шифруйте поля при создании и редактировании секретной заметки, а также когда обычную заметку отмечают как секретную. В списке внутри приложения по-прежнему показывайте заголовок и значок секретной заметки. Поиск и сортировка обычных заметок работают по правилам, а секретные заметки можете исключить из поиска.**

| Название файла (ссылка на код) | Что открыть и как работает |
|---|---|
| [NotesRepository.kt](notes/src/main/java/edu/androidsec/notes/data/NotesRepository.kt) | `save()` → валидация → `toEntity()` → insert/update; `get()` / `observeAll()` → `toDomain()`; `search()` выбирает сортировку. |
| [NoteEntity.kt](notes/src/main/java/edu/androidsec/notes/data/db/NoteEntity.kt) | `toEntity()` проверяет `isSecret`; обычные поля открытые, секретные зашифрованы. `toDomain()` возвращает читаемые поля. |
| [NoteDao.kt](notes/src/main/java/edu/androidsec/notes/data/db/NoteDao.kt) | `updateActive()` — атомарная запись флага и полей; `searchByTitle()` / `searchNewest()` / `searchOldest()` — фильтр `is_secret=0` и ORDER BY. |
| [Note.kt](notes/src/main/java/edu/androidsec/notes/domain/Note.kt) | `isSecret`, `isNew` — флаг секретности и новая запись. |
| [NoteViewModel.kt](notes/src/main/java/edu/androidsec/notes/ui/note/NoteViewModel.kt) | `load()`, `onSecretChange()`, `save()` — черновик, изменение флага и сохранение. Ошибка чтения блокирует редактирование и сохранение существующей записи. Черновики в памяти, не SavedState. |
| [NoteScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/note/NoteScreen.kt) | `NoteContent()` — поля, Switch, кнопка «Сохранить». Шифрование запускается при сохранении. |
| [NotesListViewModel.kt](notes/src/main/java/edu/androidsec/notes/ui/list/NotesListViewModel.kt) | `notes` получает `repository.observeAll()`. |
| [NotesListScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/list/NotesListScreen.kt) | `NoteRow()` — заголовок, замок, скрытие тела секретной заметки. |
| [SearchScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/search/SearchScreen.kt) | Поле поиска и меню сортировки. |
| [SearchViewModel.kt](notes/src/main/java/edu/androidsec/notes/ui/search/SearchViewModel.kt) | Запрос и `NoteSort.TITLE/NEWEST/OLDEST` передаются репозиторию. |
| [Lab4EncryptionTest.kt](notes/src/androidTest/java/edu/androidsec/notes/data/Lab4EncryptionTest.kt) | `repositoryEncryptsNewEditsAndBothSecretTransitions()` — создание, редактирование, обе смены секретности, IV и поиск. |

**Показать:** Включить и снять секретность, сравнить БД, проверить лупу и сортировки (раздел 3).

### 8.4. Фичи предыдущих лаб

**4. Фичи предыдущих лаб. Все должны работать так же.**

| Название файла (ссылка на код) | Что открыть и как работает |
|---|---|
| [NoteValidator.kt](notes/src/main/java/edu/androidsec/notes/domain/NoteValidator.kt) | `validate()`, `titleError()`, `bodyError()`, `tagsError()` — ограничения ввода. |
| [NoteScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/note/NoteScreen.kt) | `DisposableEffect` с FLAG_SECURE; `copySensitive()` — чувствительная метка буфера. |
| [NotesRepository.kt](notes/src/main/java/edu/androidsec/notes/data/NotesRepository.kt) | `requestDelete()` / `undoDelete()` — отложенное удаление и отмена. |
| [NoteDao.kt](notes/src/main/java/edu/androidsec/notes/data/db/NoteDao.kt) | `markForDeletion()`, `undoDeletion()`, `finalizeDeletion()` — SQL удаления и Undo. |
| [NotesListViewModel.kt](notes/src/main/java/edu/androidsec/notes/ui/list/NotesListViewModel.kt) | `delete()` — запрос удаления из списка. |
| [PendingDeletionNotice.kt](notes/src/main/java/edu/androidsec/notes/ui/list/PendingDeletionNotice.kt) | Snackbar «Отменить». |
| [TitlesProvider.kt](notes/src/main/java/edu/androidsec/notes/provider/TitlesProvider.kt) | `query()` — публичные заголовки через `titlesBlocking()`; секретные не выдаются. |
| [TitlesClient.kt](client/src/main/java/edu/androidsec/notes/client/TitlesClient.kt) | `queryTitles()` / `diagnostics()` — клиентский запрос и диагностика. |
| [AndroidManifest.xml](notes/src/main/AndroidManifest.xml) | `exported`, signature permission, FileProvider — прежние ограничения IPC. |
| [PhotoPicker.kt](notes/src/main/java/edu/androidsec/notes/photo/PhotoPicker.kt) | Системный выбор фотографии. |
| [PhotoStore.kt](notes/src/main/java/edu/androidsec/notes/photo/PhotoStore.kt) | Приватное хранилище фото (сами фото не шифруются). |
| [NoteViewModel.kt](notes/src/main/java/edu/androidsec/notes/ui/note/NoteViewModel.kt) | `onPhotoPicked()` / `removePhoto()` — прикрепление и удаление фото. |
| [ReminderScheduler.kt](notes/src/main/java/edu/androidsec/notes/reminder/ReminderScheduler.kt) | Напоминания; секретный заголовок не попадает в уведомление. |
| [ReminderPermission.kt](notes/src/main/java/edu/androidsec/notes/reminder/ReminderPermission.kt) | Разрешение на уведомления. |
| [ReminderActionReceiver.kt](notes/src/main/java/edu/androidsec/notes/reminder/ReminderActionReceiver.kt) | Действие «Готово» в уведомлении. |
| [NoteExporter.kt](notes/src/main/java/edu/androidsec/notes/share/NoteExporter.kt) | `export()` — прежний текстовый экспорт заметки; вручную экспортируемый файл не шифруется. |
| [ShareNote.kt](notes/src/main/java/edu/androidsec/notes/share/ShareNote.kt) | `shareNoteAsFile()` — отправка через FileProvider. |
| [file_paths.xml](notes/src/main/res/xml/file_paths.xml) | Доступ FileProvider только к cache/exports. |
| [NoteDeepLink.kt](notes/src/main/java/edu/androidsec/notes/deeplink/NoteDeepLink.kt) | Разбор и проверка URI. |
| [MainActivity.kt](notes/src/main/java/edu/androidsec/notes/MainActivity.kt) | Обработка входящих интентов и deep link. |
| [NotesNavHost.kt](notes/src/main/java/edu/androidsec/notes/ui/navigation/NotesNavHost.kt) | Переход в редактор по проверенному id. |
| [NoteDaoSecurityTest.kt](notes/src/androidTest/java/edu/androidsec/notes/data/NoteDaoSecurityTest.kt) | Проверки поиска, валидации, публичных заголовков, удаления и Undo. |
| [NotesMigrationTest.kt](notes/src/androidTest/java/edu/androidsec/notes/data/NotesMigrationTest.kt) | Совместимость старой миграции. |

**Показать:** Проверить действия по разделу 6; тесты — раздел 7.

### 8.5. Шаблон заметки в DataStore

**5. Шаблон заметки в DataStore. Добавьте в настройки приложения возможность настроить личный шаблон для новой секретной заметки. Храните шаблон в `Preferences DataStore` в зашифрованном виде.**

| Название файла (ссылка на код) | Что открыть и как работает |
|---|---|
| [SettingsScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/settings/SettingsScreen.kt) | `SettingsScreen()` — три поля, загрузка, сохранение, сброс, FLAG_SECURE. |
| [SecretTemplateStore.kt](notes/src/main/java/edu/androidsec/notes/data/settings/SecretTemplateStore.kt) | `preferencesDataStore`, `cipherKey()` / `ivKey()`; `save()` шифрует поля, `load()` расшифровывает, `reset()` очищает. |
| [FieldCrypto.kt](notes/src/main/java/edu/androidsec/notes/security/FieldCrypto.kt) | Три вызова AES-GCM с AAD `template.*`; Base64 в DataStore — только кодировка. |
| [AppContainer.kt](notes/src/main/java/edu/androidsec/notes/di/AppContainer.kt) | `secretTemplateStore by lazy` — единое хранилище шаблона. |
| [build.gradle.kts](notes/build.gradle.kts) | Зависимость `datastore-preferences:1.1.7`. |
| [NotesListScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/list/NotesListScreen.kt) | `onSettings` — шестерёнка; `onNewSecret` — замок. |
| [Routes.kt](notes/src/main/java/edu/androidsec/notes/ui/navigation/Routes.kt) | `SettingsRoute`, `NoteRoute(id, newSecret)` — маршруты. |
| [NotesNavHost.kt](notes/src/main/java/edu/androidsec/notes/ui/navigation/NotesNavHost.kt) | `NoteRoute(0L, true)` открывает новый секретный черновик. |
| [NoteViewModel.kt](notes/src/main/java/edu/androidsec/notes/ui/note/NoteViewModel.kt) | `load()` для нового секретного черновика вызывает `templateStore.load()`. |
| [NoteScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/note/NoteScreen.kt) | Заполнение полей из состояния ViewModel. |
| [NoteValidator.kt](notes/src/main/java/edu/androidsec/notes/domain/NoteValidator.kt) | Общие ограничения ввода заметок и шаблона. |
| [Lab4EncryptionTest.kt](notes/src/androidTest/java/edu/androidsec/notes/data/Lab4EncryptionTest.kt) | `encryptedPreferencesRoundTripAndReset()` — запись, чтение, отсутствие маркеров и сброс. |

**Показать:** Шестерёнка → шаблон → сохранить → замок. Проверить файл `secret_template.preferences_pb` (раздел 4).

### 8.6. Резервное копирование

**6. Резервное копирование. Исключите файлы с секретными заметками и файлы с зашифрованным шаблоном из облачного резервного копирования.**

| Название файла (ссылка на код) | Что открыть и как работает |
|---|---|
| [AndroidManifest.xml](notes/src/main/AndroidManifest.xml) | `allowBackup=false`, `fullBackupContent`, `dataExtractionRules` — отключение/подключение правил. |
| [backup_rules.xml](notes/src/main/res/xml/backup_rules.xml) | `full-backup-content` — исключения notes.db, WAL, SHM, journal, datastore, photos и дополнительных preferences. |
| [data_extraction_rules.xml](notes/src/main/res/xml/data_extraction_rules.xml) | `cloud-backup` и `device-transfer` — те же исключения для Android 12+. |

**Показать:** Открыть три файла и Merged Manifest (раздел 5). Исключается вся БД; проверяется конфигурация, не облачный сервис.

## 9. Критерии оценивания из текста задания

Основные шесть требований о заметках остаются без изменений. Для несовпадающей таблицы оценивания добавлен отдельный экран «Товары» и отдельное хранилище настроек EncryptedSharedPreferences. Шаблон заметки по-прежнему находится в Preferences DataStore. В исходном тексте не перечислены требуемые флаги, поля товара и формат файла, поэтому для дополнительного экрана приняты два флага (разрешить импорт/экспорт), поля «Название»/«Описание», один товар в JSON версии 1. Это выбранная реализация, а не подтверждённая преподавателем спецификация.

| Критерий | Файл, реализация и что показать |
|---|---|
| **Реализована форма управления настройками приложения** | [SettingsScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/settings/SettingsScreen.kt), [ProductsScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/products/ProductsScreen.kt) |
| | **Реализация:** Шаблон заметки — три поля, сохранить/сбросить. `ProductsScreen()` — два Switch. **Показать:** шестерёнка → «Товары и настройки импорта/экспорта». |
| **Настройки хранятся в EncryptedSharedPreferences** | [ProductSettingsStore.kt](notes/src/main/java/edu/androidsec/notes/products/ProductSettingsStore.kt) |
| | **Реализация:** `prefs`, `MasterKey`, `EncryptedSharedPreferences.create()`, `load()` и `save()`. **Показать:** `shared_prefs/product_settings.xml`, перезапуск приложения. Шаблон заметки остаётся в DataStore. |
| **В настройках реализованы все требуемые значения** | [ProductSettingsStore.kt](notes/src/main/java/edu/androidsec/notes/products/ProductSettingsStore.kt), [ProductsScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/products/ProductsScreen.kt), [SecretTemplateStore.kt](notes/src/main/java/edu/androidsec/notes/data/settings/SecretTemplateStore.kt) |
| | **Реализация:** `ProductSettings`: `allowImport`, `allowExport` (выбранные флаги). В DataStore — заголовок, текст, теги. **Показать:** изменение двух переключателей и шаблона. |
| **Реализована требуемая логика для флагов** | [ProductsScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/products/ProductsScreen.kt), [ProductRepository.kt](notes/src/main/java/edu/androidsec/notes/products/ProductRepository.kt), [NoteEntity.kt](notes/src/main/java/edu/androidsec/notes/data/db/NoteEntity.kt) |
| | **Реализация:** Switch меняют сохранённые флаги; `importFile()` и `exportFile()` проверяют разрешения независимо от UI. `toEntity()` реализует секретность заметки. **Показать:** отключить импорт/экспорт — соответствующая кнопка недоступна. |
| **В модели товара добавлено поле с источником данных, проставляется корректно** | [Product.kt](notes/src/main/java/edu/androidsec/notes/products/Product.kt), [ProductRepository.kt](notes/src/main/java/edu/androidsec/notes/products/ProductRepository.kt) |
| | **Реализация:** `Product.source`, `sourceFile`, `ProductSource.MANUAL/FILE`. `create()` ставит MANUAL, `importFile()` — FILE и имя выбранного файла. **Показать:** сравнить ручной и импортированный товар. |
| **В окне просмотра данных о товаре добавлена кнопка «Сохранить в файл» работающая корректно** | [ProductsScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/products/ProductsScreen.kt), [ProductRepository.kt](notes/src/main/java/edu/androidsec/notes/products/ProductRepository.kt), [ProductFileCodec.kt](notes/src/main/java/edu/androidsec/notes/products/ProductFileCodec.kt) |
| | **Реализация:** `CreateDocument`, кнопка «Сохранить в файл», `exportFile()` → `write()` → `encode()`. **Показать:** сохранить товар, открыть выбранный JSON. |
| **Реализована возможность загрузить данные из файла в соответствии с указанной в задании логикой** | [ProductsScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/products/ProductsScreen.kt), [ProductRepository.kt](notes/src/main/java/edu/androidsec/notes/products/ProductRepository.kt), [ProductFileCodec.kt](notes/src/main/java/edu/androidsec/notes/products/ProductFileCodec.kt) |
| | **Реализация:** `OpenDocument` → `importFile()` → `read()` / `decode()`. Проверка версии, типа данных, размера и полей; импорт создаёт новую запись. **Показать:** загрузить экспортированный JSON и неверный файл. Исходный формат в задании не указан. |
| **В окне просмотра данных отображается информация об источнике файла** | [ProductsScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/products/ProductsScreen.kt), [ProductFileCodec.kt](notes/src/main/java/edu/androidsec/notes/products/ProductFileCodec.kt), [Product.kt](notes/src/main/java/edu/androidsec/notes/products/Product.kt) |
| | **Реализация:** `Text` для источника и имени исходного файла; `displayName()` читает имя из метаданных URI. **Показать:** открыть импортированный товар — «Источник: файл» и имя файла. |
| **Значение поля источника данных нельзя изменить** | [Product.kt](notes/src/main/java/edu/androidsec/notes/products/Product.kt), [ProductRepository.kt](notes/src/main/java/edu/androidsec/notes/products/ProductRepository.kt), [ProductsScreen.kt](notes/src/main/java/edu/androidsec/notes/ui/products/ProductsScreen.kt) |
| | **Реализация:** `val source`, `val sourceFile`; `ProductInput` не содержит источник; `update()` меняет только имя и описание; UI — Text, не поле ввода. **Показать:** отредактировать импортированный товар, источник не изменится. |

### 9.1. Как продемонстрировать товары и флаги

1. Открой приложение «Заметки» → шестерёнка → «Товары и настройки импорта/экспорта».
2. Оставь оба переключателя включёнными. Нажми «Новый товар», введи название `Тестовый товар` и описание `Проверка импорта`, нажми «Сохранить товар». Источник — «ручной ввод».
3. Нажми «Сохранить в файл», выбери каталог и имя `product.json`. Экспортируется сохранённая версия товара. В JSON нет внутреннего id и поля источника.
4. Нажми «Загрузить из файла», выбери сохранённый JSON. Появится новая запись с источником «файл» и именем документа. Измени название, сохрани — источник не меняется.
5. Выключи разрешение импорта и экспорта. Кнопки станут недоступны; репозиторий также проверяет настройки. Закрой приложение, открой снова: флаги сохраняются. Включи их обратно для дальнейшей проверки.
6. Для отрицательного теста импортируй текстовый файл с неправильным JSON. Ожидается сообщение об ошибке, новая запись не создаётся.

Формат обмена (готовый пример: [product-example.json](docs/product-example.json); можно сохранить как UTF-8 `product.json` и импортировать):

```json
{
  "version": 1,
  "name": "Тестовый товар",
  "description": "Проверка импорта"
}
```

Импорт ограничен 64 КБ; название 1–100 символов, описание до 2000. Источник определяется самим приложением, не берётся из содержимого файла. Имя документа предоставляется файловым провайдером Android, это информационная метка, а не доказательство подлинности файла. Каталог сохраняется отдельно в приватном `shared_prefs/products_catalog.xml` (не зашифрован; не содержит заметок). Настройки флагов — в зашифрованном `shared_prefs/product_settings.xml`. Оба файла исключены из резервного копирования. Пользовательский экспорт JSON остаётся открытым текстом.

### 9.2. Тесты дополнительных критериев

| Файл | Что проверить |
|---|---|
| [ProductInputTest.kt](notes/src/test/java/edu/androidsec/notes/products/ProductInputTest.kt) | `validatesAndTrimsEditableFields()` — ограничения названия и описания. |
| [ProductCriteriaTest.kt](notes/src/androidTest/java/edu/androidsec/notes/products/ProductCriteriaTest.kt) | `encryptedFlagsRoundTrip()` — сохранение флагов и отсутствие открытых имён ключей; `importExportAndImmutableSource()` — импорт/экспорт, происхождение, редактирование, запреты и неверный файл. |

```powershell
.\gradlew.bat :notes:testDebugUnitTest
.\gradlew.bat :notes:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=edu.androidsec.notes.products.ProductCriteriaTest"
```

Используется `androidx.security:security-crypto:1.1.0` для буквального критерия EncryptedSharedPreferences. Этот API помечен deprecated в AndroidX 1.1.0 ([документация Android](https://developer.android.com/reference/kotlin/androidx/security/crypto/EncryptedSharedPreferences)); для шаблона выбран требуемый DataStore, а не этот устаревший API. Полное соответствие нераскрытым правилам флагов и формату импорта нельзя подтвердить без исходной спецификации. Сборка и тесты на Android ещё не выполнены в данной среде.

## 10. Краткое объяснение для защиты

- **Что такое AES/GCM?** AES — симметричный шифр; GCM добавляет аутентификацию. В коде `AES/GCM/NoPadding`, 256-битный ключ, 128-битный тег, IV 12 байт. `doFinal` при расшифровании проверяет целостность.
- **Где ключ?** `AndroidKeyStore`, alias `notes_lab4_aes_v1`. Ключ не записывается в Room или DataStore, при чтении отсутствующий ключ не заменяется новым.
- **Зачем три IV?** Три независимые операции шифрования. Каждый вызов `encrypt()` создаёт новый Cipher и получает IV от провайдера. Повторно использовать IV с тем же ключом в GCM нельзя.
- **Что такое AAD?** Дополнительные аутентифицируемые данные: имя поля `note.title`, `note.body`, `note.tags` или `template.*`. Подмена поля приводит к ошибке проверки тега. AAD не привязано к id записи в этом проекте.
- **Почему миграция не теряет данные?** Room выполняет upgrade транзакционно. Добавляются nullable BLOB, секретная запись шифруется, одним UPDATE заменяются три открытые строки и заполняются шесть BLOB; id и остальные метаданные не обновляются. При исключении транзакция должна откатиться. Обычные строки не выбираются для обновления. Проверка — тест и сравнение SQL до/после.
- **Почему секретная запись видна в UI?** База хранит BLOB, репозиторий преобразует Entity в доменную `Note` и расшифровывает поля в памяти. Список показывает заголовок и замок, не тело; поиск исключает секретные.
- **Почему два хранилища настроек?** Основной текст ЛР4 требует Preferences DataStore для шаблона заметки: шифрование делает FieldCrypto, Base64 хранит байты в строковых ключах. Для дополнительного критерия флаги каталога товаров хранятся отдельно в EncryptedSharedPreferences.
- **Зачем исключать резервную копию?** В ней не должны оказаться секретная БД и шаблон; они без ключа устройства не расшифруются. Общая БД исключается целиком.

## 11. Повторная демонстрация и результаты проверки

`git switch main` возвращает исходники ЛР3, `git switch lab4` — исходники ЛР4. Git не меняет БД на эмуляторе. Обратная миграция 3→2 не реализована. Для нового показа выбери новый AVD либо, **только если данные тестовые и больше не нужны**, удали приложение `adb uninstall edu.androidsec.notes` (это уничтожит записи и ключ приложения), установи ЛР3 и повтори раздел 2.

В этой версии добавлен отдельный каталог товаров, зашифрованные настройки его флагов и тесты, переработаны таблицы README. Схема Room v3, миграции и логика шифрования заметок не изменены. Успешно выполнены `static_and_sql_checks.py` и `lab4_sql_checks.py`; отдельно Kotlin/JVM smoke-тест модели `Product` и валидации прошёл. Это не сборка Android и не запуск новых инструментальных тестов. Сборка APK, генерация схемы 3.json и инструментальные тесты не подтверждены — в среде подготовки нет Android SDK/эмулятора. Проверить их нужно на компьютере перед защитой. Остаточные страницы SQLite/WAL, облачные копии, ручной экспорт, снимки главного списка и фото не покрываются шифрованием трёх полей. Несохранённые черновики переживают поворот экрана через ViewModel, но теряются при уничтожении процесса. Приложение не вводит дополнительную аутентификацию при открытии секретной заметки.


### 11.1. Повторный аудит присланного проекта

Последний присланный архив уже содержит ЛР4 (несмотря на название `mobile-security-lab3.zip`). Используй его исправленную версию только в ветке `lab4`; в `main` должна оставаться настоящая ЛР3 с Room v2. В ходе аудита исправлены необработанные ошибки чтения БД и расшифрования: список показывает ошибку и кнопку повтора, редактор не разрешает затереть запись после неуспешной загрузки, поиск и напоминания обрабатывают сбои, обработчик отложенных удалений повторяет чтение после временного сбоя. Усилена SQL-проверка реального SELECT миграции и всех трёх запросов поиска. Добавлен тест отката Room. Схема, идентификатор приложения, ключевой alias и алгоритм не менялись.

Отдельно проверены фактические Kotlin-классы FieldCrypto и NoteEntity на обычной JVM с тестовой заменой AndroidKeyStore и аннотаций Room: 30 операций шифрования/расшифрования (включая пустую строку, Unicode и длинный текст), независимые IV, проверка AAD, повреждённых шифротекстов, переходы между режимами и отказ чтения без ключа. Это НЕ проверка AndroidKeyStore, Room или Android UI.

Точная причина, по которой сборка здесь не выполнена: Gradle Wrapper не смог разрешить DNS-имя `services.gradle.org` при скачивании Gradle 8.13 (`UnknownHostException`); Android SDK и эмулятор отсутствуют. Итоговый запуск и инструментальные тесты необходимо подтвердить на Android Studio. См. [отчёт аудита](docs/VERIFICATION_LAB4.md).
