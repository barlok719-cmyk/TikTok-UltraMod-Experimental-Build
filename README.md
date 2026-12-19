# Tik-Tok Ultra Mod

**Tik-Tok Ultra Mod** — независимый проект модификации TikTok на базе ReVanced Patcher. Проект развивает собственный набор патчей и адаптаций для новых версий TikTok: не просто собирает готовый набор изменений, а исследует внутренние изменения приложения, переносит рабочие функции между версиями и поддерживает собственную логику совместимости.

> **Важно:** наличие переключателя или патча в меню не гарантирует его работу на каждой версии TikTok. Совместимость проверяется отдельно для конкретной сборки; известные ограничения и незавершённые эксперименты не должны выдаваться за исправленные функции.

## О проекте

Проект начинался с изучения TikTok-RV и экосистемы ReVanced. Со временем исходная база была существенно переработана: появились собственные изменения, адаптация под новые структуры и обфускацию TikTok, дополнительные диагностические инструменты и отдельные эксперименты. Поэтому Ultra Mod — не готовая сборка TikTok-RV и не простой ребрендинг его релизов.

Основные принципы разработки:

- **Адаптация под версии TikTok.** Поиск актуальных точек внедрения, сигнатур и методов вместо слепой подстановки старых обфусцированных имён.
- **Собственные патчи и доработки.** Развитие меню Ultra Mod, фильтрации ленты, управления элементами интерфейса и региональных функций.
- **Проверяемость.** Сборки выполняются через GitHub Actions; изменения анализируются отдельно от проверки поведения приложения на устройстве.
- **Изоляция экспериментов.** Новые решения проверяются в отдельных ветках, чтобы не ломать известную рабочую основу.
- **Честные статусы.** Успешная компиляция подтверждает сборку APK, но сама по себе не доказывает, что функция корректно работает внутри TikTok.

## Возможности

Набор функций зависит от версии TikTok и конкретной сборки Ultra Mod. В проекте разрабатываются и адаптируются следующие направления:

- **Ultra Mod Settings** — собственное меню настроек внутри TikTok.
- **Фильтрация ленты** — управление отображением рекламного и нежелательного контента; отдельные фильтры для разных типов публикаций.
- **Чёрный список** — инструменты фильтрации авторов и тегов, включая развитие быстрого добавления из интерфейса.
- **Управление интерфейсом** — настройки отображения отдельных элементов ленты и панели управления.
- **Региональные настройки** — выбор региона SIM и оператора, база сетевых параметров для поддерживаемых стран.
- **Дополнительные патчи** — адаптация функций воспроизведения, загрузок и других возможностей, если соответствующие точки внедрения доступны в целевой версии.

Некоторые функции находятся в разработке или требуют повторной адаптации после обновления TikTok. Актуальный статус конкретной возможности следует смотреть в описании соответствующего релиза и тестовой сборки.

## Совместимость

Основная задача проекта — поддерживать собственные патчи при изменениях TikTok. Совместимость нельзя переносить автоматически с одной версии приложения на другую: обновление TikTok может менять классы, методы, ресурсы, структуру split APK и точки вызова.

Ветка или сборка может быть привязана к конкретной версии TikTok. Перед установкой проверяйте:

1. Версию TikTok, указанную в названии или описании сборки.
2. Статус GitHub Actions — сборка должна завершиться успешно.
3. Список применённых и пропущенных патчей в логах или описании релиза.
4. Известные ограничения конкретной версии.

## Сборка

Сборочный процесс автоматизирован через **GitHub Actions**. Workflow поддерживает ручной запуск и параметры сборки, включая вариант приложения, выбор автоматической или фиксированной версии TikTok и параметры акцентного цвета.

В общих чертах pipeline:

1. Получает исходные APK TikTok выбранной версии.
2. Подготавливает APK и необходимые split-компоненты.
3. Собирает используемый в проекте набор ReVanced-патчей.
4. Применяет патчи к целевому приложению.
5. Формирует и подписывает результат.
6. Публикует доступные артефакты сборки.

Успешный статус workflow означает, что этапы автоматической сборки завершились. Фактическое поведение функций дополнительно проверяется на устройстве.

- [GitHub Actions](../../actions)
- [Releases](../../releases)
- [Исходники патчей](./revanced-patches)

## Где найти настройки в приложении

В поддерживаемых сборках пункт Ultra Mod находится в разделе TikTok:

**Профиль → ☰ → Настройки и конфиденциальность → Условия и политики → Настройки Ultra**

Название или расположение пункта может отличаться в зависимости от версии TikTok и состояния соответствующего патча.

## Происхождение и лицензия

Проект использует экосистему и инструменты ReVanced, а также сохраняет историческую связь с TikTok-RV. Это не означает, что текущие доработки принадлежат upstream-проекту: изменения Ultra Mod развиваются и сопровождаются отдельно.

При использовании и распространении исходного кода соблюдаются условия применимых лицензий. Для файлов и компонентов, происходящих из ReVanced Patches, действует соответствующая лицензия GPLv3; см. [LICENSE](./LICENSE) и лицензии отдельных компонентов.

---

# Tik-Tok Ultra Mod [EN]

**Tik-Tok Ultra Mod** is an independent TikTok modification project built on the ReVanced Patcher ecosystem. It maintains its own patch development and compatibility work for newer TikTok releases. The project goes beyond applying an existing patch collection: it investigates app changes, adapts injection points across versions, and develops additional functionality.

> **Important:** a setting or patch being present does not guarantee that it works on every TikTok version. Compatibility is assessed per build. Experimental or unresolved features are not presented as fixed.

## About

The project began by studying TikTok-RV and the ReVanced ecosystem. Since then, the code and workflow have evolved through independent modifications, compatibility work for newer TikTok internals and obfuscation changes, diagnostics, and isolated experiments. Ultra Mod is therefore not a repackaged TikTok-RV release.

Development principles:

- **Version adaptation:** locating current fingerprints, methods, and injection points instead of relying blindly on old obfuscated names.
- **Independent modifications:** developing the Ultra Mod settings menu, feed filtering, interface controls, and regional features.
- **Verifiability:** builds run through GitHub Actions; successful compilation is kept distinct from on-device functional testing.
- **Isolated experiments:** new approaches are tested on separate branches to protect known working baselines.
- **Accurate status reporting:** a successful APK build does not by itself prove runtime functionality.

## Features

The available feature set depends on the TikTok version and the specific Ultra Mod build. Development areas include:

- **Ultra Mod Settings** — an integrated settings menu.
- **Feed filtering** — controls for ads and unwanted content, with filters for different post types.
- **Blacklist** — author and tag filtering, including work on quick-add actions from the app interface.
- **Interface controls** — options for showing or hiding selected feed and playback elements.
- **Regional settings** — SIM region and operator selection, backed by network data for supported countries.
- **Additional patches** — playback, download, and other features where compatible injection points are available.

Some features may still be under development or require adaptation after a TikTok update. Check the notes for the exact release or test build for current status.

## Compatibility

The project's main goal is to keep its own patches compatible as TikTok changes. Compatibility does not automatically carry over between app versions: updates can change classes, methods, resources, split APK structure, and runtime call sites.

Before installing a build, check its target TikTok version, GitHub Actions status, applied/skipped patch report, and known limitations.

## Build pipeline

The build process is automated with **GitHub Actions**. Manual workflow runs support build variant selection, automatic or pinned TikTok versions, and accent-color options.

At a high level, the pipeline downloads the selected TikTok APKs, prepares split components, builds the project's ReVanced patch set, applies patches, signs the result, and publishes available artifacts.

A successful workflow confirms that the automated build completed; runtime behavior still requires device testing.

- [GitHub Actions](../../actions)
- [Releases](../../releases)
- [Patch sources](./revanced-patches)

## In-app settings

In supported builds, open:

**Profile → ☰ → Settings and privacy → Terms and Policies → Ultra Settings**

The label or location may vary with the TikTok version and the status of the relevant patch.

## Origins and license

The project uses the ReVanced ecosystem and tools and retains a historical connection to TikTok-RV. This does not mean that current Ultra Mod changes belong to the upstream project: Ultra Mod modifications are developed and maintained separately.

Applicable licenses are respected. Files and components derived from ReVanced Patches are covered by the relevant GPLv3 terms; see [LICENSE](./LICENSE) and the licenses of individual components.
