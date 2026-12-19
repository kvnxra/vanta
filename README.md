<div align="center">
  <img src="docs/assets/vanta_logo.svg" alt="Vanta" width="96" height="96" />
  <h1>Vanta</h1>
  <p>Android-клиент для просмотра фильмов, сериалов и торрент-потоков на Kotlin, Jetpack Compose и Media3.</p>
  <p>
    <a href="https://github.com/kvnxra/vanta/releases/latest">
      <img src="https://img.shields.io/github/v/release/kvnxra/vanta?label=Release&color=C7B5FF" alt="Latest Release" />
    </a>
    <a href="https://github.com/kvnxra/vanta/actions/workflows/build.yml">
      <img src="https://img.shields.io/github/actions/workflow/status/kvnxra/vanta/build.yml?label=Android%20CI" alt="Android CI" />
    </a>
    <a href="https://github.com/kvnxra/vanta/actions/workflows/update-mirrors.yml">
      <img src="https://img.shields.io/github/actions/workflow/status/kvnxra/vanta/update-mirrors.yml?label=Mirrors%20Sync" alt="Mirrors Sync" />
    </a>
    <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF" alt="Kotlin / Jetpack Compose" />
    <img src="https://img.shields.io/badge/Min%20SDK-26%20(Android%208.0)-3DDC84" alt="Min SDK 26" />
  </p>
</div>

## Возможности

- Тёмный интерфейс **Material 3 Expressive** (базовый фон `#111219`, опциональные динамические акценты Android 12+).
- Конструктор полок Главной: включение, отключение и изменение порядка секций.
- Встроенный и внешний **TorrServe** с выбором серий из многофайловых торрентов и сохранением прогресса по ключу `(infoHash, fileId)`.
- Встроенный **Media3 (ExoPlayer) + NextLib FFmpeg** плеер с правой боковой панелью, аппаратным fallback для `DV → HEVC`, режимом «Картинка в картинке» (PiP) и ручной синхронизацией субтитров (`-10.0 с … +10.0 с`, шаги `0.1 с` и `0.5 с`, сохранение по `(infoHash, fileId)` / `movieId`).
- Офлайн-загрузки потоков и торрентов с хранением локальных медиафайлов и субтитров.
- Автообновление списка зеркал (`mirrors.json`) по расписанию в GitHub Actions и через меню Настроек.
- Обновления приложения по воздуху (OTA) из **GitHub Releases** с разбором Markdown-заметок, потоковой загрузкой APK и откладыванием напоминания на 24 часа.

## Скриншоты

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/home.png" alt="Главная" width="210" /><br /><sub>Главная</sub></td>
    <td align="center"><img src="docs/screenshots/detail.png" alt="Карточка тайтла" width="210" /><br /><sub>Карточка тайтла</sub></td>
    <td align="center"><img src="docs/screenshots/player.png" alt="Плеер" width="210" /><br /><sub>Плеер и субтитры</sub></td>
    <td align="center"><img src="docs/screenshots/settings.png" alt="Настройки" width="210" /><br /><sub>Настройки и OTA</sub></td>
  </tr>
</table>

## Установка и обновления

Скачайте последний подписанный APK (`vanta-v<version>-release.apk`) на странице релизов:
[https://github.com/kvnxra/vanta/releases/latest](https://github.com/kvnxra/vanta/releases/latest)

Для обновления из приложения откройте **Настройки → Обновления → Проверить обновления**. При включённом переключателе **«Проверять обновления при запуске»** клиент выполняет тихую фоновую проверку раз в сутки и показывает диалог со списком изменений при выходе новой версии.

## Сборка и релиз

Требуется JDK 17 и Android SDK (`compileSdk = 36`, `minSdk = 26`, `targetSdk = 34`, ABI `arm64-v8a`).

```bash
# Юнит-тесты
./gradlew testDebugUnitTest

# Отладочный APK
./gradlew assembleDebug

# Релизный APK (с R8 и пользовательской версией)
./gradlew assembleRelease -PversionName=1.0.1 -PversionCode=10001
```

### Секреты GitHub Actions для подписанных релизов

Workflow `.github/workflows/release.yml` запускается по тегу `v*` и требует четыре секрета репозитория:

| Секрет | Назначение |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | Содержимое keystore (`.jks`) в Base64 |
| `RELEASE_KEYSTORE_PASSWORD` | Пароль хранилища keystore |
| `RELEASE_KEY_ALIAS` | Алиас ключа подписи |
| `RELEASE_KEY_PASSWORD` | Пароль ключа подписи |

### Скрипты

```bash
# Публикация релиза: коммит индекса, пуш main, аннотированный тег и отслеживание release.yml
./scripts/release.sh 1.0.1
./scripts/release.sh 1.0.1 "Краткое описание изменений"
./scripts/release.sh 1.0.1 RELEASE_NOTES.md

# Извлечение и проверка списка зеркал в mirrors.json
python3 scripts/extract_mirrors.py --output mirrors.json
python3 scripts/extract_mirrors.py --apk /path/to/Seena.apk --output mirrors.json
```
