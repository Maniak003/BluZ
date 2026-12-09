# BluZ Android — Архитектура приложения

Справочник по классам и потокам данных. Исходники: `BluZ/Android/BluZ_LPM/BluZ/src/main/java/ru/starline/bluz`
(пакет `ru.starline.bluz`, один Gradle-модуль `:BluZ`).

Смежные документы:
- [BLE_PROTOCOL.md](BLE_PROTOCOL.md) — байтовая раскладка кадров и команд;
- [UI_ELEMENTS.md](UI_ELEMENTS.md) — экраны и виджеты;
- [DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md) — рецепты, сборка, отладка, подводные камни;
- [AutoCalib_PeakDetection_Math.md](AutoCalib_PeakDetection_Math.md) — математика автокалибровки.

---

## 1. Слои

```
┌──────────────────────────────────────────────────────────────┐
│ UI: MainActivity · LogActivity · фрагменты · draw*-рендереры │
│        читает AppViewModel.state, вызывает его методы        │
├──────────────────────────────────────────────────────────────┤
│ Состояние: AppViewModel · AppUiState · AppPreferences        │
│            AppLogStore (process-scoped) · Room (data/)       │
├──────────────────────────────────────────────────────────────┤
│ BLE: App.bluetoothInterface (BluetoothInterface)             │
│      ConnectionController · DeviceFrame · SpectrumCodec      │
├──────────────────────────────────────────────────────────────┤
│ Прибор BluZ (GATT), advertising (фоновый сервис)             │
└──────────────────────────────────────────────────────────────┘
```

Глобального изменяемого объекта состояния нет. Единственные process-scoped владельцы:
- `App.bluetoothInterface` — одно BLE-соединение на процесс (`by lazy`);
- `AppLogStore` — журнал приложения (`object`);
- `DoseCalculator.chiVectorOrg` — χ-вектор активного детектора (поле `object DoseCalculator`).

## 2. Поток данных

```
Прибор BluZ ──GATT notify──► BluetoothInterface.gattCallback.processIncomingPacket
                              • сборка MTU-чанков в receiveData[17812]
                              • проверка контрольной суммы, декодирование заголовка,
                                дозиметра, лога, спектра/истории (SpectrumCodec)
                              • DeviceFrame ──► processDeviceFrame
                                                    │ пометка confirmsConfigWrite
                                                    ▼
                         deviceFrameUpdates: SharedFlow<DeviceFrameUpdate>
                                   (replay = 1, extraBufferCapacity = 4)
                              │                                │
                              ▼                                ▼
                 AppViewModel.observeBle()          MainActivity.observeFrameSideEffects()
                 _state: MutableStateFlow<AppUiState>   (запись точки трека, если идёт запись)
                              │
          ┌───────────────────┼─────────────────────────┐
          ▼                   ▼                         ▼
   MainActivity         фрагменты                 spectrogram: SpectrogramBuffer
   (status strip)       (collect state →          (строка на каждый кадр с дельтой,
                         draw*-рендереры)          пока spectrogramActive)

BluetoothInterface.status: StateFlow<BleStatus>, rssiDbm: StateFlow<Int?> ──► AppViewModel ──► state.connection
```

Команды идут в обратную сторону: фрагмент → `AppViewModel.sendDeviceCommand / writeHardwareConfig /
sendBatteryCalibration` → `BluetoothInterface.sendCommand / sendConfig / sendBatteryCalibration` →
`write()` с разбиением на GATT-пакеты.

## 3. BLE-слой

### BluetoothInterface (`BluetoothInterface.kt`)
Единственная точка работы с Android Bluetooth API. Создаётся в `App`, поле `connectionController` создаёт
`ConnectionController` для себя.

- UUID: сервис `0000fe80-cc7a-482a-984a-7f2ed5b3e58f`, RX (notify) `…fe81-8e22-4541-9d4c-21edae82ed19`,
  TX (write) `…fe82-8e22-4541-9d4c-21edae82ed19`. MTU запрашивается 251 (payload 248).
- Публичные потоки: `deviceFrameUpdates`, `status` (`BleStatus`), `rssiDbm`.
- Публичные поля: `macAddress`, `macConfigured`, `adapterEnabled`, `connected`, `deviceReady`, `sendBuffer`.
- `initLeDevice()` (`internal`) вызывается только из `ConnectionController`: `connectGatt(autoConnect=false, TRANSPORT_LE)`.
- Цепочка настройки GATT: `onConnectionStateChange` → `discoverServices` → `onServicesDiscovered` →
  `requestMtu(251)` → `onMtuChanged` (включение notify/indicate, запись CCCD) → `onDescriptorWrite`.
  Ошибка любого шага — `setupFailed` → `connectionController.onLinkFailed`.
- `scanForDevices(durationMs, onFound, onComplete)` — поиск всех устройств с именем `BluZ`; на время скана
  `connectionController.pauseForScan()`, по окончании последнего скана `resumeAfterScan()`.
- `destroyDevice()` закрывает GATT и освобождает ресурсы.
- Запись: очередь `writeBuffer` (чанки по 248 байт), следующий чанк уходит в `onCharacteristicWrite`.
  Пакет команды собирается в `sendPacket` (заголовок, контрольная сумма).

### Рукопожатие (hw info)
После записи CCCD `BluetoothInterface` отправляет команду 10 (`hwState = PENDING`, таймаут 6 с).
Кадры, кроме ответа типа 7, до ответа игнорируются.
- Мажорная версия протокола должна быть равна `SUPPORTED_PROTOCOL_MAJOR = 1`; иначе, а также при отсутствии
  ответа, прибор отклоняется (`rejectDevice`): `HwInfoState.REJECTED`, `connectionController.onRejected()`,
  Toast и запись в `AppLogStore`. Команды отклонённому прибору не отправляются.
- При успехе: `BleStatus.Connected`, затем команда 13 (`setNotificationInterval(5, forceSpectrum = true)`);
  кадры не со спектром (типы вне 1..3) до первого кадра игнорируются; нет первого кадра за 6 с → отказ.
- Первый принятый кадр помечается `DeviceFrame.initialConfiguration = true`, `deviceReady = true`.

### Подтверждение записи конфигурации
`sendConfig(timeoutMs, onFailure, config)` держит один `PendingConfigWrite`. Первый полный кадр, чей заголовок
принят после момента отправки, помечается `DeviceFrameUpdate.confirmsConfigWrite = true`. Если кадра нет за
`COMMAND_CONFIRM_TIMEOUT_MS = 7000` мс или соединения нет — вызывается `onFailure`.

### DeviceFrame, HardwareConfig, LogEntry, BleStatus (`DeviceFrame.kt`)
- `DeviceFrame` — неизменяемый проверенный кадр: `frameType` (0..6; 7 — hw info, в поток не попадает),
  счётчики (`totalPulses`, `pulsesPerSec`, `avgCps`, `measurementTime`), `temperature`, `batteryVoltage`,
  `dosimeterData` (512), `logEntries` (50), `spectrumData` / `historyData` (по типу кадра), `spectrometerRunning`,
  `inhibitAlarm`, `overload`, `hardwareConfig`, метки времени `headerReceivedAtMs` / `completedAtMs`
  (`SystemClock.elapsedRealtime()`), `initialConfiguration`.
- `HardwareConfig` — конфигурация прибора из заголовка кадра (пороги L1..L3, звук/LED/вибро, ВВ, компаратор,
  температурный коэффициент ВВ `hvTempCoef`, полином A..E для шкалы 4096, `cps2ur`, точность дозиметра,
  время выборки АЦП, время и счёт спектрометра).
- `BleStatus`: `InitBLE`, `Connecting`, `Connected`, `Disconnected`, `Error(message)`. `Connected`
  выставляется только после успешного рукопожатия.

### SpectrumCodec
`decode(src, offset, limit, channels, format)`: формат из байта 96 заголовка — 0 (сырые `uint32` LE) или
1 (DPCM + ZigZag + varint). Ошибка формата/обрезанный поток → `IllegalArgumentException`, кадр отбрасывается.

## 4. Автомат подключения (ConnectionController)

Доступен как `bluetooth.connectionController`; единственный, кто создаёт и закрывает GATT. Все переходы
выполняются на главном потоке (`Handler(Looper.getMainLooper())`).

Состояния `ConnectionController.State`: `IDLE`, `NO_PERMISSIONS`, `NO_MAC`, `BLUETOOTH_OFF`, `CONNECTING`,
`ONLINE`, `BACKOFF`, `REJECTED`.

```
IDLE / NO_PERMISSIONS / NO_MAC / BLUETOOTH_OFF ──(всё готово)──► CONNECTING
CONNECTING ──(CCCD записан: onLinkReady)──► ONLINE ──(hw info отклонён: onRejected)──► REJECTED
CONNECTING | ONLINE | REJECTED ──(разрыв, ошибка настройки, таймаут 30 с)──► BACKOFF ──(1,5 с)──► CONNECTING
```

Входы: `start()` / `stop()` (приложение запущено / выход), `setPermissionsGranted()`, MAC
(`BluetoothInterface.macAddress` + `restart()`), состояние адаптера (`BroadcastReceiver ACTION_STATE_CHANGED`),
`pauseForScan()` / `resumeAfterScan()`. При любом изменении `reconcile()` сверяет условия
(`running`, `scanning`, права, `macConfigured`, `adapterEnabled`) и либо входит в блокирующее состояние
(закрывая GATT), либо вызывает `connect()`.

- `NO_MAC` публикует событие в `macMissing: SharedFlow<Unit>`; `BLUETOOTH_OFF` показывает Toast.
- `REJECTED` не переподключается: GATT остаётся открытым, пользователь получает сообщение.
- События `onLinkReady` / `onLinkFailed` принимаются только от текущего GATT (`isCurrentGatt`).
- `restart()` вызывается при выборе прибора или смене MAC (`SettingsFragment.applySelectedMac`).

## 5. Состояние приложения

### AppViewModel (`AppViewModel.kt`)
`AndroidViewModel`, владелец `state: StateFlow<AppUiState>`. `MainActivity` получает его через
`by viewModels()`, фрагменты — `ViewModelProvider(requireActivity())[AppViewModel::class.java]`
(один экземпляр на `MainActivity`). `LogFragment` живёт в `LogActivity` и получает собственный экземпляр
`AppViewModel` (привязан к `LogActivity`); он подписывается на тот же `BluetoothInterface` через `observeBle`.

Зоны ответственности:
- `observeBle(bluetooth)` — подписка на `status`, `rssiDbm`, `deviceFrameUpdates`; применяет каждый кадр:
  `MeasurementState`, снапшоты спектра/истории (`SpectrumSnapshot` с `revision`, у живого — `delta`
  относительно предыдущего кадра того же размера), `HardwareConfigState`, `DoseDisplayState`
  (`DoseRateCalculator`), `hardwareLog`, запись строки спектрограммы.
- Конфигурация прибора: `activeConfig` обновляется только кадром с `initialConfiguration` или
  `confirmsConfigWrite` и тогда же сохраняется в `AppPreferences`; `latestObserved` — конфигурация из
  последнего кадра. `writeHardwareConfig` запускает запись (итог — в `configWriteResults`),
  `writeHardwareConfigConfirmed` ждёт итог.
- Занятость команд: `beginCommand()` / `endCommand()`. `connection.commandBusy = true` с момента отправки
  до кадра с `headerReceivedAtMs >= commandSentAtMs`, но не дольше `COMMAND_CONFIRM_TIMEOUT_MS`; пока флаг
  поднят, новые команды отклоняются (`sendDeviceCommand` возвращает `false`). Сброс также при потере связи.
  `sendDeviceCommand` требует `protocolReady`, `writeHardwareConfig` и `sendBatteryCalibration` — `deviceReady`.
- Настройки приложения: `updateAppSettings(settings, persist)`, `toggleDoseUnits()`.
- Треки (Room): `initializeTracks`, `createTrack`, `renameTrack`, `deleteTrack`, `selectDisplayedTrack`,
  `setTrackRecording`, `insertTrackPoint`, `trackDoseCoefficient`, `trackCpsRange`.
- Детекторы (Room): `observeDetectorDao`, `reloadDetectors`, `selectDetector`, `createDetector`,
  `renameDetector`, `deleteDetector`, `updateDetectorChi`; загрузка χ-вектора в `DoseCalculator.chiVectorOrg`.
- Калибровка спектра по точкам: `energyCalculator` внутри ViewModel (`addSpectrumCalibrationPoint`,
  `fitSpectrumCalibration`); передача полинома экрану настроек — `offerCalibrationPolynomial` /
  `takeCalibrationPolynomial` (отдаёт один раз).
- Прочее: `spectrogram` (`SpectrogramBuffer`, не входит в `AppUiState`), `setSpectrogramActive`,
  `toggleSpectrogram`, `updateSpectrumDisplay`, `updateHistoryDisplay`, `clearHistorySpectrum`,
  `updateCompensatedDose`, `publishCalibration` / `clearCalibration`, `setStatusClockPage`,
  `toggleStatusClockSeconds`.

### AppUiState (`AppUiState.kt`)
Иммутабельное дерево `data class`. Поля `AppUiState`:

| Поле | Тип | Содержимое |
|------|-----|-----------|
| `initialization` | `AppInitializationState` | статус загрузки (`READY` с момента создания ViewModel) |
| `connection` | `DeviceConnectionState` | `status`, `protocolReady`, `deviceReady`, `commandBusy`, `connectedAddress`, `rssiDbm` |
| `statusClock` | `StatusClockState` | источник времени в статус-строке (`DEVICE` / `SPECTROMETER`), показ секунд |
| `measurements` | `MeasurementState` | счётчики, температура, батарея, `overload`, `alarmInhibited`, `spectrometerRunning`, `liveSpectrum`, `historySpectrum`, `dosimeterSamples`, `lastFrameType`, `revision` |
| `dose` | `DoseDisplayState` | текущая/средняя/спектрометрическая мощность дозы (мкР/ч), `compensatedRate…`, `alarmLevel` |
| `spectrogramActive` | `Boolean` | запись спектрограммы включена |
| `spectrumDisplay`, `historyDisplay`, `dosimeterDisplay` | `…DisplayState` | DNL/SMA/маркер, zoom, смещение |
| `appSettings` | `AppSettings` | адрес прибора, единицы дозы, тема, полноэкранный режим, `GraphSettings` (цвета, тип графика, окно SMA, отбрасываемые каналы, zoom, отступы), форматы экспорта, уровень журнала, `selectedDetectorId` |
| `hardwareConfig` | `HardwareConfigState` | `activeConfig`, `latestObserved`, `writePhase` (`IDLE/WRITING/FAILED`), `writeError` |
| `detector` | `DetectorState` | список детекторов, `chiVectorLoaded`, загрузка/ошибка |
| `track` | `TrackState` | список треков, `activeTrackId`, `selectedTrackId`, `recordingTrackId`, `displayedTrackId`, `displayedPoints`, `latestRecordedPoint` |
| `hardwareLog` | `List<LogEntry>` | аппаратный журнал из последнего кадра |
| `calibration` | `CalibrationState` (= `AutoCalibrationController.State`) | состояние автокалибровки для диалога |

Прочие типы: `ImmutableDoubleSeries` (копирующая обёртка над `DoubleArray`), `HardwareConfigValues`
(значения конфигурации прибора в терминах приложения), `SpectrumResolution` (1024/2048/4096),
`DoseAlarmLevel` (`NORMAL`, `LEVEL_1..3`, `OVERLOAD`), `AppLogEntry`.

Разрешение спектра определяется типом кадра: 1, 4 — 1024; 2, 5 — 2048; 3, 6 — 4096; для кадра типа 0
сохраняется предыдущее значение.

### DoseRateCalculator
Из `MeasurementState` и активной конфигурации считает `DoseDisplayState`: `cp1s × cps2ur` (текущая),
`totalAvgCps × cps2ur` (средняя), `liveSpectrum.pulseCount / acquisitionTimeSeconds` (спектрометрическая).
Без положительного коэффициента `cps2ur` мощность дозы `null`. `alarmLevel`: `overload` → `OVERLOAD`, иначе
сравнение текущей мощности с `level3 > level2 > level1` (порог 0 отключён).
`compensatedRate…` заполняется отдельно (см. §8).

### StatusFormatters
`BatteryDisplayFormatter` (вольты или проценты по таблице напряжение→%), `ClockDisplayFormatter`
(время на статус-полосе), `DoseDisplayFormatter` (мкР/ч → мкЗв/ч делением на 100 и подбор единицы
микро/милли/без приставки).

## 6. Настройки и хранение

| Хранилище | Файл / ключ | Содержимое |
|-----------|-------------|-----------|
| `AppPreferences` | SharedPreferences `device.properties` | `AppSettings` (`loadAppSettings` / `saveAppSettings`) и последняя подтверждённая конфигурация прибора (`loadActiveHardwareConfig` / `saveActiveHardwareConfig`) |
| `ThemePrefs` | SharedPreferences `bz_ui_prefs`, ключ `day_theme` | выбор темы; `saveAppSettings` записывает его через `ThemePrefs.setDayTheme` |
| Фоновый сервис | SharedPreferences `app_state` | `is_ble_service_running`, `device_mac`, `current_track_id`, `cps_2_doze` |
| Room | `dosimeter.db` | треки, точки, детекторы (§10) |
| Краш-отчёты | `filesDir/last-crash.txt`, `Downloads/BluZ/BluZ-crash-*.txt` (API 29+) | пишет `App.installCrashLogHandler` |

Особенности:
- `selectedDetectorId` хранится в `device.properties` (ключ `DetectorType`); `0` = не выбран.
- Цвет графика `null` (в настройках хранится как `0`) означает «взять цвет темы» (`GraphColorDefaults`).
- Окно SMA нормализуется к нечётному значению не менее 3.
- `AppLogStore.levelThreshold` синхронизируется с `appSettings.applicationLogLevel` при каждом
  `updateAppSettings`.

### SettingsFile (`SettingsFile.kt`)
JSON-файл настроек приложения и прибора: `format = "bluz-settings"`, `version = 1`, секции `app` (с `graph` и
`colors`) и `device`. Секция `device` пишется только при готовом приборе. Не переносятся MAC выбранного
прибора и `selectedDetectorId`. `decode(text, baseApp, baseDevice)` берёт отсутствующие ключи из текущих
значений; неверный формат или версия новее — `IllegalArgumentException`. Экспорт/импорт выполняет
`SettingsFragment` через `ContentResolver`; при импорте секция `device` записывается в прибор через
`writeHardwareConfigConfirmed`, если он подключён.

### Экран настроек
`SettingsFragment` собирает `AppSettings` из полей экрана (`persistAppSettingsFromView`) и сохраняет через
`AppViewModel.updateAppSettings`. Поле «ВВ актуальное» (`updateHvActual`) показывает
`ВВ + hvTempCoef/1000 × (20 − T)` с ограничением 0..1023 при готовом приборе.

## 7. Фрагменты и навигация

`MainActivity` (`FragmentActivity`, не `AppCompatActivity`) хостит `ViewPager2` (`VPMain`, свайп отключён) с
`NumberAdapter`, 6 страниц:

| Индекс | Фрагмент | Назначение |
|--------|----------|-----------|
| 0 | `SpectrumFragment` | живой спектр, курсор, DNL/SMA/маркер, сохранение, калибровка по пикам |
| 1 | `SpectrogrammaFragment` | спектрограмма (`drawSGramm` над `appViewModel.spectrogram`) |
| 2 | `HistoryFragment` | исторический спектр из памяти прибора |
| 3 | `DoseFragment` | дозиметр: мощность дозы, тревоги, гистограмма 512 с |
| 4 | `BluZMapFragment` | карта Yandex MapKit, треки, GPS |
| 5 | `SettingsFragment` | настройки приложения и прибора, автокалибровка, детекторы |

Навигация — свои табы в `activity_main.xml` (нижняя панель; `layout-land` — боковая рейка). Таб «Выход» —
действие (`performExit`), не страница. Журнал открывается из настроек в `LogActivity`
(`AppCompatActivity`, хост `LogFragment`).

Общие приёмы фрагментов:
- подписка `viewLifecycleOwner.lifecycleScope.launch { appViewModel.state.collect { … } }`;
- `bindBleAvailability(appViewModel, controls)` (`BleViewState.kt`) блокирует кнопки, пока
  `!bluetooth.deviceReady || connection.commandBusy`;
- рендереры создаются в `onViewCreated` и принадлежат view, данных не хранят.

`MainActivity` дополнительно:
- рисует статус-полосу (`renderStatusStrip`): CPS, время, температура, батарея, RSSI, иконка/цвет BLE, значок
  отключённой тревоги;
- `observeFrameSideEffects()` — при `track.recordingTrackId != null` на каждый кадр пишет точку трека
  (`recordTrackPoint`: координаты `FusedLocationProviderClient`, `cps = pulsesPerSec`, `magnitude = 0`);
- реагирует на `connectionController.macMissing` (Toast и переход на вкладку по индексу 4);
- запрашивает разрешения (`checkAndRequestPermissions`), передаёт их состояние в `ConnectionController`;
- клавиша громкости «−» при `bluetooth.connected` отправляет команду 9 (отключить тревогу);
- `openCalibrationSettings()` переключает на страницу настроек (индекс 5);
- `performExit()` см. §12; `onBackPressed` показывает подтверждение выхода.

## 8. Отрисовка

Все рендереры рисуют в `Bitmap` через `Canvas` и выводят в `ImageView`. Состояние берут из `AppUiState`
(снапшоты спектра и настройки), собственных копий данных не держат.

| Класс | Назначение |
|-------|-----------|
| `drawSpecter` | живой спектр; конвейер: DNL → SMA → медиана (3 точки) → скалярное произведение с χ-вектором → масштаб → линии/гистограмма. После отрисовки вызывает `onCompMedCalculated` (→ `AppViewModel.updateCompensatedDose`) |
| `drawHistory` | исторический спектр, тот же `SpectrumPlotRenderer`, без компенсации дозы и калибровки |
| `SpectrumPlotRenderer` | общий `internal object`: масштабы (линейный/логарифмический), серии, отрисовка |
| `drawCursorBase` | общий базовый класс курсоров: отдельный bitmap, вертикальная линия, подпись канал/кэВ, изотоп из `IsotopeCatalog`, расчёт активности; окно пика `PEAK_RESOLUTION_CHANNELS = 30` |
| `drawCursor`, `drawHistoryCursor` | курсоры над `drawSpecter` / `drawHistory` |
| `drawDozimeter` | гистограмма 512 значений дозиметра + SMA |
| `drawSGramm` | спектрограмма (чтение `SpectrogramBuffer`, перерисовка по `updates`) |
| `drawLogs` | журнал приложения (`AppLogStore.toHtml`) и аппаратный журнал (`updateLogs`) в `TextView` через HTML, не Canvas |
| `drawExmple` | превью цветов графика на экране настроек |
| `GraphColorDefaults` | `GraphColors.spectrum / background`: пользовательские цвета либо ресурсы темы |
| `buttonColor` | утилиты работы с ARGB-цветом (используется `setSpecterColor`) |

### SpectrogramBuffer
Кольцевой буфер `ROWS = 2048` × `COLS = 1024`, владелец — `AppViewModel`. Строка — дельта спектра между
кадрами, свёрнутая до 1024 колонок; каналы до `rejectedChannels` в сумму не входят. Память (~16 МБ)
выделяется при первой записи. `updates: SharedFlow<Unit>` сигнализирует о новой строке. Строка пишется
только при `spectrogramActive`, `deviceReady` и наличии `delta` (для первого кадра, смены разрешения и
кадров без спектра строки нет).

### DNL и мощность дозы по спектру
- `DnlCorrector` — коррекция дифференциальной нелинейности АЦП; применяется только к спектрам из 4096 каналов
  (`PERIOD = 64`); хранит накопленный скорректированный спектр, сбрасывается при смене разрешения.
  Включается флагами `spectrumDisplay.dnlEnabled` / `historyDisplay.dnlEnabled`.
- `DoseCalculator.calculateH10Dose[Safe]` — `Σ chi[i]·spectrum` по 1024 бинам (спектр 2048/4096 сворачивается);
  `chiVectorOrg` загружается из Room при выборе детектора. `drawSpecter` считает компенсированную мощность
  дозы, когда калибровка прибора задана (старшие коэффициенты полинома не нулевые), и передаёт её в
  `AppViewModel`; значение обновляется, только пока вкладка спектра рисует кадры.

## 9. Энергетическая калибровка

- `EnergyCalibration` — неизменяемый полином `E = a·x⁴ + b·x³ + c·x² + d·x + e`, `x` — канал, приведённый к
  шкале 4096 (`×4` для 1024, `×2` для 2048). Строится из `HardwareConfigValues.energyCalibration()`.
  `channelToEnergy`, `energyToChannel` (бинарный поиск), `isCalibrated`.
- `energyCalculator` — подгонка полинома по точкам «канал — энергия» (Apache Commons Math
  `PolynomialCurveFitter`); требует ровно `degree + 1` точек. Экземпляр живёт в `AppViewModel`.
- `IsotopeCatalog` — зашитый справочник γ-линий; `find(energyKev)` ищет линию в пределах ±3 кэВ.

### Автокалибровка
- `AutoCalibrator` — чистая расчётная логика поиска пиков Ra-226 (без UI и без обращения к прибору).
- `AutoCalibrationController` — корутинная машина фаз поверх `AutoCalibrator`: режимы `PRIMARY`,
  `HV_AND_COMPARATOR`, `POLYNOMIAL_ONLY`, отдельный подбор компаратора; публикует `State` (`StateFlow`),
  отменяется `cancel()`.
- `AutoCalibrationHost` — интерфейс связи контроллера с приложением: `activeConfig`, `writeConfig`
  (с подтверждением), `sendCommand`, `spectrumCopy`, `isSpectrometerRunning`, `getString`.
  Реализацию создаёт `SettingsFragment.launchControllerProcedure` поверх `AppViewModel`.

Подробности алгоритма — в [AutoCalib_PeakDetection_Math.md](AutoCalib_PeakDetection_Math.md).

## 10. База данных Room

`AppDatabase` (`dosimeter.db`, версия 3, `exportSchema = true`, `fallbackToDestructiveMigration`),
singleton `AppDatabase.getDatabase(context)`; TypeConverter `DatabaseConverters` (`DoubleArray` ↔ BLOB, LE).
Доступ через `DosimeterDao` (все методы `suspend`, кроме `getActiveTracksFlow`).

```
tracks          id PK, name, created_at, is_active, is_hidden, cps2urh      индекс is_active
track_details   id PK, track_id FK→tracks.id (CASCADE), latitude, longitude, accuracy,
                cps, altitude, speed, magnitude, timestamp                  индексы track_id, timestamp, (latitude, longitude)
detectors       id PK, name, changeAt, chiVector BLOB (1024 double), curActive
```

- Активным (`is_active = 1`) должен быть один трек; `deactivateAllTracks` + `activateTrack`.
- `cps2urh` — коэффициент CPS→мкР/ч, сохранённый при создании трека.
- `DetectorType` (файл `detecrorType.kt`) переопределяет `equals/hashCode` для `chiVector`.
- Активный детектор переключается одним запросом `activateDetector` (`CASE`).
- Поля `is_hidden` и `getActiveTracks` (выборка не скрытых) используются при инициализации треков.

## 11. GPS, карта и треки

- `ContinuousLocationManager` (`gpsLocation.kt`) — обёртка над `FusedLocationProviderClient`:
  `PRIORITY_HIGH_ACCURACY`, интервал 5 с, `startLocationUpdates` / `stopLocationUpdates`; утилиты
  `haversineDistance`, `calculateZoomLevel`, `calculateZoomFromDiagonal` (zoom по проекции Меркатора).
- `BluZMapFragment` — Yandex MapKit: жизненный цикл `MapKitFactory.onStart/onStop` + `mapView.onStart/onStop`
  в `onStart/onStop` фрагмента; ночной режим карты = тема приложения; треки выбираются, создаются,
  переименовываются и удаляются через `AppViewModel`.
- Отрисовка трека (`redrawtMap`): `displayedPoints` с ненулевыми координатами; 32 цвета палитры
  (`trackPointColors`), индекс = `31 · (cps − min) / (max − min)` по положительным CPS трека; точки с `cps = 0` —
  чёрные. Живые точки (`addLiveTrackPoint`) красятся по порогам L1/L2/L3 активной конфигурации
  (индексы 0, 15, 20, 31). Маркер «моё местоположение» — крест и круг точности.
- Запись трека: в активном приложении точку вставляет `MainActivity.recordTrackPoint` на каждый кадр
  (`AppViewModel.insertTrackPoint`); при выходе — `BleMonitoringService`.
- Экспорт трека (кнопка на карте): формат `appSettings.trackExportFormat` — KML (шаблоны `res/raw/track_*.kml`,
  цвета палитры в порядке AABBGGRR) или CSV (`res/raw/track_*_csv.csv`; значение `TrackExportFormat.GPX`
  соответствует CSV-файлу, подпись кнопки — «CSV»). Папка `Documents/BluZ/`.

## 12. Фоновый сервис

`BleMonitoringService` (`bgService.kt`, foreground, `foregroundServiceType="location|connectedDevice"`)
пишет трек, пока приложение закрыто.

- Запускает `MainActivity.performExit()`, если идёт запись трека (`track.recordingTrackId != null`),
  адаптер включён и есть разрешения. Перед стартом пишет в `app_state`: `device_mac`, `current_track_id`,
  `cps_2_doze`. После `startForegroundService` вызывается `connectionController.stop()` и
  `finishAndRemoveTask()`.
- Не подключается по GATT: сканирует эфир с фильтром по MAC (`SCAN_MODE_LOW_LATENCY`) и берёт CPS из
  manufacturer data с companyId `0x0030` (первые 4 байта — `uint32` LE).
- Для каждого пакета (`saveToTrack`) пишет `TrackDetail`: координаты (`getLastKnownLocation`, иначе
  `getCurrentLocation` с таймаутом 10 с), CPS, магнитное поле (модуль вектора, среднее по 20 измерениям
  магнитометра), через `DosimeterDao.insertPoint`. Обновляет уведомление (CPS, доза в единицах из
  `device.properties` ключ `UnitsMess`, магнитное поле, RSSI).
- Скан перезапускается каждые 5 минут. Канал уведомлений `ble_monitor_silent` (`IMPORTANCE_LOW`),
  действие `STOP_SERVICE` в уведомлении. `onStartCommand` возвращает `START_STICKY`.
- `MainActivity.onResume` останавливает сервис, если он запущен (флаг `is_ble_service_running` +
  `ActivityManager.getRunningServices`).

## 13. Экспорт данных

- `SaveBqMon.saveSpecter(context, state, snapshot)` — формат по `appSettings.spectrumExportFormat`:
  `BQMON` → XML (`saveHistogramXML`: метаданные, время, координаты `LocationManager.GPS_PROVIDER`,
  коэффициенты калибровки, имя детектора), `SPE` → CSV `channel,counts` (`saveHistogramSPE`). Данные берутся
  из `measurements.liveSpectrum`. Файлы `yyyyMMdd_HHmmss.{xml|csv}` в `Documents/BluZ/`; нулевой спектр не
  сохраняется.
- Журнал приложения: `LogFragment` сохраняет `AppLogStore.toHtml(entries)` в `Documents/BluZ/AppLog*.html`.
- Настройки: JSON через `SettingsFile` (§6); спектры детектора (χ-вектор) загружаются из файла в
  `SettingsFragment.loadChiFile`.

## 14. Журнал приложения

`AppLogStore` — `object`, доступный из любого потока: `append(message, level)` (уровни 0 — ошибка, 1 — инфо,
2 — предупреждение, 3 — успех, 4 и 5 — отладка; запись отбрасывается, если `levelThreshold < level`),
`entries: StateFlow<List<AppLogEntry>>` (не более 2000 записей), `clear()`, `toHtml()`.
Аппаратный журнал — `AppUiState.hardwareLog` (до 50 записей из кадра).

## 15. Тема и ресурсы

- Тема `Theme.BluZ` наследует `Theme.Material3.DayNight.NoActionBar`; ресурсы ночной темы — `values-night/`,
  `drawable-night/`; цвета с префиксом `bz_`; локали `values/` (en) и `values-ru/`; `layout-land/` для
  ландшафта; шрифты Inter и JetBrains Mono (`res/font`).
- Выбор день/ночь хранит `ThemePrefs`. Поскольку `MainActivity` — `FragmentActivity`, ресурсы темы
  подключаются через `ThemePrefs.wrapContextWithTheme` в `attachBaseContext` (принудительный `uiMode`);
  `ThemePrefs.apply` (`AppCompatDelegate.setDefaultNightMode`) вызывается в `App.onCreate`. Смена темы
  применяется пересозданием Activity. `LogActivity` использует тот же механизм.
- Цвета системных баров задаются `bz_bg` и флагами `isAppearanceLight*` (`applySystemBarsForTheme`).
- Поворот: `OrientationEventListener` в `MainActivity` разворачивает корневой layout на 180° в обратном
  ландшафте.
- `appSettings.fullScreen` включает `enableEdgeToEdge()` при создании Activity;
  `graph.paddingLeft/Right` задают боковые отступы корневого layout.

## 16. Манифест и разрешения

`applicationId = ru.starline.bluz`, `minSdk 27`, `targetSdk`/`compileSdk 36`. Требуется `bluetooth_le`.

| Разрешение | Назначение |
|-----------|-----------|
| `INTERNET` | тайлы Yandex MapKit |
| `BLUETOOTH` | BLE |
| `BLUETOOTH_ADMIN` (до API 30) | BLE |
| `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT` | BLE на API 31+ |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | GPS и BLE-скан до API 31 |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | фоновая запись трека |
| `POST_NOTIFICATIONS` | уведомление сервиса |
| `READ_EXTERNAL_STORAGE` (до API 28) | файлы |

Компоненты: `App` (Application), `MainActivity` (launcher, exported), `LogActivity` (не exported, родитель
`MainActivity`), `BleMonitoringService` (не exported). Runtime-запрос — `MainActivity.checkAndRequestPermissions`
(геолокация, уведомления на API 33+, BLE-права на API 31+, чтение хранилища до API 29).
`ConnectionController` получает `permissionsGranted` по `hasPermissions()`: на API 31+ это
`BLUETOOTH_SCAN` + `BLUETOOTH_CONNECT`, ниже — `ACCESS_FINE_LOCATION`.

## 17. Последовательность запуска

```
App.onCreate()
  ├─ installCrashLogHandler()
  ├─ ThemePrefs.apply(ThemePrefs.isDayTheme(this))
  ├─ MapKitFactory.setApiKey(BuildConfig.MAPKIT_API_KEY)
  └─ MapKitFactory.initialize(this)

MainActivity.attachBaseContext()      ThemePrefs.wrapContextWithTheme
MainActivity.onCreate()
  ├─ setContentView, системные бары, ViewPager2 + NumberAdapter, ссылки на статус-полосу
  ├─ lifecycleScope: AppDatabase → appViewModel.observeDetectorDao(dao) → initializeTracks()
  ├─ checkAndRequestPermissions()       → connectionController.setPermissionsGranted
  ├─ setupNavigation()
  ├─ bluetooth.macAddress = appSettings.selectedDeviceAddress; fullScreen; отступы
  ├─ appViewModel.observeBle(bluetooth); setStatusClockPage
  ├─ observeStatusStrip(); observeFrameSideEffects(); подписка на macMissing
  └─ connectionController.start()       (последним: MAC и права уже заданы, подписки готовы)

MainActivity.onResume()               стоп фонового сервиса, если он запущен
```

`AppViewModel` создаётся при первом обращении (`by viewModels()`): читает `AppPreferences`
(`loadAppSettings`, `loadActiveHardwareConfig`), выставляет `AppLogStore.levelThreshold` и рассчитывает
начальный `DoseDisplayState`.

## 18. Сборка (кратко)

Gradle-проект `BluZ/Android/BluZ_LPM`, модуль `:BluZ`; зависимости — `gradle/libs.versions.toml`; Room через
`kapt`; ключ MapKit и параметры подписи читаются из `local.properties` в корне проекта (`MAPKIT_API_KEY`,
`KEYSTORE_*`), ключ попадает в `BuildConfig.MAPKIT_API_KEY`. Типы сборки `debug`, `releaseTest`, `release`;
ABI split — только `arm64-v8a`. Подробности сборки — в [README.md](README.md) и
[DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md).
