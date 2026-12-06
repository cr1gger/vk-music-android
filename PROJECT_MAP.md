# Карта проекта

Личное Android-приложение с нативным интерфейсом для музыки ВКонтакте. Вкладка «Сообщения» в первой версии служит заглушкой, разделы смогут использовать общую сессию VK.

**Текущая стадия** — опубликован v0.2.9 с вкладкой «Загрузки», именем «Мой VK» и адаптивной иконкой. Приложение использует Kotlin, Compose, Material 3, Android WebView и AndroidX WebKit, минимум Android 8.0 (API 26). Стабильность онлайн-автоперехода с выключенным экраном остаётся открытым вопросом. [Последний опубликованный выпуск](https://github.com/tandefal/vk-music-android/releases/tag/v0.2.9)

## Существующие файлы

| Путь | Назначение |
|---|---|
| [README.md](README.md) | Пользовательское описание функций, установки и обновления |
| [AGENTS.md](AGENTS.md) | Постоянные правила работы и обновления документации |
| [PROJECT_MAP.md](PROJECT_MAP.md) | Фактическое состояние и навигация |
| [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md) | Требования, наблюдения, архитектура, критерии допуска и этапы |
| [settings.gradle.kts](settings.gradle.kts), [app/build.gradle.kts](app/build.gradle.kts) | Единственный модуль `app`, версии сборки, SDK и зависимости |
| [gradlew.bat](gradlew.bat), [gradlew](gradlew) | Gradle Wrapper 8.13. Сборка и проверки на Windows с JDK 17 и Android SDK 36 — `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` |
| [AndroidManifest.xml](app/src/main/AndroidManifest.xml) | Разрешения на интернет и установку обновлений, FileProvider и точка входа приложения `local.vkprototype` |
| [MainActivity.kt](app/src/main/java/local/vkprototype/ui/MainActivity.kt), [MusicScreen.kt](app/src/main/java/local/vkprototype/ui/MusicScreen.kt) | Подключение сервиса, музыкальные вкладки и общее меню действий трека, мини-плеер, полноэкранный плеер, настройки с номером версии и заглушка сообщений |
| [app/src/main/res/drawable](app/src/main/res/drawable), [ic_launcher.xml](app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml) | Иконки нативного интерфейса и адаптивный значок приложения |
| [VkWebSession.kt](app/src/main/java/local/vkprototype/vkweb/VkWebSession.kt) | WebView, видимый только при входе, прямая загрузка коллекции, штатный выход VK в фоне, команды плеера и обработка ошибок |
| [VkAdBlock.kt](app/src/main/java/local/vkprototype/vkweb/VkAdBlock.kt), [правила](app/src/main/assets/vk-adblock.txt) | Фильтр запросов музыкального WebView на базе adblock-client и AdGuard Russian filter |
| [VkPlayerCommand.kt](app/src/main/java/local/vkprototype/vkweb/VkPlayerCommand.kt) | DOM-команды и чтение доступных действий мобильного плеера VK |
| [VkMusic.kt](app/src/main/java/local/vkprototype/vkweb/VkMusic.kt) | Скрипт снимка музыкального раздела VK и разбор пакета нативным клиентом |
| [VkCollectionAction.kt](app/src/main/java/local/vkprototype/vkweb/VkCollectionAction.kt) | Действия со строками мобильного VK, проверка сохранённых треков и подтверждение изменений коллекции |
| [VkOfflineDownload.kt](app/src/main/java/local/vkprototype/vkweb/VkOfflineDownload.kt) | Получение DASH-манифеста выбранной записи без запуска веб-плеера и загрузка целого аудиообъекта |
| [OfflineLibrary.kt](app/src/main/java/local/vkprototype/data/OfflineLibrary.kt), [OfflinePlayer.kt](app/src/main/java/local/vkprototype/playback/OfflinePlayer.kt) | Хранение раздела «Загрузки» во внутренней папке приложения и локальное воспроизведение через `MediaPlayer` |
| [PlaybackProbeService.kt](app/src/main/java/local/vkprototype/playback/PlaybackProbeService.kt), [TrackArtwork.kt](app/src/main/java/local/vkprototype/data/TrackArtwork.kt) | Владелец WebView и локального плеера. Общая MediaSession и уведомление `mediaPlayback` для управления из шторки и с экрана блокировки. Обложки для системного и экранного плееров загружает общий декодер |
| [AppRelease.kt](app/src/main/java/local/vkprototype/data/AppRelease.kt), [android.yml](.github/workflows/android.yml) | Манифест обновления, скачивание и проверка APK, сборка, подпись и выпуск APK из тега |
| [UpdateFileProvider.kt](app/src/main/java/local/vkprototype/data/UpdateFileProvider.kt), [update_file_paths.xml](app/src/main/res/xml/update_file_paths.xml) | Временный доступ системного установщика к APK в кэше приложения |
| [app/src/test](app/src/test) | Модульные проверки музыкальных снимков, манифеста и контрольной суммы обновления |

## Навигатор

| Задача | Раздел плана |
|---|---|
| Вход, выход, сессия и будущие сообщения | [Сессия и WebView](docs/IMPLEMENTATION_PLAN.md#сессия-и-webview) |
| Коллекция, поиск, чарт и мост | [Веб-адаптер](docs/IMPLEMENTATION_PLAN.md#веб-адаптер) |
| Плеер и фоновая работа | [Плеер и сервис](docs/IMPLEMENTATION_PLAN.md#плеер-и-сервис) |
| Загрузки и локальный плеер | [Офлайн](docs/IMPLEMENTATION_PLAN.md#офлайн) |
| Навигация, настройки и хранение | [Интерфейс и данные](docs/IMPLEMENTATION_PLAN.md#интерфейс-и-данные) |
| Проверки, сборка APK и релизы | [Проверка и выпуск](docs/IMPLEMENTATION_PLAN.md#проверка-и-выпуск) |

Отладочный APK собирается в `app/build/outputs/apk/debug/app-debug.apk`. Системное имя на устройстве — «Мой VK».
