# ULTRAMOD_JOURNAL

## 2026-12-19 — Подготовка полного индекса APK TikTok 48.2.3

### Запрос
Пользователь поручил выполнить максимально полный разбор APK, включая карту ресурсов и другие структуры, чтобы дальнейший поиск по конкретным функциям занимал минуты, а не часы/дни. Попросил фиксировать важные моменты в журнале.

### Контрольная версия
- TikTok 48.2.3
- Package: com.zhiliaoapp.musically
- SHA-256 контрольного APK: cd28260148eb0aeba1a6fdc98f5274101932f3e3e934bf138545f4d2556e254d
- Эта контрольная сумма ранее зафиксирована в ходе работы над сборками #159/#174.

### Что сделано в этом коммите
- Создана изолированная ветка research/apk-index-48.2.3 от main. Рабочие ветки и сборки не менялись.
- Добавлен tools/apk_research/analyze_apk.py:
  - проверка SHA-256 входного APK;
  - инвентаризация ZIP-содержимого APK, DEX и native .so;
  - декомпиляция через JADX;
  - декодирование через Apktool (Smali, Manifest, resources);
  - каталоги ресурсов и values XML;
  - карта AndroidManifest: компоненты, intent filters, permissions и атрибуты application;
  - SQLite FTS5 полнотекстовый индекс исходников, Smali, XML и других текстовых файлов;
  - CSV/JSON-отчёты и логи;
  - отдельный режим поиска по готовой базе.
- Добавлен документ docs/APK_RESEARCH_INDEX.md с установкой, запуском, примерами запросов и ограничениями.
- Добавлен PowerShell-скрипт tools/apk_research/run_analysis.ps1 с проверкой инструментов и SHA-256.

### Важное ограничение текущего этапа
Сам бинарный APK 48.2.3 отсутствует среди доступных вложений/файлов в этой сессии. Поэтому реальная декомпиляция и создание search.sqlite3 ещё НЕ выполнены. Не заявлять, что индекс уже построен. Следующий необходимый вход — сам APK с указанной SHA-256 (либо подтверждённый локальный файл пользователя).

### Следующий этап после получения APK
1. Запустить полный разбор и проверить логи JADX/Apktool.
2. Проверить полноту multidex, manifest, ресурсов, Smali и native libs.
3. Создать тематические карты: Feed/LIVE/ads; UI controls; themes/resources; region/SIM; blacklist/keywords/hashtags; startup/splash/logo.
4. Сопоставить найденные точки внедрения с исходниками ReVanced patches и собственными патчами UltraMod.
5. Сохранить сводку и индекс вне Git; в репозитории хранить только инструменты и документацию.

### Принцип безопасности проекта
Не менять main, стабильные ветки и рабочие сборки ради исследования. Не переносить патчи по одному совпадению имени: проверять цепочку вызовов и версию метода.


## 2026-12-19 — Автоматизация скачивания оригинального APK и запуска индекса

### Установлено по контрольной сборке #159
- Проверены GitHub Actions logs для Run ID `49288126480`.
- Подтверждено, что исходный TikTok 48.2.3 автоматически скачивался во время workflow из APKPure как standalone APK.
- В логе зафиксировано имя `com.zhiliaoapp.musically-48.2.3.apk`, размер около 470 MiB и SHA-256 `cd28260148eb0aeba1a6fdc98f5274101932f3e3e934bf138545f4d2556e254d`.
- Сам оригинал отдельным Actions artifact не сохранялся; в артефактах есть пропатченный APK и диагностические отчёты. Поэтому скачивать APK вручную или коммитить бинарник в Git не требуется.

### Что добавлено
- Добавлен ручной workflow `.github/workflows/apk-research-index.yml` в ветке `research/apk-index-48.2.3`.
- Workflow повторяет APKPure standalone APK resolution/download, требует точную версию, проверяет ZIP и SHA-256, затем запускает JADX, Apktool и построение SQLite FTS5 индекса.
- Для 48.2.3 включена строгая проверка контрольного SHA-256; при несовпадении анализ прекращается.
- Полный результат загружается как Actions artifact `tiktok-48.2.3-full-research-index` на 30 дней. Исходный APK в артефакт не включается.
- Обновлена инструкция запуска через GitHub Actions.

### Границы изменений и статус
- Изменена только исследовательская ветка `research/apk-index-48.2.3`.
- Main, стабильные ветки и сборочные workflow не изменялись.
- Workflow создан, но ещё не запускался. Фактическое скачивание, декомпиляция и создание SQLite индекса пока не подтверждены. После первого запуска проверить логи, SHA-256, число DEX/ресурсов, SQLite integrity_check и состав артефакта.


### Примечание по запуску
GitHub принимает ручной `workflow_dispatch` только для workflow, присутствующего в default branch. Поэтому добавлен небольшой launcher-файл с тем же именем в `main`. Он не содержит анализирующего кода и жёстко checkout-ит `research/apk-index-48.2.3`; скрипт, документация и исследовательские изменения остаются в отдельной ветке. Сборочные workflow и стабильные ветки не менялись. Первоначальный push-trigger на исследовательской ветке оставлен для автоматического запуска при последующих обновлениях ветки.


## 2026-12-19 — Исправление первого запуска APK research workflow

### Run #1 — ID 50417208079
- Запуск завершился ошибкой на шаге `Install analysis tools`; шаги скачивания APK и анализа были пропущены.
- Точная причина из job log: `jadx: command not found` (exit code 127).
- JADX был успешно скачан и распакован. Каталог добавили только в `GITHUB_PATH`, который применяется к следующим шагам, но проверка `jadx --version` выполнялась в том же shell-шаге. Исправлено немедленным `export PATH=...`.

### Дополнительно исправлено до повторного анализа
- Push-trigger не передаёт `inputs.version`; без fallback после установки инструментов скрипт скачивания получил бы пустую версию. Добавлен fallback на 48.2.3 через `inputs.version || '48.2.3'`.
- Устранены оставшиеся пути, которые при push-trigger использовали пустой `inputs.version`, в проверке SQLite и загрузке артефакта.
- Те же исправления синхронизированы в launcher workflow на `main`, чтобы ручной запуск и автоматический запуск использовали одинаковую конфигурацию.

### Граница изменений и текущий статус
- Изменены только `.github/workflows/apk-research-index.yml` в `main` и `research/apk-index-48.2.3`, плюс этот журнал в исследовательской ветке.
- Код патчей, сборочные workflow, стабильные ветки и APK не изменялись.
- Повторный запуск создан автоматически новым push в исследовательскую ветку. Полный анализ пока НЕ подтверждён: сначала дождаться, чтобы прошли установка JADX/Apktool, скачивание оригинала с контрольным SHA-256, декомпиляция и проверка SQLite.


## 2026-12-19 — Run #3: JADX завершился с кодом 3

- Run ID `50417746713` прошёл установку JADX/Apktool и успешно скачал оригинальный standalone APK 48.2.3.
- ZIP integrity check пройден; SHA-256 совпал с контрольным значением `cd28260148eb0aeba1a6fdc98f5274101932f3e3e934bf138545f4d2556e254d`.
- Сбой произошёл на этапе JADX: команда `jadx --deobf --show-bad-code` завершилась с exit code 3. Это не ошибка скачивания, не нехватка диска (на runner было около 86 GiB свободно) и не несовпадение APK.
- Внутренний файл `logs_jadx.txt` не попал в артефакты неудачного запуска, поэтому конкретные предупреждения/ошибки декомпилятора пока не видны. Не делать вывод, что JADX полностью не смог обработать APK.
- В workflow добавлены диагностический artifact с логами JADX/Apktool (если файлы созданы) и вывод последних 250 строк логов непосредственно в job log при ошибке.
- Исправления внесены только в workflow исследовательской ветки и его launcher на main. Код патчей и стабильные ветки не менялись.
- Следующий шаг: получить полный JADX log на повторном запуске, определить причину exit code 3 и только затем решать, продолжать ли с частичной декомпиляцией или менять параметры JADX. Не маскировать exit code 3 без проверки полноты результата.


## 2026-12-19 — JADX partial-decompilation handling

- Run #7 (`50423085776`) was cancelled before job creation: GitHub reports `conclusion=cancelled` and the jobs endpoint returns `total_count=0`. No APK analysis step ran in that attempt.
- Updated `tools/apk_research/analyze_apk.py`: JADX's non-zero exit code is now recorded rather than immediately aborting, because JADX can produce useful partial Java output while reporting decompilation errors. The pipeline still fails if no Java/Kotlin source files were produced. The summary records `jadx_exit_code`, `jadx_source_files`, and `jadx_partial_decompilation`.
- This is not treated as a successful complete decompilation automatically; the final summary and logs must be inspected. Apktool decoding, SQLite integrity, manifest/resource inventory, and SHA-256 checks remain mandatory.
- Fix commit: `1a2532250de10cb6275764d70842ea0341860f65`.


## 2026-12-19 — Full APK research index run #9 completed

- GitHub Actions run: `50433799278` — **SUCCESS**.
- Job `analyze` completed successfully. All steps passed: tool installation, exact APK download, JADX/Apktool/index generation, diagnostics upload, full index upload.
- Run duration from GitHub timestamps: 02:48:15–03:49:50 UTC (about 1 hour 2 minutes).
- Full index artifact: `tiktok-48.2.3-full-research-index`, artifact ID `17290490062`, size 3,384,099,755 bytes; retained until 2027-01-18.
- Diagnostics artifact: `tiktok-48.2.3-analysis-diagnostics`, artifact ID `17288567132`.
- The workflow only uploads the full index after the SQLite `PRAGMA integrity_check` returns `ok` and after summary assertions confirm the expected SHA-256, DEX inventory, and decoded resources. The successful final upload step therefore confirms those workflow gates passed.
- JADX may have reported a non-zero code while producing partial source output; its exact code and source-file count are recorded in `analysis_summary.json` and should be checked before treating Java decompilation as complete.
- No APK file was uploaded into the artifact; the artifact contains the research index and reports.


## 2026-12-19 — JADX memory fix: per-DEX decompilation

- Inspected diagnostic artifact from run #9 (17288567132). Confirmed exact failure: java.lang.OutOfMemoryError: Java heap space at 82,206 / 285,680 processed items (about 28%). Apktool completed its decode and baksmaling pass across the DEX set.
- Reworked JADX stage to extract and decompile each DEX independently instead of loading the entire 60-DEX APK into one JADX process. Each invocation uses two worker threads, disables JADX resource processing (resources are already handled by Apktool), and caps Java heap at 5 GiB.
- Added per-DEX logs and jadx_dex_results.json with exit code and source-file count for every DEX. The overall summary reports total Java/Kotlin files, failed DEX count, and partial status.
- Only the isolated research branch is changed. No UltraMod patch source, build workflow, stable branch, or APK was changed.
- New run must complete and per-DEX results must be inspected; do not call decompilation complete unless all DEX entries have successful results.


## 2026-12-19 — Repair failed retry attempts #12 and #13

- Reviewed complete GitHub Actions job logs for runs #12 (50486446186) and #13 (50486522236).
- #12 failed after the DEX-by-DEX JADX stage because the summary still referenced removed variable `jadx_exit_code`. Removed the stale field and now reports `jadx_failed_dex_count` plus the per-DEX result list.
- #13 failed before analysis: the installer queried GitHub's unauthenticated releases API and received HTTP 403 rate-limit exceeded. Replaced API discovery with a pinned official JADX release ZIP URL (v1.5.7), avoiding the API call.
- Updated failure diagnostics to print all per-DEX JADX logs instead of the obsolete single-file log name.
- These are research-only workflow/script changes. No UltraMod patch or stable/build branch changed.
- Validation required: new Actions run must pass install, download and APK SHA check; then inspect all per-DEX results and confirm the SQLite integrity gate before considering the index complete.


## 2026-12-19 — Run #14: analysis passed, monolithic artifact upload failed

- Run #14 (50491154287) completed tool installation, exact APK download and SHA-256 verification, per-DEX JADX/Apktool analysis, and SQLite integrity checks successfully.
- Failure was isolated to the final full research index upload step. The analysis itself was not the failing stage.
- Replaced the one large artifact with upload-safe parts: four size-balanced JADX archives, one Apktool decoded tree archive, and one search-index/reports archive. Each is uploaded as a separate Actions artifact with compression disabled for already packaged TAR files.
- The four JADX groups are balanced by actual folder size, rather than assuming each DEX has equal output size.
- The change is limited to the research branch workflow and this journal. UltraMod build branches and patch sources remain untouched.
- Next validation: verify all six research artifacts upload, then inspect jadx_dex_results.json, analysis_summary.json, and SQLite integrity before declaring the research index ready.
