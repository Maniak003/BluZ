# BluZ — Руководство разработчика

Практический справочник: как собрать проект, где что лежит, как внести типовую правку и чего не ломать. Классы и потоки данных описаны в `ARCHITECTURE.md`, здесь только рабочие рецепты.

Связанные документы:
- [`ARCHITECTURE.md`](ARCHITECTURE.md) — классы, состояние, потоки данных;
- [`BLE_PROTOCOL.md`](BLE_PROTOCOL.md) — формат кадров, команды, рукопожатие;
- [`UI_ELEMENTS.md`](UI_ELEMENTS.md) — экраны и элементы интерфейса;
- [`AutoCalib_PeakDetection_Math.md`](AutoCalib_PeakDetection_Math.md) — математика автокалибровки по Ra-226;
- [`dnl.html`](dnl.html) — коррекция DNL (`DnlCorrector`) по шагам.

## Содержание

1. [Что такое BluZ](#1-что-такое-bluz)
2. [Карта репозитория](#2-карта-репозитория)
3. [Сборка и подпись](#3-сборка-и-подпись)
4. [Жизненный цикл приложения](#4-жизненный-цикл-приложения)
5. [Типовые задачи](#5-типовые-задачи)
6. [Подводные камни](#6-подводные-камни)
7. [Отладка](#7-отладка)
8. [Известные ограничения](#8-известные-ограничения)
9. [KDoc и Dokka](#9-kdoc-и-dokka)

---

## 1. Что такое BluZ

BluZ — портативный сцинтилляционный гамма-спектрометр (NaI/CsI + SiPM) с Bluetooth Low Energy и собственной прошивкой. Приложение — Android-клиент:

- подключается к прибору по BLE и принимает кадры с дозиметром, спектром, историей и логом прибора;
- рисует живой спектр, историю, дозиметр, спектрограмму;
- калибрует энергетическую шкалу (вручную и автоматически по Ra-226);
- пишет треки радиационного фона с GPS на карте Яндекс (в том числе в фоне, через foreground-сервис);
- читает и записывает настройки прибора (ВВ, компаратор, пороги тревог, полином калибровки).

Стек: Kotlin, Views + ViewPager2 (без Compose), Coroutines/Flow, Room, Yandex MapKit lite, Fused Location. `minSdk` 27, `compileSdk`/`targetSdk` 36.

---

## 2. Карта репозитория

```
Android/BluZ_v2/
├── ARCHITECTURE.md, BLE_PROTOCOL.md, UI_ELEMENTS.md,
│   AutoCalib_PeakDetection_Math.md, dnl.html, DEVELOPER_GUIDE.md   ← документация
└── BluZ/Android/BluZ_LPM/                  ← корень Gradle-проекта (здесь gradlew)
    ├── build.gradle, settings.gradle, gradle.properties, local.properties (не в git)
    ├── gradle/libs.versions.toml           ← версии зависимостей и плагинов
    └── BluZ/                               ← модуль приложения (:BluZ)
        ├── build.gradle                    ← версия, варианты, подпись, Dokka
        ├── proguard-rules.pro
        └── src/
            ├── main/AndroidManifest.xml
            ├── main/java/ru/starline/bluz/
            ├── main/res/                   ← layout, layout-land, values(-night,-ru), drawable, color, font
            ├── test/, androidTest/         ← только шаблонные Example*Test
```

Исходники `main/java/ru/starline/bluz/` по ролям:

| Роль | Файлы |
|---|---|
| Точка входа | `App.kt` (Application, обработчик крашей, MapKit), `MainActivity.kt`, `LogActivity.kt` |
| Состояние | `AppViewModel.kt`, `AppUiState.kt` (все `*State`, `AppSettings`, `HardwareConfigValues`), `AppPreferences.kt`, `AppLogStore.kt`, `SettingsFile.kt` (JSON-файл настроек), `ThemePrefs.kt` |
| BLE | `BluetoothInterface.kt` (GATT, сборка кадров, команды), `ConnectionController.kt` (автомат подключения), `DeviceFrame.kt`, `SpectrumCodec.kt`, `BleViewState.kt` (`bindBleAvailability`) |
| Экраны (вкладки) | `SpectrumFragment`, `SpectrogrammaFragment`, `HistoryFragment`, `DoseFragment`, `BluZMapFragment`, `SettingsFragment`; страницы собирает `NumberAdapter.kt`; журнал — `LogFragment` внутри `LogActivity` |
| Отрисовка | `drawSpecter`, `drawCursor`/`drawCursorBase`, `drawHistory`, `drawHistoryCursor`, `drawSGramm`, `drawDozimeter`, `drawLogs`, `drawExmple`, `SpectrumPlotRenderer`, `SpectrogramBuffer` |
| Вычисления | `DoseRateCalculator`, `calculateDose.kt` (χ-вектор детектора), `EnergyCalibration`, `energyCalculator` (подгонка ручной калибровки), `DnlCorrector`, `IsotopeCatalog`, `StatusFormatters` |
| Автокалибровка | `AutoCalibrator` (расчёт), `AutoCalibrationController` (процедура), `AutoCalibrationHost` (мост к прибору) |
| Экспорт | `SaveBqMon.kt` (спектр), экспорт треков — в `BluZMapFragment` |
| Фон/гео | `bgService.kt` (`BleMonitoringService`), `gpsLocation.kt` (`ContinuousLocationManager`) |
| БД | `data/AppDatabase.kt`, `data/dao/DosimeterDao.kt`, `data/entity/*`, `data/DatabaseConverters.kt` |

Имена части файлов не совпадают с классами (`bgService.kt` содержит `BleMonitoringService`, `detecrorType.kt` — `DetectorType`) — ищите по символу, а не по имени файла.

---

## 3. Сборка и подпись

### 3.1 Окружение

- JDK 21 (`kotlin { jvmToolchain(21) }`, Java 21). Подходит JBR из Android Studio; `org.gradle.java.home` в `gradle.properties` закомментирован — Gradle берёт JDK из окружения/IDE.
- Gradle wrapper 9.4.1, AGP 9.2.1, Kotlin 2.2.21 (`gradle/libs.versions.toml`).
- Room-компилятор подключён через `kapt`.
- `local.properties` (в `.gitignore`) хранит секреты и пути:

| Ключ | Назначение |
|---|---|
| `sdk.dir` | путь к Android SDK |
| `MAPKIT_API_KEY` | ключ Yandex MapKit → `BuildConfig.MAPKIT_API_KEY`; без него MapKit не получит тайлы |
| `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` | подпись release |

Секретов в `build.gradle` нет. При конфигурации Gradle печатает блок `=== DEBUG SIGNING CONFIG ===` с путём к keystore — это штатный вывод.

### 3.2 Варианты сборки

| Вариант | minify / shrink | debuggable | Подпись | Назначение |
|---|---|---|---|---|
| `debug` | нет | да | debug-ключ | разработка |
| `releaseTest` | нет | да | debug-ключ | проверка release-конфигурации на устройстве, `run-as` работает |
| `release` | R8 + shrinkResources | нет | `signingConfigs.BluZ` | публикация; без `KEYSTORE_*` в `local.properties` не подписывается |

Версия: `versionCode`/`versionName` — в `defaultConfig` модуля. Локали ресурсов: `ru`, `en` (`resourceConfigurations`).

### 3.3 Команды

Из `Android/BluZ_v2/BluZ/Android/BluZ_LPM/`:

```bash
./gradlew :BluZ:assembleDebug
./gradlew :BluZ:assembleReleaseTest
./gradlew :BluZ:assembleRelease
./gradlew :BluZ:dokkaHtml            # документация из KDoc → BluZ/build/dokka/html/
./gradlew :BluZ:testDebugUnitTest    # в проекте только шаблонный тест
```

APK: `BluZ/build/outputs/apk/<variant>/`. Включён ABI-split только на `arm64-v8a` (`universalApk false`), поэтому APK не ставится на x86-эмулятор; имя файла содержит `arm64-v8a`.

Установка: `adb install -r <apk>`.

---

## 4. Жизненный цикл приложения

### 4.1 Запуск

1. `App.onCreate`: ставит перехватчик необработанных исключений (см. 7.4), применяет тему (`ThemePrefs.apply`), инициализирует MapKit. `App.bluetoothInterface` — единственный экземпляр `BluetoothInterface` (создаётся лениво) и живёт, пока жив процесс.
2. `MainActivity.attachBaseContext` оборачивает контекст `ThemePrefs.wrapContextWithTheme` (принудительный `uiMode` — см. 6.7). `MainActivity` наследует `FragmentActivity`, не `AppCompatActivity`.
3. `MainActivity.onCreate`:
   - `appViewModel` (общий `AppViewModel` на Activity; фрагменты берут его через `ViewModelProvider(requireActivity())`);
   - `ViewPager2` с `NumberAdapter` (6 страниц), нижняя навигация и боковой rail в landscape (`setupNavigation`);
   - в корутине: `AppViewModel.observeDetectorDao`, `initializeTracks`;
   - `checkAndRequestPermissions` → `connectionController.setPermissionsGranted`;
   - `bluetooth.macAddress = appSettings.selectedDeviceAddress`;
   - `appViewModel.observeBle(bluetooth)`; подписки `observeStatusStrip` (рисует статус-строку из `AppUiState`) и `observeFrameSideEffects` (запись точки трека при каждом кадре);
   - последним — `connectionController.start()`.
4. `onResume`: перекраска системных баров; если `BleMonitoringService` ещё работает, Activity его останавливает (`stopService`).

### 4.2 Кадр от прибора

```
GATT notify → BluetoothInterface.processIncomingPacket (сборка MTU-чанков, CRC)
  → DeviceFrame → deviceFrameUpdates (SharedFlow)
  → AppViewModel.observeBle: DeviceFrame → AppUiState (measurements, hardwareConfig, dose, ...)
  → фрагменты: collect(appViewModel.state) → renderer рисует Bitmap / обновляет TextView
```

Фрагмент рисует только пока `RESUMED` (`repeatOnLifecycle`); при возврате на вкладку первый `state` даёт одну отрисовку. Детали кадра — `BLE_PROTOCOL.md`.

### 4.3 Подключение

`ConnectionController` — единственный, кто создаёт и закрывает GATT. Состояния: `IDLE`, `NO_PERMISSIONS`, `NO_MAC`, `BLUETOOTH_OFF`, `CONNECTING`, `ONLINE`, `BACKOFF`, `REJECTED`. Переподключение — через `BACKOFF` (1,5 с), ограничение попытки — 30 с. Прибор, не прошедший рукопожатие (нет ответа hw info за 6 с или мажорная версия протокола ≠ 1), получает `REJECTED` и повторов не получает. `BleStatus.Connected` ставится только после успешного рукопожатия. Поиск приборов (`scanForDevices`) вызывает `pauseForScan()`/`resumeAfterScan()`; смена MAC — `restart()`.

### 4.4 Поворот экрана

В манифесте нет `configChanges` и `screenOrientation`: Activity и фрагменты пересоздаются, подбирается `layout/` или `layout-land/`. Переживают пересоздание:

- процесс-синглтоны: `App.bluetoothInterface`, `AppLogStore`;
- `AppViewModel` вместе с `AppUiState`, `spectrogram` (`SpectrogramBuffer`) и данными спектра в `AppUiState.measurements`.

Не переживают: View, renderer'ы (`draw*`) и их Bitmap — их создаёт каждый фрагмент в `onViewCreated`, и они берут данные из `AppViewModel`.

### 4.5 Выход и фоновая запись

`MainActivity.performExit` (вкладка «Выход» и подтверждение по Back). Если идёт запись трека (`track.recordingTrackId != null`) и есть BLE-разрешения, перед выходом в SharedPreferences `app_state` пишутся `device_mac`, `current_track_id`, `cps_2_doze`, затем `startForegroundService(BleMonitoringService)`. Затем `connectionController.stop()` и `finishAndRemoveTask()`.

Сервис не подключается по GATT: сканирует эфир с фильтром по MAC и берёт CPS из advertising (manufacturer data), добавляет GPS и показания магнитометра, пишет `TrackDetail` в Room. Скан перезапускается каждые 5 минут. Остановка: кнопка в уведомлении, либо возврат в приложение (`onResume`).

---

## 5. Типовые задачи

### 5.1 Добавить BLE-команду

Описание форматов — в `BLE_PROTOCOL.md`; после правки обновите там таблицу команд и список в KDoc `BluetoothInterface.sendCommand`.

1. Реализуйте команду в прошивке (код команды — байт 3 пакета).
2. Команда без параметров: из фрагмента вызвать `appViewModel.sendDeviceCommand(N.toUByte())`. Метод возвращает `false`, если рукопожатие не завершено или прибор занят предыдущей командой (`connection.commandBusy`); показывайте Toast только при `true`.
3. Команда с параметрами: добавьте метод в `BluetoothInterface` по образцу `sendBatteryCalibration` (заполнить `sendBuffer[4..]`, затем `sendCommand`) и обёртку в `AppViewModel` по образцу `sendBatteryCalibration` (`beginCommand()` занимает прибор).
4. Кнопки, зависящие от связи, подключайте через `bindBleAvailability(appViewModel, controls)` (`BleViewState.kt`): элементы отключены, пока прибор не готов или ждёт ответа.
5. Команды «занятости» снимаются первым кадром, принятым после отправки, либо по таймауту `COMMAND_CONFIRM_TIMEOUT_MS` (7 с).
6. Команда-переключатель (старт/стоп спектрометра, код 2) при повторной отправке переключает обратно — не повторяйте её «на всякий случай».

### 5.2 Добавить параметр прибора (хранится в приборе, передаётся в кадре и пакете записи)

Цепочка данных: кадр → `HardwareConfig` (`DeviceFrame.kt`) → `toStateValues()` (`AppViewModel.kt`) → `HardwareConfigValues` (`AppUiState.kt`) → `AppPreferences` (кэш) → экран настроек → `BluetoothInterface.sendConfig` → прибор.

1. `HardwareConfigValues` — новое поле со значением по умолчанию.
2. `HardwareConfig` и `BluetoothInterface.decodeHardwareConfig` — разбор из кадра; `HardwareConfig.toStateValues` — перенос в значения.
3. `BluetoothInterface.sendConfig(config)` — смещение в пакете записи (раскладка должна совпадать с `cmd_setup` прошивки).
4. `AppPreferences.loadActiveHardwareConfig` / `saveActiveHardwareConfig` и новая строковая константа ключа.
5. `SettingsFragment`: поле в `SettingsViews`, чтение в обработчике записи (там собирается `HardwareConfigValues`), заполнение в `reloadDeviceConfigParameters`.
6. `SettingsFile`: секция `device` (`encodeDevice`/`decode`).
7. Layout `setup_layout.xml`, строки в `values/strings.xml` и `values-ru/strings.xml`.

Запись подтверждается кадром от прибора: `writeHardwareConfig` вернёт результат через `configWriteResults`, а `activeConfig` обновляется только первым кадром сессии и кадром-подтверждением записи. Ожидать подтверждение в корутине — `writeHardwareConfigConfirmed`.

### 5.3 Добавить настройку приложения (хранится только на телефоне)

1. `AppSettings` (или `GraphSettings`) в `AppUiState.kt` — новое поле с default.
2. `AppPreferences`: константа ключа в `companion`, чтение в `loadAppSettings`, запись в `saveAppSettings`. Файл настроек — SharedPreferences `device.properties`. Существующие ключи не переименовывайте: значения пользователей потеряются.
3. `SettingsFragment`: поле в `SettingsViews`; чтение значения в `persistAppSettingsFromView` (вызывается из `onPause`); заполнение в блоке, где настройки выставляются в поля (рядом с `settingsViews.textAppLogLevel.setText(...)`).
4. `SettingsFile.encode`/`decode`: ключ в секции `app`. Отсутствующий в файле ключ не меняет значение; несовместимое изменение формата — повод увеличить `VERSION`.
5. Потребители читают значение из `appViewModel.state.value.appSettings`, а не из SharedPreferences. Исключение — `BleMonitoringService`, который читает `device.properties` напрямую (ключ `UnitsMess`): при смене ключей учитывайте его.
6. Layout, строки ru/en.

Числовые поля читайте через `toIntOrNull()`/`toFloatOrNull()` с запасным значением, для десятичных — с `.replace(',', '.')` (см. 6.2).

### 5.4 Добавить вкладку

Страницы — по порядку в `NumberAdapter` (`getItemCount`, `createFragment`). Вкладка «Выход» — не страница: её индекс равен числу страниц.

1. `NumberAdapter`: увеличить `getItemCount`, добавить ветку в `createFragment`.
2. `res/layout/activity_main.xml` (нижняя панель, `tab_*`) и `res/layout-land/activity_main.xml` (боковой rail, `rail_*`): новый элемент (`item_bz_nav_tab` / `item_bz_nav_rail`) **перед** `tab_exit`/`rail_exit`.
3. `MainActivity.setupNavigation`: по новой записи `BzTabSpec` в `tabSpecs` и `railSpecs` (порядок = индекс страницы), иконка `ic_nav_*` в `res/drawable`, строка `nav_*` в обеих локалях.
4. Проверить жёстко заданные индексы страниц: `openCalibrationSettings` (`setCurrentItem(5)`), `onMacNotSet` (`setCurrentItem(4)`), `AppViewModel.setStatusClockPage` (страница 0 — часы спектрометра, остальные — часы прибора).
5. Фрагмент с `layout` и `layout-land`; данные брать из `AppViewModel`.

### 5.5 Добавить показатель на экран

1. Элемент в layout (и в `layout-land`, если файл там есть).
2. Новые данные: поле в `MeasurementState` (или другой `*State` в `AppUiState.kt`) и заполнение в `AppViewModel.observeBle`; производные величины — в калькуляторе/форматтере (`DoseRateCalculator`, `StatusFormatters`), не во фрагменте.
3. Во фрагменте: View — в nullable-поле или локальной переменной в `onViewCreated`, обнулять в `onDestroyView`; обновление — в `repeatOnLifecycle(RESUMED) { appViewModel.state.collect { ... } }`.
4. Цвета — через `ContextCompat.getColor(requireContext(), R.color.bz_*)` (токены темы, не `Color.RED`).

### 5.6 Изменить формат BLE-кадра

1. Прошивка (смещения, CRC, число MTU-пакетов).
2. `BluetoothInterface.processIncomingPacket` и `decodeHardwareConfig`: смещения, размер буфера `receiveData`, новые поля. Размеры кадра и таблица типов — в `BLE_PROTOCOL.md`.
3. `DeviceFrame` / `HardwareConfig` — новые поля.
4. `AppViewModel.observeBle` — перенос в `AppUiState`.
5. Несовместимое изменение — увеличить мажорную версию протокола в прошивке и `SUPPORTED_PROTOCOL_MAJOR` в `BluetoothInterface`: прибор со старшей или младшей мажорной версией отклоняется с сообщением пользователю.
6. Обновить `BLE_PROTOCOL.md`.

### 5.7 Изменить базу данных

1. Сущность/DAO в `data/entity`, `data/dao/DosimeterDao.kt`; для новых типов — конвертеры в `DatabaseConverters`.
2. Увеличить `version` в `@Database` (`AppDatabase`, сейчас 3). Миграций нет: `fallbackToDestructiveMigration(true)` при несовпадении версии пересоздаёт базу `dosimeter.db`, **теряя треки, точки и детекторы с χ-векторами**. Если данные пользователей нужно сохранить, пишите `Migration`.
3. Доступ из UI — через `AppViewModel` (треки: `createTrack`, `insertTrackPoint`, ...; детекторы: `reloadDetectors`, `selectDetector`, ...). `BleMonitoringService` работает с DAO напрямую.
4. `exportSchema = true`, но каталог схем (`room.schemaLocation`) в `build.gradle` не задан — Room при сборке выдаёт предупреждение.

### 5.8 Автокалибровка

Две точки входа в `SettingsFragment`: «Автокалибровка по Ra-226» (`showAutoCalibrationModeDialog` → `AutoCalibrationController.Mode`) и «Подбор компаратора» (`startComparatorOnly`). `SettingsFragment` создаёт `AutoCalibrationController` с `AutoCalibrationHost`, который проксирует `activeConfig`, подтверждённую запись конфигурации (`writeHardwareConfigConfirmed`), команды (`sendDeviceCommand`) и копию спектра. Контроллер использует `viewLifecycleOwner.lifecycleScope` фрагмента настроек: уничтожение его view отменяет процедуру. Результат ожидает подтверждения пользователя (`PendingResult` → `applyPending`). Алгоритм — `AutoCalib_PeakDetection_Math.md`. Новые тексты диалогов — ресурсы `ac_*`/`calib_*` в обеих локалях.

### 5.9 Добавить запись в журнал приложения

`AppLogStore.append("текст", level)` из любого потока. Уровни: 0 ошибка, 1 информация, 2 предупреждение, 3 успех, 4 отладка, 5 отладка-2. Запись принимается, если `level <= levelThreshold` (порог — настройка «Application logs», по умолчанию 0, то есть только ошибки). Хранится последние 2000 записей.

---

## 6. Подводные камни

### 6.1 Настройка «не отображается»

Состояние прибора приходит только из кадров. `hardwareConfig.activeConfig` обновляется первым кадром сессии и кадром-подтверждением записи; `latestObserved` — каждым кадром. Если после записи в `SettingsFragment` значение не меняется — смотрите `writeHardwareConfig`/`configWriteResults`, смещения в `sendConfig` и разбор в `decodeHardwareConfig`.

### 6.2 `NumberFormatException` на пустом поле

Не вызывайте `.toInt()`/`.toFloat()` на `EditText.text.toString()`:

```kotlin
val v = field.text.toString().trim().toIntOrNull() ?: fallback
val f = field.text.toString().trim().replace(',', '.').toFloatOrNull() ?: fallback
```

### 6.3 Команда «не уходит»

`sendDeviceCommand` и `writeHardwareConfig` возвращают `false`, когда рукопожатие не пройдено или прибор занят предыдущей командой (до ответного кадра или 7 с). Проверяйте возвращаемое значение. Исключение: `MainActivity.onKeyUp` (громкость «−») вызывает `bluetooth.sendCommand(9u)` напрямую, минуя эту защиту.

### 6.4 Общий `sendBuffer`

`BluetoothInterface.sendBuffer` — один буфер на все команды и на `sendConfig`; параметры в него пишутся до `sendCommand`. Запросы, которые не должны портить буфер экрана настроек (как `setNotificationInterval`), используют собственный буфер.

### 6.5 Индексы или границы массива в отрисовке

В коде, обращающемся к `counts[i]`, проверяйте `i in 0 until size`: размер спектра зависит от разрешения (1024/2048/4096) и меняется между кадрами; курсор может оказаться за пределами после смены разрешения.

### 6.6 Renderer и Bitmap

Renderer'ы (`drawSpecter` и др.) создаются в `onViewCreated` и принадлежат view. Bitmap создаётся, когда View получил размеры: `init(forceRecreate = true)` вызывается в `onResume` и из layout-listener; не вызывайте отрисовку при нулевых `width/height`. Данные спектра renderer не хранит — рисует снимок из `AppUiState`. Ссылки на View обнуляйте в `onDestroyView`.

### 6.7 Тема и цвета

- `MainActivity` и `LogActivity` оборачивают контекст `ThemePrefs.wrapContextWithTheme` в `attachBaseContext`; Application-контекст `uiMode` не переопределяет. Цвета берите с контекстом Activity/фрагмента (`ContextCompat.getColor(this, R.color.bz_x)`), не из `applicationContext`.
- Переключение темы: `ThemePrefs.setDayTheme(ctx, isDay)` + `recreate()`. Выбор хранится в SharedPreferences `bz_ui_prefs` (ключ `day_theme`), по умолчанию тёмная.
- Токены `bz_*` (`bg`, `surface`, `accent`, `text`, `text_dim`, `danger`, `warn`, `bt_on/off/warn/init`, ...) определены в `values/colors.xml` (светлая) и `values-night/colors.xml` (тёмная): добавляя токен, заводите оба значения. Селекторы состояний — `res/color/`, шрифты Inter и JetBrains Mono — `res/font/` (downloadable).

### 6.8 Карта (Yandex MapKit)

- `MapKitFactory.getInstance().onStart()/onStop()` и методы `MapView` должны вызываться в `onStart`/`onStop` фрагмента — иначе утечки или краш.
- `map.mapObjects.clear()` уничтожает все объекты: обнуляйте кэшированные ссылки (`resetMyLocationMarkers`) и проверяйте `isValid` перед обращением.

### 6.9 «При выходе ничего не пишется в трек»

Проверьте: запись включена (`track.recordingTrackId != null`), есть BLE-разрешения (иначе `performExit` покажет Toast и не выйдет), сервис запущен, в `app_state` лежат `device_mac`, `current_track_id`, `cps_2_doze`. Фоновый скан Android может троттлить (см. 8).

### 6.10 Разрешения

BLE: `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT` (Android 12+); до 12 — геолокация. Дополнительно `ACCESS_FINE_LOCATION` (трек), `POST_NOTIFICATIONS` (Android 13+, уведомление сервиса). Для автомата подключения важны только BLE-разрешения: отказ в уведомлениях ему не мешает.

### 6.11 Настройки читаются из нескольких файлов SharedPreferences

`device.properties` (`AppPreferences`: настройки приложения и кэш конфигурации прибора), `bz_ui_prefs` (тема), `app_state` (передача параметров сервису). Новые ключи заводите в `AppPreferences`.

---

## 7. Отладка

### 7.1 logcat

Теги: `BluZ-BT` (BLE, UI, сервис, треки), `BluZ-AutoCalib` (автокалибровка), `BluZ-Theme`, `DOSE_DEBUG`, `CHI_ANALYSIS`, `TrackDialog`.

```bash
adb logcat -s BluZ-BT BluZ-AutoCalib
adb logcat -d *:E | grep AndroidRuntime
```

### 7.2 Журнал в приложении

Кнопка на экране настроек открывает `LogActivity` (`LogFragment`) показывает два журнала: события прибора (`hardwareLog`, 50 записей из кадра) и журнал приложения (`AppLogStore`, цвет — по уровню). Уровень записи задаёт поле «Application logs» (0–5, см. 5.9); для трассировки BLE поставьте 5 (каждый принятый пакет пишется на уровне 5). Кнопки: сохранить журнал приложения в `Documents/BluZ/AppLog<yyyyMMdd_HHmmss>.html`, очистить журнал приложения, очистить журнал прибора (команда 4).

### 7.3 Файлы экспорта

Все — в `Documents/BluZ/`:

| Что | Файл |
|---|---|
| Спектр, формат BqMon | `<yyyyMMdd_HHmmss>.xml` (метаданные: время, координаты, полином калибровки, время набора) |
| Спектр, формат SPE | `<yyyyMMdd_HHmmss>.csv`, строки `канал,счёт` |
| Трек | `<имя трека>.kml` или `.gpx` (по настройке) |
| Журнал приложения | `AppLog<...>.html` |

Спектр не сохраняется, если сумма по каналам равна нулю. Настройки приложения и прибора экспортируются/импортируются JSON-файлом (`SettingsFile`, формат `bluz-settings`); MAC и id детектора в него не попадают.

### 7.4 Краши

`App.installCrashLogHandler` пишет отчёт (время, версия, устройство, стек) в `files/last-crash.txt` и, на Android 10+, в `Downloads/BluZ/BluZ-crash-<время>.txt`.

### 7.5 База данных

Файл — `databases/dosimeter.db`. На `debug`/`releaseTest` (debuggable) без root:

```bash
adb exec-out run-as ru.starline.bluz cat databases/dosimeter.db > dosimeter.db
# вместе с dosimeter.db-wal и dosimeter.db-shm, если они есть
```

Или Android Studio → App Inspection → Database Inspector. Таблицы: `tracks`, `track_details`, `detectors`.

### 7.6 Состояние в отладчике

Всё UI-состояние — один объект `AppViewModel.state.value` (`AppUiState`): breakpoint или временный `Log` там покажет, что видят все экраны. Подключение — `bluetooth.connectionController.state`.

---

## 8. Известные ограничения

- **Фоновый BLE-скан.** `BleMonitoringService` ловит advertising; Android может троттлить фоновый скан, поэтому первые пакеты приходят не сразу. Сервис перезапускает скан каждые 5 минут. Обхода на стороне приложения нет.
- **Миграции БД.** Нет: смена версии `AppDatabase` сбрасывает данные (5.7).
- **Автокалибровка.** Расчёт полинома в `AutoCalibrator.analyze` неполон (перебор троек и финальный fit закомментированы), поэтому процедура завершается ошибкой «нефизичный полином» (подробности — `AutoCalib_PeakDetection_Math.md`, «Статус реализации»).- **Автокалибровка привязана к экрану настроек:** уход с него и пересоздание view отменяют процедуру.
- **История спектра:** в кадре у истории нет собственного времени и числа импульсов — `acquisitionTimeSeconds`/`pulseCount` истории равны 0.
- **Магнитное поле** пишется в точки трека только сервисом; запись точек из открытого приложения даёт `magnitude = 0`.
- **Landscape** использует собственные layout'ы только для основных экранов; настройки (`setup_layout.xml`) и журнал (`log_layout.xml`) — одни и те же в обеих ориентациях.
- **Локализация** — `ru` и `en`; часть сообщений в коде (журнал, ошибки BLE) не локализована.
- **Тесты.** В проекте только шаблонные `ExampleUnitTest`/`ExampleInstrumentedTest`.
- **Версии прибора.** Поддерживается мажорная версия протокола 1.

---

## 9. KDoc и Dokka

Dokka 1.9.20 подключён в `BluZ/build.gradle`:

```bash
./gradlew :BluZ:dokkaHtml     # → BluZ/build/dokka/html/
```

Настроено: `includeNonPublic = false` (приватные и internal-символы не попадают в вывод), `skipEmptyPackages`, `reportUndocumented = false`.

Что документировать:
- публичные классы — назначение одним предложением, затем детали (владелец данных, потоки, жизненный цикл);
- публичные методы с неочевидным контрактом — что делает, параметры (`@param`), результат (`@return`), побочные эффекты, на каком потоке вызывать;
- поля `*State` в `AppUiState.kt`, `DeviceFrame`, `HardwareConfig` — единицы измерения и диапазоны;
- константы с «магическим» смыслом (таймауты, пороги алгоритмов).

Не обязательно: очевидные геттеры и мелкие приватные helper'ы.

Стиль: первое предложение — самостоятельное summary (оно идёт в таблицы Dokka); Markdown допустим (`**жирный**`, списки, блоки кода); ссылки на символы — `[ClassName.member]`; теги `@param`, `@return`, `@throws`, `@see`. KDoc пишется на русском, как и остальные комментарии проекта. Ссылки в KDoc на документы проекта указывайте по имени файла (`BLE_PROTOCOL.md`), без номеров разделов.
