# О ветке

| Поле | Значение |
|---|---|
| Ветка | `ccr-267ec36f-m56rq7` (по смыслу: `android-ambilight`, имя задано средой) |
| Репозиторий | `ne-collab228/iotbt701-ambilight` |
| Проект | Управление BLE-лентой IOTBT701: Windows и Android |
| За что отвечает | Добавляет Ambilight для Android по экрану телефона (папка [`android/`](android/)) |
| Статус | APK собирается, тесты логики проходят; на телефоне не проверено |

## Что делает каждый файл

| Файл | Назначение |
|---|---|
| `README.md`, `README.{ru,es,zh-CN,pt-BR}.md` | Описание проекта на пяти языках |
| `LICENSE`, `.gitignore` | Лицензия MIT; исключения git |
| `reports` | Служебный пустой файл |
| `docs/PROTOCOL.md` | Протокол ленты байт в байт |
| `docs/AMBILIGHT.md`, `docs/BUILDING.md` | Алгоритм и сборка программы для Windows |
| `docs/reports/*.pdf` | Отчёты проекта на пяти языках |
| `docs/presentation/*.html` | Презентации (RU, EN) |
| `screenshots/ambilight_gui.png` | Снимок окна программы для Windows |
| `src/ambilight_gui.cs`, `src/ambilight.cs` | Ambilight для Windows: с окном и консольный |
| `src/ledctl.cs`, `src/lednotify.cs`, `src/blescan.cs` | Тестер команд, чтение состояния, BLE-сканер |
| `src/*.ps1` | Сборка и вспомогательные скрипты Windows |
| `android/README.md` | Запуск, ограничения и сборка Android-версии |
| `android/AndroidManifest.xml` | Пакет `com.iotbt.ambilight`, разрешения, служба |
| `android/build.sh`, `android/test.sh`, `android/.gitignore` | Сборка APK без Gradle; тесты; исключения |
| `android/src/com/iotbt/ambilight/Protocol.java` | Кадры протокола |
| `android/src/com/iotbt/ambilight/ColorEngine.java` | Средний цвет кадра, HSV, плавный переход |
| `android/src/com/iotbt/ambilight/StripLink.java` | BLE: поиск, подключение, запись, переподключение |
| `android/src/com/iotbt/ambilight/AmbilightService.java` | Служба: захват экрана и цикл обновления |
| `android/src/com/iotbt/ambilight/MainActivity.java` | Экран: ПУСК/СТОП, настройки, журнал |
| `android/src/com/iotbt/ambilight/Settings.java`, `AppLog.java` | Настройки; журнал |
| `android/res/drawable/*.xml` | Значки приложения и уведомления |
| `android/test/LogicTest.java` | Проверки кадров и расчёта цвета |
