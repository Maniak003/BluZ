# План перехода GO на MVVM и инвентаризация данных

Статус: рабочая инвентаризация, актуализирована по исходникам 2026-12-04. Описано 10 доменных срезов; во всех 7 Fragment-файлах модуля нет прямых `GO.` ссылок. **Итоговая цель — полное удаление `GO`**: его данные уходят в ViewModel/state, UI-ссылки — во фрагменты, инфраструктура (BLE, таймер, контекст) — в `App`/владельцев. Оценка оставшейся работы — в разделе «Остаток работ по GO» ниже.

Прогресс реализации (2026-12-04):
- Этап 1 частично: при старте грузятся `activeConfig` + `draft`, `initialization = READY`.
- Application log: process-scoped `AppLogStore` (`entries: StateFlow`, `levelThreshold`, `append`, `clear`, `toHtml`) — единственный источник; в `AppUiState` копии нет. `LogFragment` собирает `AppLogStore.entries` напрямую; `GO.appLogBuffer`/`appLogLevel` удалены.
- Единицы дозы: `toggleDoseUnits` только через ViewModel/`AppSettings`, обёртка в `MainActivity` удалена; `bgService` читает единицы из `device.properties`.
- Конфигурация прибора: подтверждение записи через `configWriteResults`/`writeHardwareConfigConfirmed`; `activeConfig` меняется только по initial handshake и подтверждённой записи; `AutoCalibrationController` не пишет `GO.prop*` (работает через `AutoCalibrationHost`), состояние публикуется в `AppUiState.calibration`.
- Треки: возвращён подход с разовой загрузкой точек (`getPointsForTrack`) и добавлением новых в памяти; подписка на Room Flow и вычисление `recordingTrackId` из `app_state`/`getRunningServices` **откатаны** — поведение выбора трека не менялось.
- Графики (коммит `c7d287c`): `drawHistory`, `drawDozimeter` и превью цветов `drawExmple` рисуют из `AppSettings.graph` (`GraphColors`, тип графика, окно SMA, отбрасываемые каналы, padding) и `HistoryDisplayState`; общие дефолты цветов — `GraphColorDefaults.kt`. Из `GO` удалены `Color*` (кроме курсорных), `specterGraphType`, `rejectChann`, `windowSMA`, `xZoom*`, `padding*`, флаги `drawDozObjectInit`/`drawObjectInitHistory`/`exampleObjectInit`/`initDOZ`, мёртвые `saveAppConfigToPreferences`/`saveAllConfigToPreferences` и связанные ключи.
- Вызовы application log: все продюсеры (`BluetoothInterface`, `MainActivity`, `globalObj`, `LogFragment`) пишут напрямую в `AppLogStore.append`; обёртка `drawLogs.appendAppLogs` удалена, у `drawLogs` остаётся только рендер hardware log.
- Снимки спектров: `liveSpectrum`/`historySpectrum` перенесены из `AppUiState` в `MeasurementState`; `SpectrumSnapshot` несёт `acquisitionTimeSeconds` и `pulseCount`, обновляющиеся атомарно с массивом (раньше `measurements.spectrometerTimeSeconds/Pulses` перезаписывались любым кадром). Для истории оба поля всегда 0: в протоколе нет её времени (байты 86..93 кадра — данные живого спектра), расчёт активности на курсоре истории при 0 показывает только имя и энергию. Ждёт правки прошивки.
- Не сделано: см. «Остаток работ по GO» — рендерер курсора, флаги init остальных рендереров, hardware-конфиг/энергетическая калибровка в BLE и `SaveBqMon`, BLE-инфраструктура и таймер, `mainContext`, UI-ссылки Activity, детектор/DAO, мёртвые legacy-показания в `globalObj`.

## Остаток работ по GO (срез 2026-12-04)

**Масштаб.** В коде осталось около 490 обращений `GO.` (было около 600 до этапа с графиками): примерно 283 вне `globalObj.kt` и 206 внутри него. `globalObj.kt` — 1239 строк. Вне `globalObj`: `BluetoothInterface` 100, `MainActivity` 82, `drawCursor` 26, `SaveBqMon` 25, `App` 17, `intervalTimer` 11, `AutoCalibrator` 7, `BleViewState` 4, остальные файлы — по 1–2.

Прямых `GO.` во фрагментах нет, поэтому оставшаяся работа лежит в Activity, BLE-слое, рендерерах и самом `globalObj`. Группы ниже упорядочены по предлагаемой очерёдности. Размер — ориентировочное число коммитов в стиле предыдущих; детальная раскладка по файлам не строилась.

| № | Группа | Что осталось (обращения) | Чем заменить | Риск | Размер |
|---|---|---|---|---|---|
| 1 | Рендерер курсора и init-флаги | **Курсор сделан:** `drawCursor` получает рендерер спектра и провайдеры цвета/`enrgCalc`/изотопа/окна разрешения (как `drawHistoryCursor`), `GO.drawCURSOR`, `xPosition`, `drawCursorObjectInit` удалены; провайдеры в `App` пока читают `GO.enrgCalc/findIsotop/realResolution/ColorActiveCursor` — уйдут с группами 4 и 7. Осталось: флаги `drawObjectInit`, `drawCursorObjectInit`, `drawSGinit`; регистрация `GO.draw*` в `App.onCreate` | Провайдеры/параметры, как уже сделано для `drawHistoryCursor`; явный `init(forceRecreate)` вместо флагов; рендереры доступны только через `App` | Средний: меняется расчёт изотопа/активности, нужна проверка на устройстве | 2 |
| 2 | ~~Вызовы application log~~ | Сделано: прямой `AppLogStore.append`, обёртка `appendAppLogs` удалена | — | — | 0 |
| 3 | ~~Данные измерений в `GO`~~ — сделано: `messTm`, `spectrometerTime`, `spectrometerPulse`, `PCounter`, `specterRunning`, `historyTime`, `compMED`, `specterType` удалены; `SaveBqMon.saveSpecter(state)` и `drawLogs.updateLogs(time)` получают данные параметром, `drawCursor`/`drawHistoryCursor` — полями из state во фрагментах; мёртвые `showStatistics`/`applyDoseReadouts`/`updateHistoryReadouts`/`applySpecterButton` удалены. Исходная запись: | `messTm`, `spectrometerTime`, `spectrometerPulse`, `PCounter`, `specterRunning`, `historyTime`, `compMED`, `specterType` (читатели: `SaveBqMon`, `drawLogs`, `drawCursor`, `calculateDose`, `AutoCalibrationController`, `MainActivity`, `App`) | `MeasurementState`/`SpectrumSnapshot`; `SaveBqMon` получает снимок параметром от ViewModel | Средний: экспорт спектра/истории | 1–2 |
| 4 | Конфигурация прибора и энергетическая калибровка | `GO.prop*`, `aqureValue`, `sampleTime`, `spectrResolution`, `propCoef4096A..E` (`BluetoothInterface` собирает legacy-конфиг из `GO.prop*` в строках ~896–992; `MainActivity` инициализирует `enrgCalc`); `enrgCalc` читают `drawCursor`, `AutoCalibrator`, `App`, `globalObj`; `realResolution` | `activeConfig` из state как единственный источник; `energyCalculator` создаётся из него (владелец — ViewModel или `App`); `sendConfig` принимает конфиг параметром | Высокий: затрагивает запись настроек в прибор | 2 |
| 5 | BLE-инфраструктура и таймер | `BTT` ×16, `tmFull` ×6, `needTerminate` ×5, `oneShotBLETimer`, `startBluetoothTimer`, `initBT`, `deviceReady` ×4, `LEMAC` ×6, `whVersInfo`, `propCfgBLEDeviceName`, `allPermissionAccept`, `intervalTimer` (11), `BleViewState` (4); `BluetoothInterface` ещё трогает `GO.scanButton` (View) | `BluetoothInterface` у `App`/координатора; MAC — `AppSettings.selectedDeviceAddress`; `deviceReady` — `state.connection`; кнопка скана обновляется из state во фрагменте; таймер не читает `GO` | Высокий: переподключение, жизненный цикл, разрешения | 2–3 |
| 6 | Контекст и UI-ссылки | `mainContext` ×25 (`BluetoothInterface` 18, `AutoCalibrator` 5, `SaveBqMon` 2, `MainActivity` 5, `propControl` 1); `viewPager`, `adapter`, `btnSpecterSS`(+init), `indicatorBT`, `txtStat1..3`, `txtCompMED`, `radClrs/impArr/impBLACK` | `applicationContext`/`Context` параметром; `viewPager`/`adapter` — локально в `MainActivity`; цвета/иконки карты — рядом с картой | Низкий–средний | 1–2 |
| 7 | Детектор, DAO, трек, изотопы | `dao` ×4, `currentDetector`, `curretnDetectorName` ×5, `loadIsotop`/`findIsotop`/`isotopList` | Detector/track state и репозиторий в ViewModel; изотопы — отдельный каталог (чистая логика, не state); `AppDatabase.dao` без `GO` | Средний | 1–2 |
| 8 | Мёртвый код и удаление `GO` | Цепочка `showStatistics`/`applyDoseReadouts`/`updateHvActual`/`updateHistoryReadouts`/`updateSpecSubtitle`/`formatClock`/`formatDoseScaled`, поля `bz*`, `txt*`, `HW*`, `cb*/rb*/edit*`, `createRainbowColors`; остатки `readConfigParameters`/`saveHardwareConfigToPreferences`; сам объект `GO` | Удалить после проверки, что вызывающих нет (`showStatistics` вызывается из `MainActivity` в двух местах, `bz*` вне `globalObj` нигде не привязываются); обновить `ARCHITECTURE.md` | Низкий, но проверять перед удалением | 1–2 |

**Итого:** ориентировочно 12–17 коммитов; группы 4 и 5 содержат больше половины риска, остальные в основном механические. Группы 2, 3, 6 и 8 можно делать независимо; 1 стоит делать вместе с 4, потому что `drawCursor` зависит от `enrgCalc`.

**Что учесть при переносе:**
- Ключи `device.properties` и `bz_ui_prefs` не менять и не терять: после удаления `GO` их читает/пишет только `AppPreferences`/`propControl`.
- `GO.xPosition` нигде не записывается, поэтому курсор спектра сейчас считает канал с нулевым смещением; при переносе брать `spectrumDisplay.horizontalOffset` и проверить это поведение.
- `BleMonitoringService` — отдельный BLE-сценарий; в коде он ссылается на `GO.currentTrck`/`GO.trackIsRecordeed` только в комментариях. Не связывать его с основным GATT-потоком.
- `configWriteResults` не хранит повторные значения: пропущенное событие может повесить `writeHardwareConfigConfirmed`; кадр-подтверждение делает два `_state.update`. Проверить при переносе группы 4.

**Проверки, не выполнявшиеся:** запуск на устройстве (смена спектра/истории, возврат из фонового сервиса на вкладку дозы, превью цветов в настройках, расчёт изотопа курсором, запись конфигурации и автокалибровка), unit-тестов для новых путей нет.

## Цель и правила

Цель миграции: все данные, которые отображает приложение, доступны UI из состояния ViewModel. UI не читает отображаемые значения из `GO`, BLE-классов, DAO или графических объектов и не обновляет отображение по отдельному сигналу `frameApplied`.

Модель состояния содержит только данные: числа, строки/enum, immutable data class, коллекции и при необходимости снимки массивов. В ней не должно быть `View`, `Context`, `Activity`/`Fragment`, `MapView`, `BluetoothInterface`, DAO, draw-объектов или ссылок на Android-компоненты.

Правила владения:

1. У каждого отображаемого значения есть один авторитетный источник и понятные писатели.
2. Входящие данные прибора меняют состояние через один путь: разобранный кадр -> ViewModel/state -> UI.
3. UI только читает состояние и отправляет действия. Временный ввод формы может жить локально в UI, пока пользователь редактирует его; после подтверждения UI отправляет действие владельцу данных.
4. После инициализации state owner данные в `GO` больше не записываются ни из BLE, ни из persistence, ни из ViewModel. Старые Views переводятся с замороженных полей `GO` на state по одной; обратной и прямой синхронизации `GO <-> ViewModel` нет.
5. Значения из настроек приложения, желаемая конфигурация прибора и фактическая конфигурация из BLE-кадра должны быть различимы.

## Долгоживущие настройки и кэш прибора

- Все подтверждённые пользовательские настройки долговечны и переживают завершение процесса: единицы, цвета, параметры графиков, форматы, фильтры, MAC, тема, уровень логирования и настройки прибора. UI-черновик незавершённого ввода может быть локальным, но после подтверждения/сохранения значение сразу попадает в durable storage.
- Конфигурация прибора сохраняется как durable `activeConfig`: это набор значений, который приложение использует для отображения и расчётов, в том числе для доступных кэшированных данных.
- `activeConfig` обновляется при успешной явной записи настроек пользователем, успешном применении автокалибровки, будущем импорте либо при начальной авторитетной синхронизации конфигурации с прибором во время BLE handshake. Последний случай нужен, потому что настройки могли быть изменены с другого смартфона.
- Обычные последующие BLE frames, telemetry, RSSI и reconnect сами по себе `activeConfig` не меняют. При необходимости прочитанная из них конфигурация хранится отдельно в `HardwareConfigState.latestObserved`; она не подменяет активную конфигурацию. Статус BLE также хранится отдельно от активной конфигурации.
- При успешной записи прибора `activeConfig` обновляется из подтверждённых значений/ответа; при отказе или отмене сохраняется прежний. Настройки приложения, желаемая конфигурация и активная конфигурация могут быть разными группами данных, но каждая сохраняемая группа долговечна.
- Сохранение конфигурации прибора не означает автоматическое сохранение больших измерительных массивов. Если требуется восстановление спектра/истории после завершения процесса, их persistence нужно определить отдельно; renderer-кэш Bitmap не является таким хранилищем.

Текущий код загружает сохранённые `prop*` до подключения. Первый frame после handshake помечается `initialConfiguration` и вызывает `applyCurrentHardwareConfigSnapshot()`; это допустимая авторитетная синхронизация, которая учитывает возможные изменения с другого смартфона. Та же функция вызывается при `pending != null` после ожидаемой записи. При миграции сохранить эти два разрешённых источника обновления `activeConfig`, но не вызывать persistence от последующих обычных кадров.

## Текущее устройство по коду

### Основной BLE прибора

- `MainActivity` читает настройки через `GO.readConfigParameters()`, создаёт `GO.BTT` и вызывает `GO.startBluetoothTimer()`.
- `intervalTimer.MyTimerTask` примерно каждые 10 секунд проверяет подключение. Если соединения нет, вызывает `GO.BTT.destroyDevice()` и `GO.BTT.initLeDevice()`; при соединении проверяет handshake.
- `BluetoothInterface` управляет GATT, собирает/декодирует кадры и публикует `status: StateFlow<BleStatus>`.
- В `BluetoothInterface.processDeviceFrame()` текущий `DeviceFrame` применяется прямо к `GO` и к массивам draw-объектов. После этого публикуется `frameApplied: SharedFlow<Unit>`.
- `DeviceViewModel.observeBle()` независимо слушает статус и `frameApplied`, но на событии читает телеметрию, массивы и лог обратно из `GO`, затем создаёт `DeviceUiState`.
- `MainActivity.observeDeviceFrames()` тоже слушает `frameApplied` и сам обновляет UI из `GO`. Следовательно, сейчас имеются два UI-потребителя одного сигнала и нет потока `DeviceFrame -> ViewModel -> UI`.
- `frameApplied` несёт только `Unit`, не сами данные кадра. Подписчик вынужден перечитывать изменяемый глобальный объект.

### Второй BLE-сценарий

`BleMonitoringService` использует собственные `BluetoothAdapter`/`BluetoothLeScanner`, сканирует рекламу устройства, получает CPS, GPS, RSSI и магнитное поле и записывает `TrackDetail` в базу. По текущему коду это отдельный сценарий фоновой записи трека, не владелец GATT-соединения основного дозиметра. Это различие сохранить при проектировании; не объединять два BLE-сценария по одному лишь названию.

### Расхождение с архитектурной документацией

`Android/BluZ_v2/ARCHITECTURE.md` описывает поток `deviceFrames -> DeviceViewModel -> MainActivity` и применение кадра к `GO` из Activity. Это не совпадает с текущей реализацией проверенных файлов: сейчас `BluetoothInterface` применяет кадр к `GO` внутри `processDeviceFrame()` и публикует `frameApplied: SharedFlow<Unit>`. Документацию архитектуры следует актуализировать после согласования целевого потока, не использовать её как подтверждение текущего поведения.

## Первая инвентаризация отображаемых данных

Статус «частично»: перечислены подтверждённые группы и основные точки записи. Детально разобраны десять срезов: девять перечисленных ниже групп и добавленный срез трека/карты. Отдельно проверен визуальный перенос всех семи Fragment-файлов; отсутствие прямых `GO.` ссылок не означает, что все источники и renderer-зависимости уже переведены на ViewModel.

| Группа данных | Состав/примеры | Текущий источник и писатели | Текущие читатели | Целевой владелец состояния |
|---|---|---|---|---|
| BLE-соединение | Disconnected/Connecting/Connected/Error, RSSI, готовность/handshake | `BluetoothInterface.status`; `GO.deviceReady`, `GO.Current_RSSI`; таймер управляет реконнектом | `MainActivity.observeBleStatus()`, `DeviceViewModel`, Settings и другие обработчики действий | Состояние BLE в ViewModel; команды подключения/реконнекта остаются у BLE-координатора |
| Телеметрия дозиметра | Импульсы за последнюю секунду, cumulative average since counter reset, total pulses/time, температура, напряжение, overload, alarm и режим спектрометра | `BluetoothInterface.processDeviceFrame()` записывает в `GO.PCounter`, `pulsePerSec`, `cps`, `messTm`, `tempMC`, `battLevel`, `overloadFlag`, `specterRunning`, `inhibitAlarm` | `DeviceViewModel`, `MainActivity.applyFrameToUi()/restoreStatusStripFromState()`, `GO.showStatistics()/applyDoseReadouts()`, Spectrum/Dose/History UI | `MeasurementState.totalPulses`, `cp1s`, `totalTimeSeconds`, `totalAvgCps` и остальные поля из `DeviceFrame` |
| Данные графиков и журнала | Dosimeter series, spectrum, history, log entries, frame type/resolution | BLE-код копирует данные кадра в `GO.drawDOZIMETER`, `GO.drawSPECTER`, `GO.drawHISTORY`, `GO.drawLOG`; `DeviceViewModel` копирует часть этих буферов в `DeviceUiState` | draw-классы и экраны графиков; ViewModel содержит копии | Модель состояния содержит снимки/данные для отображения; графические компоненты получают данные и размеры View отдельно, без владения источником истины |
| Аппаратная конфигурация | Пороги, HV, comparator, коэффициенты, разрешение, параметры спектрометра | `DeviceFrame.hardwareConfig` обновляет `GO.HW*`; начальная авторитетная конфигурация и подтверждённая запись копируются в `GO.prop*` и persistence. Settings/автокалибратор меняют желаемые `GO.prop*` перед явной записью | Settings, `AutoCalibrationController`, вычисления дозы/энергии и subtitle; сохранённые `prop*` читаются до BLE-ответа | Durable `activeConfig`, используемый отображением/расчётами; менять при начальной авторитетной синхронизации, успешной явной записи/автокалибровке или импорте. Обычные frames его не перезаписывают |
| Настройки приложения | MAC, единицы, цвета, zoom/padding, формат файлов, SMA, log level, battery percent, detector id и др. | `GO.readConfigParameters()` читает `device.properties`; Settings меняет `GO` и сохраняет; некоторые экраны пишут SharedPreferences напрямую | Settings, MainActivity, Spectrum/Dose/draw-код | `AppSettings` в состоянии; единственный владелец обновления и persistence. Существующие ключи/формат сохранить |
| Производные показания | Доза и единицы, погрешность, alarm level/status, реальные HV, подписи и subtitle | Вычисляются сейчас в `GO.applyDoseReadouts()`, `GO.updateHvActual()`, `GO.updateSpecSubtitle()` и UI-коде, часто с прямой записью в TextView | StatusStrip, Spectrum, Dose, Settings | Чистые функции из входных данных/настроек; результат хранить в state только если это упрощает общий рендер, UI-текст и ресурсы формирует UI |
| Калибровка | Фаза, прогресс, prompt, итог/ошибка | `AutoCalibrationController.state: StateFlow<State>`; контроллер меняет состояние, `SettingsFragment` реагирует | Прогресс- и result-диалоги в Settings | Уже отделённый поток данных; оставить controller state как модель отображаемого процесса, Fragment должен только отображать/отправлять resolve/cancel/apply |
| Детектор | ID/имя, chi-вектор, выбранный детектор | Room DAO, SettingsFragment и MainActivity; часть текущего выбора хранится в `GO.currentDetector/curretnDetectorName`, chi vector также в `DoseCalculator` | Settings, дозовый расчёт, спектральная обработка | Состояние выбранного детектора отдельно от большого chi-вектора/алгоритмического ресурса; уточнить пользователей и правила загрузки |
| Трек и карта | Активная запись, ID/имя трека, точки, GPS, RSSI/CPS/магнитное поле, выбранный трек | Foreground track state/CRUD и BLE-точки идут через `AppViewModel`; `BleMonitoringService` независимо пишет точки через DAO; MapKit хранится во Fragment | `BluZMapFragment` читает `AppUiState.track`; service продолжает писать Room напрямую | Foreground UI переведён на data-only `TrackState`; MapKit остаётся UI-ресурсом. Наблюдение за Room/service ещё требуется |
| Логи/сообщения | Буфер логов, уровень логирования, строки журнала из устройства | `GO.drawLOG`, `GO.appLogBuffer`, BLE-обработчики | Log screen, разные UI-компоненты | Состояние отображаемых записей/уровня; логгер и накопитель определить отдельно, не хранить TextView |
| UI-only состояние | View-ссылки, pager, focus, draw-init флаги, кнопки, seekbar, bitmap/map objects | `GO` и Fragments/Activity | UI и draw-классы | Не переносить как доменные данные. View-local transient state остаётся в UI; только действительно восстанавливаемые пользовательские настройки/выборы входят в data state |

### Срез 1. StatusStrip и показания устройства

Проверены `MainActivity.observeBleStatus()`, `observeDeviceFrames()`, `applyFrameToUi()`, `restoreStatusStripFromState()`, `applyBtRssi()`, `applyBatteryDisplay()` и `BluetoothInterface.onReadRemoteRssi()` / `processDeviceFrame()`.

| Отображение | Текущее значение | Кто меняет сейчас | Когда/как UI читает | Целевое поле состояния |
|---|---|---|---|---|
| BLE-точка и иконка | `BluetoothInterface.status` | GATT callback меняет `status` | `MainActivity.observeBleStatus()`; на успешном кадре `applyFrameToUi()` принудительно ставит connected-цвет | `bleStatus`; цвет/иконка вычисляются при рендере |
| RSSI | `GO.Current_RSSI`, sentinel `-400` | `BluetoothInterface.onReadRemoteRssi()`; Activity сбрасывает значение при любом статусе, кроме Connected | `applyBtRssi()` при смене статуса и после каждого кадра; цветовые пороги тоже в Activity | `rssiDbm: Int?`; null означает «нет данных» |
| CPS за последнюю секунду | `GO.pulsePerSec` | Каждый `DeviceFrame` в `processDeviceFrame()` | Текст обновляется в `applyFrameToUi()` и при восстановлении Activity; цвет зависит от `overloadFlag` | `MeasurementState.cp1s` |
| Перегрузка и фон полосы | `GO.overloadFlag` | Каждый `DeviceFrame` | `applyFrameToUi()` и восстановление Activity выбирают цвет текста CPS и фон StatusStrip | `overload: Boolean`; цвета производны при рендере |
| Температура | `GO.tempMC` | Каждый `DeviceFrame` | `applyFrameToUi()` и восстановление Activity форматируют округлённое значение в °C | `temperatureC: Float` |
| Батарея | `GO.battLevel` плюс `GO.showBatteryPercent` | Напряжение приходит в `DeviceFrame`; флаг читается из настроек и меняется переключателем Settings | `applyBatteryDisplay()` после кадра/восстановления; отдельное действие Settings перерисовывает из кэшированного напряжения; цвет зависит от напряжения | `batteryVoltage: Float`, `showBatteryPercent: Boolean`; текст и цвет производны |
| Часы | `GO.messTm`, `GO.spectrometerTime`, pager и флаги показа секунд | Времена приходят в кадре; pager/режим секунд меняются UI | `GO.showStatistics()` после кадра и при восстановлении выбирает источник по активной вкладке; для истории StatusStrip clock не обновляется | Времена прибора в device state; выбранный режим/страница отдельно; форматирование в UI |
| Индикатор тревоги | `GO.inhibitAlarm` | Каждый `DeviceFrame` | `applyFrameToUi()` и восстановление Activity меняют visibility alarm icon | `alarmInhibited: Boolean` |

**Текущая последовательность:** полный кадр сначала копируется в `GO` в `BluetoothInterface.processDeviceFrame()`, затем `frameApplied(Unit)` запускает Activity-рендер. Параллельно `DeviceViewModel` обрабатывает тот же сигнал и копирует значения из `GO` в `DeviceUiState`, но StatusStrip пока не подписан на этот state. При создании Activity `restoreStatusStripFromState()` синхронно читает кэш `GO` (если напряжение уже получено), чтобы не ждать следующий кадр.

**Целевой контракт этого среза:** ViewModel принимает `DeviceFrame` и BLE status, обновляет device state; StatusStrip отображается только из collected state. `rssiDbm` обновляется отдельным событием RSSI, а при disconnected/error сбрасывается в null. Подготовка текста, пороги цвета и выбор часов остаются чистым форматированием/логикой UI из данных состояния. Восстановление после поворота выполняется повторной отрисовкой последнего state, без отдельного чтения `GO`.

**Проверить при реализации:** как именно получать/запрашивать RSSI (в коде комментарий говорит «на каждом успешно собранном BLE-фрейме», callback — `onReadRemoteRssi`; подтвердить место запуска `readRemoteRssi()`); требуется ли StatusStrip показывать статус `InitBLE` отдельно от disconnected; какие экраны/режимы должны показывать часы и какую временную шкалу.

### Срез 2. Показания дозы и уровень тревоги

Проверены `GO.applyDoseReadouts()` / `cpsToMicroR()`, вызовы из `MainActivity`, binding и click handlers в `SpectrumFragment` и `DoseFragment`, а также внешние расчётные использования в `drawSpecter` и `BluZMapFragment`.

| Результат | Текущие входные данные | Текущий писатель/триггер | Текущий потребитель | Целевое представление |
|---|---|---|---|---|
| Текущая мощность или CPS | `pulsePerSec`, `propCPS2UR`, `unitsMess` | Кадр обновляет телеметрию; `toggleDoseUnits()` переключает и сохраняет единицы; `applyDoseReadouts()` рассчитывает | Spectrum hero, Dose hero, legacy `txtStat3`; `drawSpecter` также получает расчёт для окраски | Сырые входы в device/settings state; производные числовые значения в dose state либо через общий чистый calculator |
| Средняя мощность/CPS | `cps`, `propCPS2UR`, `unitsMess` | BLE кадр и пересчёт `applyDoseReadouts()` | Dose hero average и `txtStat3` | Производное значение; не дублировать как редактируемое поле |
| Средняя мощность/CPS спектрометра | `spectrometerPulse`, `spectrometerTime`, `propCPS2UR`, `unitsMess` | BLE кадр; `applyDoseReadouts()` | Spectrum average readout | Производное значение; нулевое время сейчас даёт `0.00` |
| Погрешность | `spectrometerPulse` либо `PCounter`, выбранный через `GO.viewPager.currentItem` | Пересчитывается при `applyDoseReadouts()` | Приписка к Spectrum/Dose average | Явно передавать тип/источник измерения в расчёт; не выводить выбор источника из глобального pager внутри модели |
| Уровень тревоги | `overloadFlag`, расчёт текущей дозы, `propLevel1/2/3` | Кадр и настройки; уровень рассчитывается в `applyDoseReadouts()` | Pill/title в Dose hero; пороги также используются `drawSpecter` и `MainActivity` при окраске маркеров/точек | Семантический enum/уровень (`NORMAL`, `L1`, `L2`, `L3`, `OVERLOAD`); текст, цвет и drawable выбирает UI |
| Единицы | `unitsMess` / `isSievert` | Клики по readouts вызывают `MainActivity.toggleDoseUnits()`, который меняет `GO` и напрямую сохраняет через `PP` | Spectrum, Dose, legacy line; экспорт карты использует это значение для подписи/масштаба | Поле `AppSettings`; ViewModel принимает действие смены единиц и обновляет state/persistence |

**Текущая последовательность:** `MainActivity.applyFrameToUi()` вызывает `GO.applyDoseReadouts()` после каждого кадра; `SpectrumFragment.onViewCreated()` вызывает её при binding нового View; клики по показаниям из Spectrum и Dose вызывают `MainActivity.toggleDoseUnits()`, который напрямую мутирует `GO`, сохраняет настройку и повторно рендерит View через `GO.applyDoseReadouts()`. Сама функция находится в `globalObj` и напрямую меняет TextView, подписи, цвета и status pill. `DoseFragment` связывает/отвязывает View-ссылки в `GO`; Spectrum делает то же для своих hero-полей.

**Косвенные потребители расчёта:** `drawSpecter` использует `cpsToMicroR()` и `propLevel1/2/3` при окраске спектра; `BluZMapFragment` использует `cpsToMicroR()` при экспорте трека в KML/CSV и `unitsMess` для выбора единиц. Поэтому пересчёт CPS -> доза и сравнение с порогами нельзя убирать в чисто экранный formatter или дублировать отдельно во ViewModel. Нужна общая чистая функция расчёта над переданными значениями; ViewModel публикует данные/результаты для экранов, а экспорт и draw-логика используют тот же calculator.

**Целевой контракт этого среза:** ViewModel получает device telemetry и актуальные dose settings, выдаёт числовые результаты и семантический alarm level. UI локализует/форматирует числа, рисует цвета и подписывает единицы. Изменение единиц проходит как действие ViewModel и сохраняется владельцем настроек. `viewPager.currentItem`, TextView и Android resources не являются входами модели; для выбора погрешности передаётся явный источник счётчика/режим экрана.

**Проверить при реализации:** согласовать семантику `cpsToMicroR()` (в коде результат округляется до сотых) и порядок конвертации единиц/автомасштаба; определить, какие счётчики соответствуют показателю ошибки на каждом экране; проверить поведение порогов при нулевом коэффициенте CPS->доза и синхронизацию экспортируемых треков с коэффициентом, использованным при записи.

### Срез 3. Данные живого спектра

Проверены `DeviceFrame`, декодирование в `BluetoothInterface`, применение кадра в `processDeviceFrame()`, поле `DeviceUiState.spectrumData`, рендерер `drawSpecter` и binding/перерисовка в `SpectrumFragment` и `MainActivity`.

| Данные/поведение | Текущая реализация | Текущий читатель/писатель | Целевое разделение |
|---|---|---|---|
| Снимок спектра | `DeviceFrame.spectrumData: DoubleArray?`; декодируется `SpectrumCodec` для 1024/2048/4096 каналов в зависимости от типа кадра | `BluetoothInterface.processDeviceFrame()` копирует его в `GO.drawSPECTER.spectrData`; `DeviceViewModel` после этого копирует из draw-буфера в `DeviceUiState.spectrumData` | ViewModel получает кадр напрямую и публикует data-only snapshot со значениями, разрешением и типом кадра; массив копируется на границе, если нужно исключить внешнюю мутацию |
| Тип кадра и разрешение | `frameType` и `GO.specterType`; `GO.updateHardwareConfigSnapshot()` по frame type задаёт `drawSPECTER.ResolutionSpectr` | BLE-применение кадра; ViewModel вычисляет длину массива по `frameType`; рендерер использует собственное `ResolutionSpectr` | `frameType`/resolution входят в модель спектра один раз; не выводить их параллельно из разных глобальных полей |
| Отрисовка | `drawSpecter` содержит `spectrData`, `tmpSpecterData`, рабочие массивы, bitmap/Canvas, размеры View и фильтры | `MainActivity.applyFrameToUi()` и `SpectrumFragment` вызывают `init/clearSpecter/redrawSpecter`; настройки фильтров/масштаба меняются из Spectrum UI | ViewModel владеет данными/настройками отображения; renderer получает snapshot и параметры рендера, но bitmap, Canvas, размеры и временные рабочие буферы остаются вне модели |
| Переживание пересоздания View | Экземпляр `drawSpecter` создаётся в `App` и хранит массив спектра между Activity/Fragment View; `SpectrumFragment` повторно инициализирует bitmap и рисует кэш на `onResume`/после layout | Process-scoped объект `GO.drawSPECTER` одновременно держит данные и Android `ImageView`/bitmap ресурсы | Состояние/снимок переживает View отдельно от renderer; новый View собирает актуальный state и отрисовывает его заново |

**Фактический поток:** `BluetoothInterface` декодирует спектр в `DeviceFrame.spectrumData`, затем копирует данные в `GO.drawSPECTER.spectrData`; `frameApplied(Unit)` запускает Activity, а `DeviceViewModel` повторно читает `GO.drawSPECTER.spectrData`. `MainActivity.applyFrameToUi()` перерисовывает live spectrum только при `lastFrameType in 1..3`. Дополнительно `SpectrumFragment` отрисовывает кэш при создании/возврате View, повороте и изменении параметров отображения.

**Риск текущего DeviceViewModel:** пользовательский `DeviceUiState.equals()` сравнивает для `spectrumData` и `historyData` только признак null/non-null, не содержимое массивов. `StateFlow` подавляет повторно присвоенное равное состояние; поэтому новое содержимое спектра может не попасть подписчикам, если остальные сравниваемые поля тоже не изменились. Это следует решить при прямом переходе на snapshot: не полагаться на равенство изменяемых массивов, выбрать явную семантику snapshot/version либо корректное сравнение содержимого с учётом цены больших массивов.

**Целевой контракт этого среза:** `DeviceFrame` — входной data snapshot, ViewModel преобразует его в состояние спектра без чтения `GO`/рендерера, UI подписывается и передаёт snapshot отрисовщику. Состояние содержит только данные. `Bitmap`, `Canvas`, `ImageView`, размеры инициализированного графика, фильтровые scratch-массивы и процедуры рисования не входят в ViewModel. Флаги/параметры, сохраняемые пользователем (SMA, DNL, marker, zoom, pan, тип графика/цвета), отдельно инвентаризировать как display settings, а не смешивать с содержимым спектра.

**Проверить при реализации:** является ли `spectrumData` полным актуальным спектром или дельтой для накопления; как обрабатывается хвост буфера при смене разрешения; означает ли `frameType` 0/4..6 необходимость сохранить последний live spectrum или очистить его; какие настройки графика уже персистятся и какие только process-scoped.

### Срез 4. Исторический спектр и его readouts

Проверены `NumberAdapter`, `HistoryFragment`, `DeviceFrame.historyData`, применение кадра, `drawHistory` и связанная разметка `history_layout.xml`.

| Данные/действие | Текущая реализация | Текущие писатели/читатели | Целевое представление |
|---|---|---|---|
| Исторический спектр | `DeviceFrame.historyData` для frame type 4..6; resolution 1024/2048/4096 | BLE применяет снимок: очищает `GO.drawHISTORY.historyData` и копирует данные; `HistoryFragment` вызывает `drawHistory.redrawSpecter()` | `historySpectrum` snapshot + resolution в state; renderer получает данные отдельно от bitmap/Canvas |
| Интеграл/счётчик | `GO.PCounter` | Меняется кадром дозиметра; `GO.updateHistoryReadouts()` форматирует его в `HistoryFragment` | Общая телеметрия `totalPulses`, без второй копии в history state |
| Средний CPS за период счётчика | `GO.cps`; firmware считает `pulseCounterAvg / currentTimeAvg` | Меняется кадром; `GO.updateHistoryReadouts()` выводит `%.2f`; период начинается при сбросе счётчиков | Общая телеметрия `totalAvgCps`; cumulative average, не скользящее среднее |
| Длительность истории | Сейчас `GO.messTm` | `GO.showStatistics()` форматирует в `GO.bzHistDuration`; клик переключает `GO.clockShowSecondsHist` и повторно форматирует | Отображаемое поле из device time + явный display preference для формата |
| Фильтры/разрешение | `drawHISTORY.flagDNL`, `flagSMA`, `flagMEDIAN`, `ResolutionHistory`; цвета, тип графика, SMA и rejected channels из `AppSettings.graph` (выполнено, `c7d287c`) | `HistoryFragment` передаёт `HistoryDisplayState` и `GraphSettings` в `drawHistory`; рендерер больше не читает `GO` | Настройки отображения отделить от history snapshot; scratch arrays, DNL/SMA processing и bitmap остаются у renderer/calculator |
| Запрос/очистка/сохранение | Request `sendCommand(5u)`, clear `sendCommand(8u)`, save через `SaveBqMon` | Кнопки в `HistoryFragment`; clear сейчас немедленно обнуляет локальный `GO.drawHISTORY.historyData` и перерисовывает, не ожидая подтверждённого кадра | ViewModel получает действия; явно определить clear как optimistic или ждать подтверждение/новый frame; save использует актуальный data snapshot |
| Курсор/пик | Координата касания, канал/энергия и isotope info | `HistoryFragment` передаёт touch в `drawHistoryCursor`; UI держит курсор и popup в View | Текущий touch/cursor — UI transient state; отображаемые найденные значения при необходимости могут быть data-only cursor state |

**Фактический активный экран:** `NumberAdapter.createFragment(2)` возвращает `HistoryFragment`. Он привязывает duration/integral/average и `drawHISTORY.imgView`, при создании/возврате View перерисовывает сохранённый в процессе snapshot и в `onDestroyView()` обнуляет TextView-ссылки. `MainActivity.applyFrameToUi()` обновляет историю только для `lastFrameType in 4..6` и только если `GO.bzHistIntegralValue != null`; этот guard совпадает с binding активного `HistoryFragment`.

**Legacy-путь в Spectrum:** `SpectrumFragment.BottomSwipeAdapter` содержит второй binding для history readouts и команды load/clear, но установка `specBottomPager.adapter` закомментирована. В `spectr_layout.xml` соответствующий history layer тоже не присутствует в активном FrameLayout (там только live spectrum/cursor); комментарий описывает старую схему переключения. Не считать этот adapter текущим потребителем и не объединять его с активным `HistoryFragment` при переносе.

**Замечание о времени:** `GO.historyTime` присутствует, но отображаемая длительность в `GO.showStatistics()` берётся из `GO.messTm`. Не переносить `historyTime` как источник duration без проверки его реального писателя и ожидаемой семантики.

**Целевой контракт этого среза:** кадр типа 4..6 обновляет `historySpectrum` в ViewModel напрямую, не через `GO.drawHISTORY.historyData`. `HistoryFragment` читает snapshot и общий device state, а команды запроса/очистки отправляет как действия. Рендерер хранит только технические буферы и ресурсы, не authoritative data. State должен оставаться доступен при уничтожении View и повторно отображаться при возвращении.

**Проверить при реализации:** нужен ли отдельный `historyTime` и откуда он должен поступать; как отличить «истории ещё нет» от валидного нулевого спектра; должен ли clear немедленно очищать экран до ответа прибора; кто именно может сохранять текущую историю и какой snapshot/resolution должен попасть в файл.

### Срез 5. График дозиметра

Проверены `DeviceFrame.dosimeterData`, применение кадра, `DeviceUiState.dosimeterData`, `DoseFragment` и `drawDozimeter`.

| Данные/поведение | Текущая реализация | Текущие писатели/читатели | Целевое представление |
|---|---|---|---|
| Временной ряд | `DoubleArray(512)` из кадра; описан как CPS за последние 512 секунд, старое слева, новое справа | BLE копирует в `GO.drawDOZIMETER.dozimeterData`; ViewModel копирует его в state; `drawDozimeter.redrawDozimeter()` читает массив | `dosimeterSamples` в device state; единица и порядок/временной интервал документированы как контракт кадра |
| Сглаженная линия | SMA окном 20; `dozimeterSMA` — отдельный массив renderer-а | Рассчитывается каждый redraw из `dozimeterData`; не приходит с прибора | Производная для визуализации; рабочий SMA-массив не нужен в state |
| Min/max | Автоматически находятся по 512 точкам | `drawDozimeter` напрямую записывает значения в `textMax`/`textMin` | Числовые min/max — производные данные (можно вычислять renderer/calculator); UI форматирует их, модель не хранит TextView |
| Очистка прибора | `sendCommand(3u)` при `deviceReady` | `DoseFragment`; локальный ряд не очищается сразу, обновление ожидается в последующих данных прибора | ViewModel action на сброс; состояние меняется по принятому кадру/подтверждённому результату, без скрытой мутации renderer buffer из Fragment |

**Фактический поток:** BLE декодирует 512 значений в `DeviceFrame`; `BluetoothInterface.processDeviceFrame()` копирует их в `GO.drawDOZIMETER.dozimeterData`; `DeviceViewModel` после `frameApplied` ещё раз копирует массив в `DeviceUiState`. `MainActivity.applyFrameToUi()` перерисовывает график, когда renderer инициализирован (`isInitialized`; флаг `GO.initDOZ` удалён). При создании/изменении размера View `DoseFragment` инициализирует process-scoped renderer и рисует кэшированный ряд.

**Граница данных и рендера:** `drawDozimeter` владеет `Bitmap`/`Canvas`, размерами, SMA-рабочим массивом и ссылками `dozView`, `textMax`, `textMin`; всё это не переносить в модель. В отличие от спектральных полей текущий `DeviceUiState.equals()` сравнивает `dosimeterData.contentEquals(...)`, поэтому изменение содержимого этого массива участвует в равенстве состояния. `DoseFragment.onDestroyView()` сейчас не очищает ссылки renderer-а на View; при переносе рендера нужно устранить риск удержания старого View.

**Целевой контракт этого среза:** ViewModel принимает `DeviceFrame.dosimeterData` и публикует его как data snapshot. UI собирает snapshot и передаёт значения renderer-у с актуальными размерами View; график и min/max перерисовываются из state. Очистка — явное действие ViewModel к прибору, а не прямое редактирование массива Fragment-ом.

**Проверить при реализации:** подтвердить единицы и интервал дискретизации 512 каналов на firmware/protocol уровне; определить, нужна ли истории ряда временная метка/частота обновления; проверить поведение после reset-команды и lifecycle-регистрацию renderer View.

### Срез 6. Аппаратный журнал событий

Проверены декодирование `DeviceFrame.logEntries`, применение кадра, `DeviceUiState.logEntries`, `drawLogs.updateLogs()` и binding в `LogFragment`.

| Данные/действие | Текущая реализация | Текущие писатели/читатели | Целевое представление |
|---|---|---|---|
| События прибора | Список из 50 `LogEntry(timestamp, action)` в каждом полном кадре | Bluetooth декодирует записи; `processDeviceFrame()` копирует их по индексам в изменяемый `GO.drawLOG.logData`; ViewModel собирает список обратно из этого буфера | `hardwareLog: List<LogEntry>` обновляется напрямую из DeviceFrame; immutable snapshot и без промежуточного renderer-owned источника |
| Название/цвет события | action-коды 1..20 отображаются строками/HTML; неизвестные коды дают `Unknown: n` | `drawLogs.updateLogs()` выбирает подпись/цвет и напрямую обновляет `logsText` | UI отображает семантический action; маппинг названий, локализация и стиль — слой представления |
| Время события | Относительный `LogEntry.timestamp` переводится в Unix-время формулой через `GO.messTm` | `drawLogs.updateLogs()` вычисляет абсолютную дату на момент рендера | Сохранять timestamp и опорное время прибора в data state; форматировать дату в UI, явно зафиксировать временную базу |
| Очистка | `sendCommand(4u)` | `LogFragment`; локальный список не очищается сразу, ждёт обновления от прибора | ViewModel action; выбрать семантику отображения до/после подтверждения, данные меняются от ответа/кадра |

**Фактический поток:** BLE формирует список из 50 записей в `DeviceFrame`; `BluetoothInterface.processDeviceFrame()` мутирует `GO.drawLOG.logData`; `DeviceViewModel` при `frameApplied` ещё раз читает и копирует этот буфер. `MainActivity.applyFrameToUi()` вызывает `updateLogs()` при `logsDrawIsInit`; `LogFragment` также запускает рендер при создании/глобальном layout.

**Lifecycle-риск:** `LogFragment` устанавливает `logView`, `logsText`, `appLogView`, `appLogText` в process-scoped `drawLogs`, но в показанном `onDestroyView()` очистки этих ссылок нет (метод не переопределён). Значит, renderer удерживает View после уничтожения Activity/Fragment и может пытаться обновлять устаревшие элементы. Модель журнала должна жить независимо от этих ссылок; UI подписывается/отписывается вместе с lifecycle.

**Граница с application log:** аппаратные записи приходят от прибора в `DeviceFrame`. Application log — отдельный поток сообщений приложения, создаваемых в разных слоях, фильтруемых по `appLogLevel` и хранимых как HTML-строка в `GO.appLogBuffer`; его инвентаризировать отдельно, не объединять два источника в одну сущность журнала без сохранения различий.

**Целевой контракт этого среза:** ViewModel принимает список `LogEntry` из кадра и публикует его; экран журнала только отображает state и отправляет команду очистки. В модели остаются данные и коды событий, но не HTML, цвета, `TextView`, `ScrollView` или ссылки на `drawLogs`.

**Проверить при реализации:** означает ли кадр все 50 последних событий или фиксированные позиции/окно; гарантирует ли прибор стабильный порядок; является ли timestamp секундой относительно `messTm` и как обрабатывать сброс времени/прибора; подтверждает ли следующий кадр очистку журнала.

### Срез 7. Application log

**Статус (2026-12-04): владелец и экран выполнены.** `AppLogStore` — process-scoped владелец структурированных записей (`AppLogEntry`, лимит 2000, порог `levelThreshold` задаётся из `AppSettings.applicationLogLevel`); `LogFragment` собирает `entries` и строит HTML через `AppLogStore.toHtml` только при показе/экспорте; `GO.appLogBuffer`/`appLogLevel` удалены. Остаётся перенос ~54 вызовов `GO.drawLOG.appendAppLogs` на `AppLogStore.append` (группа 2 «Остатка работ»). Таблица ниже описывает исходное состояние до миграции.

Проверены все найденные вызовы `appendAppLogs()` в `BluetoothInterface`, `MainActivity`, `globalObj` и `LogFragment`, фильтр `appLogLevel`, экспорт/очистка и рендер в `drawLogs`.

| Данные/действие | Текущая реализация | Текущие писатели/читатели | Целевое представление |
|---|---|---|---|
| Запись сообщения | Текст, уровень 0..5, локальное время; сразу преобразуется в HTML-строку | Писатели: BLE lifecycle/protocol, Activity lifecycle/permissions/service, BLE timer, экспорт ошибок/успеха в LogFragment; `drawLogs.appendAppLogs()` фильтрует и меняет `GO.appLogBuffer` | `AppLogEntry(timestamp, level, message)`; форматирование и HTML не являются моделью данных |
| Порог показа | `GO.appLogLevel`; сообщение добавляется, если `appLogLevel >= level` | SettingsFragment меняет значение и сохраняет в `device.properties`; `readConfigParameters()` загружает его при старте | Настройка приложения; применять порог при записи/публикации согласно согласованной семантике |
| Накопленные записи | `GO.appLogBuffer: String`, одна неограниченно растущая HTML-строка в памяти процесса | `appendAppLogs()` конкатенирует строки; Activity/Fragments/сервисные операции выступают писателями | Отдельный владелец журналирования, доступный не-UI-компонентам; state — список структурированных записей и явная политика retention/лимита |
| Отображение | `Html.fromHtml(...)` из буфера; автопрокрутка вниз | `drawLogs.updateAppLogs()` напрямую пишет в `appLogText`, использует `appLogView.post { fullScroll(...) }`; вызывается после каждого принятого сообщения | UI собирает StateFlow списка и рендерит; прокрутка остаётся UI-поведением |
| Очистка | `GO.appLogBuffer = ""` и явный `updateAppLogs()` | Clear App Log в `LogFragment` | Явное действие очистки у владельца application log; ViewModel/UI не редактирует общий буфер напрямую |
| Экспорт | Сохраняет содержимое буфера в `Documents/BluZ/AppLog*.html` | `LogFragment` читает `GO.appLogBuffer` и пишет файл; сообщения о ходе/ошибках экспорта сами добавляются в тот же лог | Экспорт получает snapshot структурированных записей и форматирует HTML в export-слое; определить, включается ли в файл сообщение о самом экспорте |

**Фактический поток:** десятки вызовов из нескольких слоёв вызывают `GO.drawLOG.appendAppLogs(text, level)`. Метод проверяет `GO.appLogLevel`, создаёт HTML с датой/цветом, конкатенирует к глобальной строке и вызывает `updateAppLogs()`. Renderer пытается обновить View через собственный `MainScope`. `LogFragment` напрямую очищает буфер либо экспортирует его; сохранение application log между перезапусками не найдено, только ручной экспорт.

**Архитектурное следствие:** это не поток, который логично создавать внутри экранной ViewModel: сообщения приходят из BLE-слоя, Activity, таймера и других владельцев. Нужен data-only журнал/его process-scoped owner с API записи и `StateFlow` записей; ViewModel экрана журнала только подписывается и отправляет действия clear/export. Так все producer-ы меняют данные через один API, а не получают ссылку на ViewModel или `drawLogs`.

**Lifecycle и размер:** как и для hardware log, `drawLogs` хранит process-scoped ссылки на `appLogText`/`appLogView`; `LogFragment` не очищает их в lifecycle callback. Поскольку сообщения могут писаться при закрытом экране, renderer должен быть подписчиком UI с привязкой к lifecycle, а не адресатом каждого вызова logger-а. Буфер сейчас не имеет ограничения и создаёт новые строки при каждой конкатенации; retention/экспорт следует решить до переноса в наблюдаемое состояние.

**Целевой контракт этого среза:** producers отправляют структурированную запись в app-log owner; owner фильтрует её согласно настройке, ограничивает/хранит записи и публикует новый snapshot. UI читает state, а очистка/экспорт идут как явные действия. В модели нет HTML, цвета, TextView, ScrollView или Android Context.

**Проверить при реализации:** нужен ли журнал только до смерти процесса или он должен переживать перезапуск; retention policy и максимальный объём; точный смысл уровней и порога (сейчас большее число уровня проходит только если порог не меньше него); формат/локаль и совместимость экспортируемого HTML; требуется ли очищать представление/буфер вместе с изменением уровня.

### Срез 8. Настройки приложения

Здесь рассматриваются пользовательские настройки отображения/поведения приложения. Настройки, которые отправляются в прибор (`prop*`/`HW*` конфигурация), описываются отдельно по смыслу, но тоже являются долговечными и должны восстанавливаться при следующем запуске. «Отдельно» не означает «не сохранять».

| Группа | Поля/примеры | Текущая загрузка и запись | Целевое поле/владелец |
|---|---|---|---|
| Выбор прибора | `LEMAC` / ключ `Address` | `readConfigParameters()` загружает; ручной/сканированный выбор MAC пишет через `PP.setPropStr()` немедленно | `selectedDeviceAddress` в AppSettings; изменение — действие владельца настроек, подключение — отдельное действие BLE owner |
| Отображение дозы и StatusStrip | `unitsMess`, `showBatteryPercent` | Единицы сохраняются немедленно из `MainActivity.toggleDoseUnits()`; battery percent — немедленно из Settings; общий save-on-pause тоже пишет оба значения | `doseUnits`, `showBatteryPercent`; один источник state, сохранение через настройки |
| Настройки графиков | Цвета спектра/дозиметра, `specterGraphType`, `windowSMA`, `rejectChann`, `xZoom`, padding, full-screen | Загружаются из `device.properties`; большинство полей изменяется в Settings и сохраняется пачкой в `SettingsFragment.onPause()`; Zoom меняется также жестом в Spectrum | Отдельная data-only группа display preferences внутри AppSettings; размеры/цветовые коды только как значения, не View/ресурсы. **Выполнено (`c7d287c`):** цвета, тип, SMA, rejected, padding, zoom читаются из `AppSettings.graph`; соответствующие поля `GO` удалены |
| Форматы экспорта | `saveSpecterType`, `saveTrackType` | Загружаются при старте; UI меняет `GO`; запись обычно при уходе с Settings | Поля AppSettings; экспорт читает текущий snapshot |
| Диагностика | `appLogLevel` | `SettingsFragment.onPause()` сохраняет в `device.properties`; `drawLogs.appendAppLogs()` применяет как порог к новым сообщениям | Поле AppSettings, читаемое владельцем журнала; текущая политика изменения уровня требует явного решения |
| Выбранный детектор | `currentDetector` / ключ `DetectorType` | Загружается из `device.properties`; Settings меняет при выборе/создании/удалении; сохраняется общим save-on-pause; данные детектора в Room | В AppSettings хранить только выбранный ID; имя/chi-vector — состояние/данные detector repository, не смешивать с пользовательскими display preferences |
| День/ночь | `day_theme` | Отдельный `ThemePrefs` в `bz_ui_prefs`; сохраняется немедленно, затем Activity `recreate()` | Boolean `dayTheme` в приложенческом state; persistence оставить отдельным адаптером/ключом при миграции |

**Фактический поток:** `MainActivity` создаёт `propControl`, затем `GO.readConfigParameters()` читает настройки в изменяемые поля `GO`. `SettingsFragment.reloadConfigParameters()` копирует эти значения в Views. При `onPause()` `persistAppSettingsFromView()` считывает часть формы обратно в `GO` и вызывает `saveAppConfigToPreferences()`, который записывает пачку ключей. Исключения — немедленные записи единиц, battery percent и MAC; день/ночь имеет отдельный `ThemePrefs`.

**Текущая граница хранения:** файл `device.properties` содержит вперемешку app preferences и last-known/желаемые значения конфигурации прибора. `propControl` — тонкая SharedPreferences-обёртка с синхронным `commit()` для отдельных setter-ов; пачечные методы используют `apply()`. Это существующее durable хранилище обеих групп. Не менять имена/типы ключей при переносе без миграции: это пользовательские сохранённые данные.

**Поля, которые требуют классификации:** `xZoomHistory` при загрузке получает `xZoom`, но отдельно не сохраняется; `xPosition`/`xPositionHistory`, секундные режимы часов, часть DNL/SMA/marker-флагов живут в `GO`/draw-объектах и не входят в `saveAppConfigToPreferences()`. Для каждого решить, является ли это подтверждённой пользовательской настройкой (тогда обязательно долговечна) или только текущим жестом/временным состоянием взаимодействия (тогда остаётся UI state). Цветовые нули заменяются ресурсными defaults в `MainActivity`, поэтому получение defaults должно остаться вне data-only модели.

**Целевой контракт этого среза:** `AppSettings` — data-only snapshot с единственным владельцем изменений/сохранения; все подтверждённые значения сохраняются durable, включая colors, units и display preferences. Settings UI рендерит snapshot и отправляет действия; локальный черновик допустим только до подтверждения. Другие экраны (units, battery percent, zoom) тоже отправляют действия владельцу настроек. `activeConfig` загружается до рендера и используется для кэшированных данных. Начальная авторитетная синхронизация с устройством, успешная запись/автокалибровка и импорт могут заменить её; обычный frame/reconnect не заменяет. Theme остаётся отдельной по persistence-хранилищу, но тоже восстанавливается и доступна как простое значение состояния.

**Проверить при реализации:** определить момент подтверждения редактирования (немедленно или кнопкой/уходом с экрана), после которого значение обязательно durable; как обрабатывать invalid/partial EditText draft при lifecycle pause; где установить диапазоны/дефолты; являются ли zoom/pan и графические flags подтверждёнными настройками или transient жестами; как сохранить обратную совместимость `device.properties` и `bz_ui_prefs` без потери настроек.

### Срез 9. Конфигурация прибора

В отличие от обычных телеметрических полей, конфигурация прибора долговечна: это пользовательские настройки прибора и одновременно параметры, которыми приложение должно пользоваться для корректного отображения сохранённых/кэшированных измерений.

| Группа конфигурации | Примеры полей | Текущие писатели и persistence | Текущие читатели |
|---|---|---|---|
| Пороги и оповещения | Level 1/2/3, sound/vibro, click/LED quantum | Settings UI переводит форму в `GO.prop*`; сохраняются после подтверждённой config write | Прибор, Settings, alarm/dose display |
| Детектор/калибровка | CPS->dose coefficient, polynomial coefficients A..E | Settings UI/выбор детектора/автокалибровка; initial device sync или write confirmation вызывает `saveHardwareConfigToPreferences()` | Dose calculator, spectrum/energy conversion, subtitle, map/export |
| Электрические параметры | HV, температурная коррекция, comparator | Settings UI и AutoCalibrationController; после подтверждённой записи копируются из ответа и сохраняются | Settings, AutoCalibrationController, derived HV display |
| Сбор и спектрометр | Resolution, auto-start, acquire value, sample time | Settings UI; ответ на write/initial sync; `saveHardwareConfigToPreferences()` | Parser/renderer, настройки прибора и спектральные экраны |

**Текущая последовательность при запуске/подключении:** `readConfigParameters()` сначала загружает долговечные `GO.prop*` из `device.properties`; Settings и вычисления могут использовать их до BLE-соединения. После получения начальной конфигурации `DeviceFrame.initialConfiguration == true`, `BluetoothInterface.processDeviceFrame()` обновляет `GO.HW*`, затем `applyCurrentHardwareConfigSnapshot()` копирует hardware config в `GO.prop*`, сохраняет его через `saveHardwareConfigToPreferences()` и обновляет энергетический калькулятор/subtitle. Это начальная авторитетная синхронизация, которая нужна для учёта изменений с другого смартфона.

**Текущая последовательность ручной записи:** `SettingsFragment` преобразует введённую форму в `GO.prop*` и вызывает `BluetoothInterface.sendConfig()`. BLE-класс отмечает pending write; первый подходящий response frame проходит через `applyCurrentHardwareConfigSnapshot()`, обновляет `GO.prop*` фактически подтверждёнными значениями и сохраняет конфигурацию. При timeout/failure подтверждённого обновления нет.

**Текущая последовательность автокалибровки:** AutoCalibrationController меняет параметры для очередного шага и вызывает `sendConfigAndAwaitResponse()`. Каждый подтверждённый write frame проходит через тот же pending-write путь и сохраняет конфигурацию, фактически оставшуюся в приборе. Нажатие «Применить» на финальном результате — отдельная точка входа; отмена без записи не является подтверждением. При прерывании после промежуточной успешной записи snapshot должен соответствовать реально записанному промежуточному состоянию.

**Граница обновления activeConfig:** разрешённые источники — начальная авторитетная конфигурация на BLE handshake, подтверждённая запись из Settings, подтверждённая запись AutoCalibrationController и будущий явный импорт. Обычные последующие telemetry frames могут обновлять `HardwareConfigState.latestObserved`, но не переписывают `activeConfig`. Изменение BLE status, значения счётчиков, перерисовка, поворот экрана, reconnect без нового начального config sync и failure/cancel без подтверждённой записи active config не меняют.

**Целевое представление:** `ActiveHardwareConfig` содержит долговечные поля, которые приложение использует как активную конфигурацию. Source metadata не хранится: тип разрешённого события уже известен его обработчику. `HardwareConfigDraft`/ввод формы отделён до отправки. UI и расчёты читают `activeConfig`; начальный device sync и подтверждённые операции заменяют её целиком атомарно. Любое наблюдаемое аппаратное значение из обычного frame — отдельный state, не имеющий права записывать в persistence.

**Проверить при реализации:** атомарно ли приложение сохраняет все аппаратные поля одним `activeConfig`; какие поля initial config реально содержит и можно ли ему доверять как полному конфигу; как сопоставлять частичную/ошибочную конфигурацию; как AutoCalibrationController должен обновить state/persistence при отмене после нескольких подтверждённых шагов; какие действия импорта станут явным источником обновления.

### Срез 10. Трек и карта (результат 2026-12-04)

**Статус:** визуальный слой `BluZMapFragment` переведён с `GO` на общий `AppViewModel`. В файле нет прямых ссылок на `GO`, `globalObj` или DAO; MapKit-объекты и GPS UI-состояние остаются локальными для Fragment. Это не означает, что весь источник данных трека уже подключён к state.

| Область | Зафиксированный результат | Ограничение/следующий шаг |
|---|---|---|
| Состояние | `TrackState` содержит summaries, active/selected/recording/displayed IDs, отображаемые точки и latest foreground point | `recordingTrackId` пока оперативный state; его восстановление при запуске/активном background service требует отдельного правила |
| DAO и действия | `AppViewModel` инициализирует default/active track, публикует точки, выбирает отображаемый трек, выполняет create/rename/delete и start/stop recording | Сейчас это suspend-запросы DAO, а не наблюдаемый Room flow; Room-изменения от внешней записи не обновляют state автоматически |
| Foreground запись | `MainActivity` передаёт `DeviceFrame` и recording ID в ViewModel; ViewModel сохраняет `TrackDetail` и публикует `latestRecordedPoint` | Live UI-обновление точки работает для foreground-пути, который вызывает `insertTrackPoint()` |
| Background запись | `BleMonitoringService` остаётся самостоятельным BLE-сценарием и пишет точки напрямую в DAO | Не объединять его BLE-владение с основным GATT-потоком. Подключить изменения Room к TrackState, чтобы экран видел service-записи без повторной инициализации |
| Карта и GPS | `MapView`, карта, location manager, текущая локация, маркеры и палитра принадлежат `BluZMapFragment`; location manager получает `Context`, а не читает `GO.mainContext` | Runtime-проверка GPS/MapKit на устройстве не выполнялась |
| Настройки и экспорт | Экспортный формат читается из `AppSettings`; единицы/коэффициент дозы — из app/hardware state; экспорт получает выбранные точки через TrackState | Проверить экспорт KML/CSV на реальных треках; legacy-имя GPX в настройке сохраняет существующее поведение CSV-экспорта |

**Соседние изменения:** `MainActivity` инициализирует foreground tracks через `AppViewModel.initializeTracks()`, записывает точки через `insertTrackPoint()` и использует track state для `performExit()`/handoff в `app_state`. `ContinuousLocationManager` больше не использует `GO.mainContext`; `BluZMapFragment` останавливает собственные GPS updates в `onStop`, а background service использует отдельный location provider.

**Проверка:** `:BluZ:assembleDebug` прошёл после миграции; IDE diagnostics для изменённых Kotlin-файлов чистые. Runtime-проверки карты, записи/остановки и фонового service на подключённом приборе нет.

**Вывод по этапам:** visual reader карты переведён, но этапы 2 и 3 плана не завершены: не все producers подключены к state и полнота/актуальность TrackState ещё требуют проверки.

## Результаты переноса Fragment-ов (аудит 2026-12-04)

Поиск `GO.` по семи `*Fragment.kt` в `BluZ/src/main/java/ru/starline/bluz/` не нашёл прямых ссылок. Это критерий удаления прямой зависимости Fragment от глобального объекта, а не доказательство завершённого MVVM: renderer-ы, DAO, `App` и BLE API могут оставаться отдельными границами.

| Fragment | Перенесённое чтение/действия | Что остаётся вне полного state-driven пути |
|---|---|---|
| `SpectrumFragment` | Собирает `AppViewModel.state` для спектра/истории, показаний, настроек отображения и калибровочных действий | Snapshot передаётся app-owned draw renderer-ам; смена единиц идёт через `AppViewModel.toggleDoseUnits()`; курсор спектра (`drawCursor`) ещё читает `GO` |
| `SpectrogrammaFragment` | Читает active/connection state и отправляет toggle в ViewModel | Рендер остаётся в app-owned renderer-е |
| `DoseFragment` | Hero/readouts и device command используют ViewModel state/actions | График и min/max остаются в app-owned dosimeter renderer-е; цвета передаются из `AppSettings.graph`; смена единиц — через `AppViewModel.toggleDoseUnits()` |
| `HistoryFragment` | Исторический snapshot, readouts, display controls и device commands идут через ViewModel | Рисование и курсор используют app-owned renderer-ы; сохранение проходит через legacy `SaveBqMon` и требует отдельной проверки источника данных |
| `LogFragment` | Device commands отправляются через ViewModel | App log собирается из `AppLogStore.entries`, очистка и экспорт — через `AppLogStore`; hardware log по-прежнему рисует `drawLogs.updateLogs()` из `GO.messTm`-зависимого буфера |
| `SettingsFragment` | App/hardware settings, detector state/CRUD и device commands используют ViewModel | BLE scan/connect/ping пока используют `App.bluetoothInterface`; превью цветов рисуется `drawExmple.exampRedraw(graph)` из черновика `AppSettings.graph` |
| `BluZMapFragment` | Track CRUD/selection/recording/export и отображаемые точки используют `TrackState`; детали — в срезе 10 | Room/background service ещё не публикуют наблюдаемые изменения в TrackState |

Поддерживающий `drawHistoryCursor.kt` также не содержит прямых `GO.` ссылок; bitmap/View и renderer state остаются UI-ресурсами. Прямые обращения к `GO` в других слоях (`MainActivity`, `BluetoothInterface`, `globalObj`, draw-классы и service) этим Fragment-аудитом не охвачены и остаются предметом этапов 2/3/5.

## Целевой поток данных

```text
Bluetooth / settings persistence / Room / calibration / app logger
  -> repositories and source flows
  -> AppViewModel: reducers/actions update one immutable AppUiState
  -> StateFlow<AppUiState>
  -> migrated Activity/Fragment collect AppUiState directly

unmigrated legacy Views --read only--> frozen GO fields

UI-действие
  -> ViewModel action
  -> BLE/repository/persistence operation
  -> result/source flow
  -> updated AppUiState
```

Сначала полностью реализуется и наполняется `AppUiState`, затем переводятся визуальные потребители. После подключения источников к state owner записи в поля данных `GO` прекращаются полностью. Не создавать `AppUiState -> GO` compatibility projection. Не мигрированные Views временно читают замороженные значения и не получают новые данные; их нужно последовательно перевести на ViewModel. Это известное ограничение переходного периода, не повод оживлять GO-записи.

`BluetoothInterface` не должен знать о ViewModel или View. Он публикует типизированный статус и кадры. ViewModel не читает `GO`, `draw*` или View. Все sources (BLE, preferences, Room, calibration, app log) подключаются до того, как state становится источником для UI; поток должен предоставлять latest snapshot/replay, чтобы не потерять данные до подписки. Текущий `SharedFlow<Unit>` для `frameApplied` не подходит как контракт данных: заменить/обойти его потоком самих кадров либо состоянием последнего кадра.

Если приложение должно гарантированно сохранять актуальный кадр при отсутствии UI-подписчика, нужен владелец последнего snapshot с replay/StateFlow на уровне процесса. Не складывать эту ответственность в UI-модель с Android-ссылками. Точный выбор между Activity-scoped ViewModel и process-scoped data owner зависит от требований к работе при фоне/сервисе и фиксируется после проверки жизненного цикла BLE.

## Контракт AppViewModel

Предлагаемая верхнеуровневая форма — одна data-only модель, доступная всем экранам через общий `AppViewModel`/state owner. Не создавать независимые копии телеметрии в каждой Fragment ViewModel. У ViewModel могут быть приватные repository/coordinator зависимости; только публикуемое состояние обязано оставаться чистыми данными.

```kotlin
data class AppUiState(
  val initialization: AppInitializationState,
  val connection: DeviceConnectionState,
  val measurements: MeasurementState,
  val dose: DoseDisplayState,
  val liveSpectrum: SpectrumSnapshot?,
  val historySpectrum: SpectrumSnapshot?,
  val spectrumDisplay: SpectrumDisplayState,
  val historyDisplay: HistoryDisplayState,
  val dosimeterDisplay: DosimeterDisplayState,
  val appSettings: AppSettings,
  val hardwareConfig: HardwareConfigState,
  val detector: DetectorState,
  val track: TrackState,
  val hardwareLog: List<HardwareLogEntry>,
  val calibration: CalibrationState,
)
```

Подмодели также data-only:

- `DeviceConnectionState`: `BleStatus`, готовность протокола, RSSI/null и фактически подключённый address; выбранный для подключения MAC остаётся в `AppSettings`.
- `MeasurementState`: optional telemetry values до первого кадра, spectrometer time/pulse counters, 512 dosimeter samples и frame metadata. Спектральные массивы находятся в отдельных snapshots с разрешением, frame type и revision.
- `DoseDisplayState`: числовые текущие/средние значения и семантический уровень NORMAL/L1/L2/L3/OVERLOAD; единицы читаются из единственного `AppSettings` поля, подписи/форматирование/цвета ресурсов остаются UI.
- `AppSettings`: все долговечные пользовательские preferences, включая цвета/units/форматы/zoom и theme; unit mode хранится здесь один раз.
- `HardwareConfigState`: durable `activeConfig: ActiveHardwareConfig`, `latestObserved: ObservedHardwareConfig` без runtime counters, необязательный `HardwareConfigValues` draft и статус операции записи.
- `SpectrumDisplayState`, `HistoryDisplayState`, `DosimeterDisplayState`: фильтры/масштаб/horizontal offsets и производные min/max, без renderer resources или View dimensions.
- `DetectorState` содержит список summary и готовность chi-vector; полный chi-vector остаётся у algorithm/data owner. `TrackState` содержит summaries и data-only отображаемые points. Журналы и `CalibrationState` заполняются из соответствующих источников, не из draw/View объектов.

Никаких `View`, `Context`, `Activity`/`Fragment`, `MapView`, Canvas/Bitmap, `BluetoothInterface`, DAO или draw-объектов в `AppUiState`. Цвета могут храниться как ARGB значения, статусы — enum/value types, строки локализуются при рендере. Для больших массивов публиковать defensive immutable snapshots/revision; не использовать изменяемые массивы без ясной equality-семантики (`DeviceUiState` сейчас неполно сравнивает spectrum/history arrays).

### Кто обновляет AppUiState

| Источник/действие | Обновление состояния |
|---|---|
| Startup persistence | `AppSettings` и durable `ActiveHardwareConfig` загружаются до первого рендера; `AppInitializationState` отмечает готовность к отображению сохранённого состояния |
| BLE status/RSSI | Обновляется `connection`; статус не меняет конфиг snapshot |
| Initial config handshake | Обновляет `hardwareConfig.activeConfig` и persistence, позволяя обнаружить внешнее изменение с другого смартфона; одновременно обновляет телеметрию кадра |
| Обычный `DeviceFrame` | Обновляет measurements, дозиметрический ряд, спектр/историю и аппаратный log; не меняет durable config snapshot |
| User action / config write | Draft отправляется координатору; только подтверждение обновляет snapshot и persistence; failure оставляет прежний snapshot и публикует ошибку операции |
| AutoCalibrationController | Progress/prompt/result обновляют `calibration`; каждый подтверждённый config write обновляет snapshot, отмена не откатывает уже успешно записанные этапы |
| Settings UI | Подтверждённое действие обновляет `AppSettings` и persistence; временный ввод до подтверждения не считается сохранённой настройкой |
| Room/log/service sources | DAO flows обновляют detector/track state; process log owner обновляет appLog; никакой View не получает прямую запись |

Для всего этого state нужен единый владелец мутаций (`AppViewModel` либо state owner за ним) и публичный `StateFlow<AppUiState>`. Источники могут оставаться в BLE/repository/Room/logger; они эмитят typed state/events, а ViewModel сводит их в один snapshot. Проекции state в `GO` нет (см. правило 4). Отдельная `LogActivity` должна читать тот же app-log/state owner, а не создавать свою копию буфера.

## Этапы работ

### Этап 0. Закончить инвентаризацию

- Срез карты/трека и прямой Fragment-аудит выполнены (срез 10 и таблица выше); завершить оставшиеся группы: детектор/chi-vector, permission/lifecycle и прочие отображаемые поля `GO`.
- Для каждого поля указать источник, всех писателей, всех читателей, persistence и правило обновления.
- Развести durable preferences/config, оперативные данные прибора, вычисляемые значения, transient UI state и renderer resources.
- Отдельно проверить foreground `BleMonitoringService`, Activity recreation, LogActivity и все точки старта/остановки BLE.

### Этап 1. Зафиксировать полный data contract

- Утвердить `AppUiState` и подмодели из раздела «Контракт AppViewModel»; не ограничиваться текущим неполным `DeviceUiState`.
- Для каждого отображаемого значения определить точный тип, initial value, владельца обновления и источник истины.
- Согласовать persisted `AppSettings` и `ActiveHardwareConfig`, включая разрешённые источники его обновления.
- Определить shared/process scope для state, чтобы MainActivity, Fragments и отдельная LogActivity не держали независимые копии.
- Зафиксировать immutable/revision семантику массивов и вычисляемых data snapshots.

### Этап 2. Полностью реализовать и наполнить ViewModel

На этом этапе **не переводить визуальные элементы**. `AppUiState` становится единственным владельцем актуальных данных; старые Views пока читают замороженные значения из `GO` и временно не отражают обновления. Не писать данные обратно в GO ради визуальной совместимости.

**Фактическое отклонение от порядка этапов:** visual cutover уже сделан для Fragment-ов раньше полного подключения producers. Все 7 Fragment-файлов не имеют прямых `GO.` ссылок, но это не завершает этап 2: Room track updates/background service, log source и другие legacy data writers ещё не сведены в `AppUiState`.

- Подключить к state все источники: BLE status и полный `DeviceFrame`, settings persistence, initial config sync/write acknowledgements, AutoCalibrationController, Room detector/track flows и app logger.
- Перенести все writers/commands в ViewModel actions или владельцев-репозиториев: Settings, смена единиц/MAC, запись config, reset/request commands, очистка логов, track/detector actions.
- Обеспечить загрузку durable settings/config до начала первого рендера; подписать ViewModel на BLE latest-state до старта timer/connect либо использовать replay последнего полного snapshot.
- Сохранять правило device config: initial authoritative handshake, подтверждённая ручная запись, подтверждённая автокалибровка и import обновляют snapshot; ordinary frames/status/reconnect не обновляют.
- Запретить любые записи в поля данных `GO` после подключения sources к state owner. `GO` не является adapter/projection и не получает обновления из `AppUiState`.
- Довести state до полного покрытия всех экранных данных, включая derivations, графические snapshots, detector/track/log/calibration state.

### Этап 3. Проверить полноту и актуальность state

Этап не пройден. Перенос Fragment-ов начался до общей проверки полноты; отсутствие прямых `GO.` в этих файлах не является критерием полноты state.

- Сверить по inventory каждое отображаемое поле с конкретным AppUiState field, источником и обновляющим событием; не должно быть значений, которые существуют только в `GO`.
- Убедиться, что все sources и действия обновляют `AppUiState`, а поля данных `GO` остаются неизменными после cutover.
- Проверить startup из persistence до BLE, initial config sync после подключения, обычный frame без изменения config snapshot, подтверждённую ручную запись, промежуточные успешные шаги/отмену автокалибровки, reconnect и Activity recreation.
- Только после этой контрольной точки считать AppUiState полным и начинать миграцию visual readers; старые unmigrated Views заранее учитывать как временно замороженные.

### Этап 4. Перевести visual readers по одному

- `DoseFragment`, `SpectrumFragment`, `HistoryFragment` и `SpectrogrammaFragment` читают ViewModel state; draw/render объекты остаются App-owned UI infrastructure. Unit-toggle идёт через `AppViewModel`; рендереры истории и дозиметра читают графические настройки из state, рендерер курсора ещё зависит от `GO` (группа 1 «Остатка работ»).
- `SettingsFragment` переведён на ViewModel settings/hardware/detector state; превью цветов рисуется из state; scan/connect/ping остаются соседней границей (группа 5).
- `BluZMapFragment` переведён на TrackState и локальные MapKit/GPS ресурсы; наблюдение за Room/background service ещё не подключено.
- `LogFragment` собирает `AppLogStore.entries`, очистка и экспорт app log идут через `AppLogStore`; hardware log остаётся на `drawLogs` (читает `GO.messTm`, группа 3).
- StatusStrip и оставшиеся Activity-level readers, включая аппаратные/глобальные рендереры, ещё требуют отдельной миграции.
- Detector CRUD в Settings использует ViewModel, но полный инвентарь всех потребителей detector/chi state ещё не завершён.
- Для каждого экрана заменить чтение `GO` на collection `AppUiState`, проверить lifecycle/повторный render. Экраны, ещё не мигрированные, временно остаются на замороженных значениях `GO`, а не получают проекцию из state.

### Этап 5. Удалить замороженные данные GO

- После последнего visual migration удалить оставшиеся data fields из `GO`.
- Удалить `frameApplied: SharedFlow<Unit>` и поля/методы `GO`, если на них нет потребителей.
- Оставить в legacy/platform owner только реально нужные инфраструктурные адаптеры, без второго источника данных.
- Обновить `ARCHITECTURE.md` по итоговой реализации.

## Критерии готовности

- В каждой группе определён один источник истины, перечислены писатели и читатели.
- До начала визуальной миграции полная `AppUiState` содержит все отображаемые данные, а все producers и действия обновляют её.
- После инициализации state owner нет записей в data fields `GO`; нет ни GO->state, ни state->GO синхронизации.
- ViewModel не содержит Android View/Context/MapKit/DAO/BluetoothInterface и не читает поля `GO`.
- UI отображает состояние только из ViewModel; UI-действия идут в обратном направлении через методы/события ViewModel.
- Новые BLE-кадры обновляют состояние один раз; нет параллельного рендера из `GO` и `frameApplied`.
- Поворот экрана, переподключение, смена MAC, отсутствие разрешений и режим фоновой записи трека сохраняют согласованное поведение до и после миграции каждого экрана.
- Настройки пользователя и подтверждённая конфигурация устройства не перезаписывают друг друга без явного правила.
- Все подтверждённые настройки переживают перезапуск; сохранённая конфигурация прибора доступна до handshake, после чего начальная авторитетная синхронизация может обновить snapshot; последующие обычные frames его не меняют.

## Открытые пункты инвентаризации

- Проверить точный источник создания/запуска `GO.startBluetoothTimer()` и дублирующие вызовы при старте/возврате из разрешений.
- Проверить lifecycle `MainActivity`/Fragments и нужно ли состояние прибора во время отсутствия Activity.
- Сопоставить весь `DeviceFrame` с полями `GO` и экранными значениями, включая поля, не попавшие в `DeviceUiState`.
- Инвентаризировать прямые записи SharedPreferences вне `globalObj`/`propControl`, включая настройки темы и `app_state` сервиса.
- Инвентаризировать все обращения draw-классов/экранов к `GO`, отдельно решить, какие массивы являются state для UI, а какие — внутренними рабочими буферами рендерера.
- Room-наблюдение за треками (Flow) пробовалось и откатано: решено не менять поведение выбора/обновления трека; список/точки обновляются разовой загрузкой и добавлением в памяти, записи `BleMonitoringService` экран подхватывает только при повторной инициализации.
- Application log подключён: владелец — `AppLogStore`, оставшиеся вызовы `GO.drawLOG.appendAppLogs` переносятся в группе 2 «Остатка работ».
- Проверить оставшиеся зависимости migrated Fragment-ов от app-owned renderers и `BluetoothInterface`; ноль прямых `GO.` не подтверждает, что эти зависимости читают только ViewModel snapshots.
- `AutoCalibrationController` `GO.prop*` не пишет; оставшиеся точки чтения/записи `GO.prop*`/`GO.HW*` — `BluetoothInterface`, `globalObj`, `MainActivity` (группа 4).
