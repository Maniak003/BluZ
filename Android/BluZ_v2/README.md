# BluZ — Android-приложение для гамма-спектрометра

Android-приложение для прибора BluZ (сцинтилляционный детектор, SiPM) с BLE-интерфейсом.
Исходный проект: https://github.com/Maniak003/BluZ

## Возможности

- Живой гамма-спектр (1024 / 2048 / 4096 каналов), курсор с определением изотопа, DNL/SMA/медианная фильтрация.
- Спектрограмма и исторический спектр из памяти прибора.
- Дозиметр: мощность дозы в мкР/ч или мкЗв/ч, гистограмма 512 значений, уровни тревоги.
- Аппаратный журнал прибора и журнал приложения.
- Карта Yandex MapKit с записью треков радиационного фона (цвет точки по CPS), экспорт KML / CSV.
- Фоновая запись трека после выхода из приложения (foreground-сервис, CPS из BLE advertising).
- Настройка прибора по BLE: пороги тревоги, ВВ, компаратор, полином калибровки, автокалибровка по Ra-226.
- Расчёт мощности дозы по спектру с χ-вектором детектора (хранится в базе).
- Экспорт спектра (BqMon XML, CSV), импорт/экспорт настроек в JSON.

## Стек

| Компонент | Версия / технология |
|-----------|--------------------|
| Язык | Kotlin 2.2.21, JVM target 21 |
| Android Gradle Plugin | 9.2.1 |
| Gradle | 9.4.1 (wrapper) |
| compileSdk / targetSdk / minSdk | 36 / 36 / 27 |
| Версия приложения | `versionName 1.13`, `versionCode 13` |
| UI | Views + ViewBinding-free `findViewById`, Material Components 1.13.0, ConstraintLayout 2.2.1, ViewPager2 1.1.0 |
| Состояние | `AndroidViewModel` + `StateFlow`, Lifecycle ViewModel 2.8.7, Kotlin Coroutines |
| BLE | Android `BluetoothGatt` / `BluetoothLeScanner` |
| Карты | Yandex MapKit `maps.mobile` 4.19.0-lite |
| Геолокация | Google Play Services (`FusedLocationProviderClient`, play-services-maps 19.2.0) |
| База данных | Room 2.8.3 (через `kapt`) |
| Математика | Apache Commons Math 3.6.1 |
| Документация из KDoc | Dokka 1.9.20 |

Сборочные типы: `debug`, `releaseTest` (без минификации, подпись debug), `release` (R8, подпись из `local.properties`).
APK собирается только для `arm64-v8a`.

## Структура репозитория

```
Android/BluZ_v2/                     документация и проект приложения
├── README.md, ARCHITECTURE.md, BLE_PROTOCOL.md, UI_ELEMENTS.md,
│   DEVELOPER_GUIDE.md, AutoCalib_PeakDetection_Math.md
└── BluZ/Android/BluZ_LPM/           Gradle-проект (корень сборки)
    ├── build.gradle, settings.gradle, gradle.properties, gradlew(.bat)
    ├── gradle/libs.versions.toml    каталог версий зависимостей
    └── BluZ/                        модуль :BluZ
        ├── build.gradle, proguard-rules.pro
        └── src/main/
            ├── AndroidManifest.xml
            ├── res/                 layouts (+ layout-land), drawables, values (+ values-night, values-ru), raw (шаблоны KML/CSV), font
            └── java/ru/starline/bluz/
                ├── App.kt                         Application: тема, MapKit, перехват падений, bluetoothInterface
                ├── MainActivity.kt, LogActivity.kt, NumberAdapter.kt
                ├── AppViewModel.kt, AppUiState.kt, AppPreferences.kt, AppLogStore.kt, SettingsFile.kt
                ├── BluetoothInterface.kt, ConnectionController.kt, DeviceFrame.kt, SpectrumCodec.kt, BleViewState.kt
                ├── *Fragment.kt                   Spectrum, Spectrogramma, History, Dose, BluZMap, Settings, Log
                ├── draw*.kt, SpectrumPlotRenderer.kt, SpectrogramBuffer.kt, GraphColorDefaults.kt   рендереры
                ├── DoseRateCalculator.kt, calculateDose.kt, DnlCorrector.kt
                ├── EnergyCalibration.kt, energyCalculator.kt, IsotopeCatalog.kt
                ├── AutoCalibrator.kt, AutoCalibrationController.kt, AutoCalibrationHost.kt
                ├── bgService.kt                   BleMonitoringService
                ├── gpsLocation.kt, SaveBqMon.kt, StatusFormatters.kt, ThemePrefs.kt, buttonColor.kt
                ├── data/                          Room: AppDatabase, DosimeterDao, entity/, DatabaseConverters
                └── utils/                         Task.kt, ViewExtensions.kt
```

## Сборка и установка

### Требования
- Android Studio (встроенный JBR 21) или JDK 21;
- Android SDK: Platform 36, Build Tools 36;
- ключ Yandex MapKit (см. ниже).

### Файлы конфигурации (не коммитить)
Корень Gradle-проекта — `BluZ/Android/BluZ_LPM`. В нём создаётся `local.properties`:

```properties
sdk.dir=C\:\\Users\\<USER>\\AppData\\Local\\Android\\Sdk
MAPKIT_API_KEY=<ключ Yandex MapKit>
# только для release-сборки
KEYSTORE_FILE=<путь к keystore>
KEYSTORE_PASSWORD=...
KEY_ALIAS=...
KEY_PASSWORD=...
```

Ключ `MAPKIT_API_KEY` попадает в `BuildConfig.MAPKIT_API_KEY`. Без `KEYSTORE_FILE` подпись release не настроена
(для проверки используйте `debug` или `releaseTest`).

### Windows
В `gradle.properties` проекта строка `org.gradle.java.home` закомментирована; Gradle берёт JDK из окружения
(Android Studio использует свой JBR). Для командной строки при необходимости раскомментируйте путь:

```properties
org.gradle.java.home=C\:\\Program Files\\Android\\Android Studio\\jbr
```

Сборка из `BluZ/Android/BluZ_LPM`:

```powershell
.\gradlew.bat :BluZ:assembleDebug
```

### Linux / macOS
```bash
./gradlew :BluZ:assembleDebug
```

APK: `BluZ/build/outputs/apk/{debug|releaseTest|release}/`.

### Установка на устройство
```bash
adb install -r BluZ/build/outputs/apk/debug/<имя>.apk
```

## Ключ Yandex MapKit

1. Зарегистрироваться на https://developer.tech.yandex.ru/.
2. Создать ключ для сервиса «MapKit — мобильный SDK».
3. Ограничить ключ пакетом `ru.starline.bluz`.
4. Записать в `local.properties` как `MAPKIT_API_KEY=...`.

Для загрузки тайлов нужно разрешение `INTERNET` (есть в манифесте).

## Прибор BluZ

BLE-прибор с именем `BluZ`, сервис `0000fe80-cc7a-482a-984a-7f2ed5b3e58f`, MTU 251. Формат кадров и команд —
в [BLE_PROTOCOL.md](BLE_PROTOCOL.md). Прошивка и схемы — в соседних каталогах репозитория
(`stm32cubeide/`, `kicad/`, `FreeCAD/`).

## Документация

| Документ | Содержимое |
|----------|-----------|
| [ARCHITECTURE.md](ARCHITECTURE.md) | классы, слои, потоки данных, состояние, подключение, БД, сервис |
| [BLE_PROTOCOL.md](BLE_PROTOCOL.md) | протокол обмена с прибором |
| [UI_ELEMENTS.md](UI_ELEMENTS.md) | экраны и элементы интерфейса |
| [DEVELOPER_GUIDE.md](DEVELOPER_GUIDE.md) | типовые задачи, сборка, отладка, подводные камни |
| [AutoCalib_PeakDetection_Math.md](AutoCalib_PeakDetection_Math.md) | математика автокалибровки |
