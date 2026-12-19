# Полный разбор APK и поисковая база UltraMod

## Цель
Один раз декомпилировать конкретный APK TikTok, сохранить результаты отдельно от исходников мода и создать локальную полнотекстовую базу для последующих исследований. Сам APK, декомпилированный код и SQLite-база НЕ коммитятся в Git.

Контрольная версия:
- TikTok: 48.2.3
- Package: com.zhiliaoapp.musically
- Ожидаемый SHA-256: cd28260148eb0aeba1a6fdc98f5274101932f3e3e934bf138545f4d2556e254d

## Что извлекается
1. JADX — декомпилированные Java-представления классов из всех DEX, включая multidex.
2. Apktool — Smali, AndroidManifest.xml, ресурсы и XML.
3. Архив APK — полный перечень ZIP-записей, размеры, CRC, DEX и native .so.
4. Ресурсы — каталог файлов res/ и отдельный каталог именованных элементов values XML (строки, цвета, стили, dimens, arrays, ids и т. п.).
5. Индекс — SQLite FTS5 по декомпилированным исходникам, Smali, XML, JSON и другим текстовым файлам.
6. Инвентаризация — CSV со всеми файлами и их SHA-256, JSON-сводка, логи инструментов.

## Требования
- Python 3.10+
- JADX CLI в PATH
- Apktool CLI в PATH
- Свободное место: ориентировочно 15–30 GB с запасом; фактический объём зависит от версии и числа DEX.
- SQLite с поддержкой FTS5.

## Запуск в Windows PowerShell
Установить JADX и Apktool с официальных страниц, добавить исполняемые файлы в PATH. Затем из корня репозитория:

    python --version
    jadx --version
    apktool --version

    python tools/apk_research/analyze_apk.py build --apk "D:\APK\TikTok-48.2.3.apk" --out "D:\UltraMod-Research\TikTok-48.2.3" --expected-sha256 "cd28260148eb0aeba1a6fdc98f5274101932f3e3e934bf138545f4d2556e254d"

Полный разбор может занять значительное время. Не закрывать процесс до завершения.

## Поиск
    python tools/apk_research/analyze_apk.py search --db "D:\UltraMod-Research\TikTok-48.2.3\search.sqlite3" --query 'LiveAweme OR isLive'

Примеры запросов:
- LiveAweme OR isLive OR RoomFeedCellStruct
- onAwemeRendered OR onRenderFirstFrame
- hide_live OR HIDE_LIVE
- SplashActivity OR splash
- Theme OR theme OR colorAccent
- blacklist OR keyword OR hashtag
- SIM OR operator OR region

FTS5 поддерживает AND/OR/NOT и кавычки. Имена обфусцированных классов могут быть неочевидны: поиск по строкам — лишь стартовая точка, после него нужно проверять вызовы и контекст в JADX/Smali.

## Структура результата
- analysis_summary.json — контрольная информация и статистика.
- apk_entries.csv — все элементы APK-архива.
- dex_inventory.txt — список DEX.
- native_libraries.txt — список .so.
- resource_inventory.csv — все декодированные ресурсы.
- values_catalog.csv — именованные значения Android resources.
- manifest_summary.json — package, application attributes, число компонентов и разрешений.
- manifest_components.csv — Activity, Activity-alias, Service, Receiver, Provider и intent filters.
- manifest_permissions.csv — запрошенные разрешения.
- file_inventory.csv — индекс файлов и SHA-256.
- search.sqlite3 — полнотекстовая база.
- jadx/ — декомпилированные классы.
- apktool/ — Smali, Manifest и декодированные ресурсы.
- logs_*.txt — логи декомпиляции.

## Ограничения и контроль качества
- Декомпиляция не восстанавливает исходный Kotlin/Java один к одному; часть кода может быть неполной из-за обфускации или нестандартного bytecode.
- Наличие строки или метода не доказывает, что он вызывается в нужном сценарии. Для точек внедрения нужно строить цепочку вызовов и подтверждать её на конкретной версии.
- Native-библиотеки перечисляются, но автоматически не декомпилируются в полноценный C/C++ исходник.
- После получения базы нужно отдельно сделать тематические карты: Feed/LIVE/ads, UI controls, themes/resources, region/SIM, blacklist, startup/logo.
- Для новой версии APK создаётся отдельная папка и отдельная база; старый индекс не перезаписывается.


## Запуск полного анализа через GitHub Actions

Исходный APK вручную загружать в репозиторий не нужно. Workflow повторяет тот же способ получения оригинального TikTok, который использовался в контрольной сборке #159: точная версия разрешается через APKPure, затем скачивается standalone APK.

1. Открыть [Actions → Build TikTok 48.2.3 research index](../../actions/workflows/apk-research-index.yml).
2. Нажать **Run workflow**.
3. Оставить ветку `research/apk-index-48.2.3` и версию `48.2.3`.
4. Запустить workflow и дождаться завершения job `analyze`.
5. Скачать артефакт `tiktok-48.2.3-full-research-index`.

Для версии 48.2.3 workflow обязательно сверяет SHA-256 с контрольным значением выше и останавливается при несовпадении. В артефакт входит полный JADX/Apktool результат, SQLite FTS5 база, карта ресурсов и отчёты; исходный APK в артефакт не включается. Срок хранения артефакта — 30 дней.

Workflow находится в отдельной исследовательской ветке и запускается вручную. Он не запускает сборку мода и не изменяет APK или рабочие ветки.
