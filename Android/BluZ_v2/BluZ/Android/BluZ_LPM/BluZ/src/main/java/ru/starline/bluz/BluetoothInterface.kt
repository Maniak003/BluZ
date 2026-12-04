package ru.starline.bluz

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.widget.EditText
import android.widget.Toast
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.round
import kotlin.system.exitProcess

/*
 UUIDs generated from the random UUID generator:
 BLUZ_UUID : 0000fe80-cc7a-482a-984a-7f2ed5b3e58f
 RX_UUID   : 0000fe81-8e22-4541-9d4c-21edae82ed19
 TX_UUID   : 0000fe82-8e22-4541-9d4c-21edae82ed19
*/

/**
 * BLE-стек приложения: подключение к прибору BluZ через GATT, сборка фреймов из MTU-чанков,
 * проверка CRC и эмиссия [DeviceFrame] подписчикам.
 *
 * **UUIDs:**
 *  - Service: `0000fe80-cc7a-482a-984a-7f2ed5b3e58f`
 *  - RX (notify, приём от прибора): `0000fe81-8e22-4541-9d4c-21edae82ed19`
 *  - TX (write, отправка команд): `0000fe82-8e22-4541-9d4c-21edae82ed19`
 *
 * **Реактивные потоки:**
 *  - [deviceFrameUpdates]: [SharedFlow] — завершённые фреймы для владельца состояния
 *  - [status]: [StateFlow] — текущее состояние подключения ([BleStatus])
 *
 * **Жизненный цикл соединения** (см. [initLeDevice]):
 *  1. `connectGatt(autoConnect=false)` → onConnectionStateChange(CONNECTED)
 *  2. `discoverServices` → onServicesDiscovered
 *  3. `requestMtu(251)` → onMtuChanged
 *  4. `setCharacteristicNotification(RX, true)` и запись CCCD — готово к приёму
 *  5. onDescriptorWrite → команда 10 (hw info): до ответа остальные фреймы игнорируются; если версия
 *     протокола не 1 или ответа нет за 6 с — прибор отклоняется ([rejectDevice]), команды ему не шлются.
 *     [BleStatus.Connected] выставляется только после ответа с поддерживаемой версией,
 *     затем запрашивается полный кадр: спектр (команда 11) или дозиметр (команда 12)
 *
 * **Формат фрейма** — см. DEVELOPER_GUIDE.md раздел 5.2 или комментарии в [globalObj].
 * Многопакетный (MTU 251, payload 248): первый байт каждого MTU-пакета — порядковый номер
 * (0 = старт нового фрейма). [processIncomingPacket] собирает их в общий буфер и при
 * получении ожидаемого финального пакета эмитит [DeviceFrame].
 *
 * **Команды отправки** — [sendCommand]. Командные коды 0..12 описаны в DEVELOPER_GUIDE.md
 * раздел 5.3. Для команд с параметрами заполняется [sendBuffer] заранее.
 *
 * **Reconnect.** [GO.tmFull] (`intervalTimer`) каждые 10 секунд проверяет [connected];
 * если false → `destroyDevice() + initLeDevice()`.
 *
 * **Discovery-режим** (поиск всех приборов в эфире) — отдельный API [scanForDevices].
 * Старый [startScan] оставлен для совместимости.
 */
class BluetoothInterface {
    private var LEMACADDRESS: String = ""
    private val BTM = GO.mainContext.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val BTA = BTM.adapter
    private val BTS = BTA.bluetoothLeScanner
    lateinit var txtMACADDRESS: EditText
    private var gatt: BluetoothGatt? = null
    private var device: BluetoothDevice? = null
    private var writeBuffer: ArrayList<ByteArray>? = null
    private val MAX_MTU: Int = 251
    private val payloadSize: Int = MAX_MTU - 3
    private val SUPPORTED_PROTOCOL_MAJOR: UInt = 1u
    private val HW_INFO_TIMEOUT_MS: Long = 6000L
    private val CONFIG_WRITE_CONFIRM_TIMEOUT_MS: Long = 7_000L
    /** Интервал автонотификации прибора в секундах, задаётся после рукопожатия (0 - выключено) */
    private val NOTIFICATION_INTERVAL_S: Int = 5
    private var writePending = false
    var connected: Boolean = false
    private val callbackHandler = Handler(Looper.getMainLooper())
    private val configWriteLock = Any()
    private var pendingConfigWrite: PendingConfigWrite? = null

    private data class PendingConfigWrite(
        val onResponse: () -> Unit,
        val onFailure: () -> Unit,
        val timeout: Runnable,
        var sentAtElapsedRealtimeMs: Long = 0L
    )

    class ConfigWriteRequest internal constructor(private val cancelAction: () -> Unit) {
        fun cancel() = cancelAction()
    }

    private val BLUETOOTH_LE_CCCD = java.util.UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private val BLUETOOTH_BLUZ_SERVICE = java.util.UUID.fromString("0000fe80-cc7a-482a-984a-7f2ed5b3e58f")
    private val BLUETOOTH_BLUZ_CHAR_R = java.util.UUID.fromString("0000fe81-8e22-4541-9d4c-21edae82ed19")
    private val BLUETOOTH_BLUZ_CHAR_W = java.util.UUID.fromString("0000fe82-8e22-4541-9d4c-21edae82ed19")
    private var rdCharacteristic: BluetoothGattCharacteristic? = null
    private var wrCharacteristic: BluetoothGattCharacteristic? = null

    @OptIn(ExperimentalUnsignedTypes::class)
    var sendBuffer = UByteArray(255)

    private val _deviceFrameUpdates = MutableSharedFlow<DeviceFrameUpdate>(replay = 1, extraBufferCapacity = 4)
    val deviceFrameUpdates: SharedFlow<DeviceFrameUpdate> = _deviceFrameUpdates.asSharedFlow()

    /** BLE connection state observable by the UI layer. */
    private val _status = MutableStateFlow<BleStatus>(BleStatus.Disconnected)
    val status: StateFlow<BleStatus> = _status
    private val _rssiDbm = MutableStateFlow<Int?>(null)
    val rssiDbm: StateFlow<Int?> = _rssiDbm

    // --- Scan ---

    val leScanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            super.onScanResult(callbackType, result)
            GO.drawLOG.appendAppLogs("Scan callback.", 5)
            if (result.device == null || TextUtils.isEmpty(result.device.name)) return
            Log.d("BluZ-BT", "${result.device.name} ${result.device.address}")
            if (result.device.name == GO.propCfgBLEDeviceName) {
                LEMACADDRESS = result.device.address
                GO.drawLOG.appendAppLogs("Found MAC: $LEMACADDRESS.", 4)
                MainScope().launch {
                    withContext(Dispatchers.Main) {
                        txtMACADDRESS.setText(LEMACADDRESS)
                        GO.scanButton.setTextColor(GO.mainContext.resources.getColor(R.color.buttonTextColor, GO.mainContext.theme))
                        GO.scanButton.setText(GO.mainContext.getString(R.string.textScan))
                    }
                }
                BTS.stopScan(this)
            }
        }
    }

    /**
     * **Legacy.** Сканирует BLE-эфир до первого устройства с именем `"BluZ"`, подставляет
     * найденный MAC в `textMAC` и останавливает скан. Используется ТОЛЬКО старым кодом —
     * новый UI выбора прибора работает через [scanForDevices] (накопительный режим).
     *
     * @param textMAC EditText в Settings, куда подставляется MAC. Хранится в [txtMACADDRESS]
     *  для использования в `leScanCallback`.
     */
    @SuppressLint("MissingPermission")
    fun startScan(textMAC: EditText) {
        txtMACADDRESS = textMAC
        GO.drawLOG.appendAppLogs("Request scan LE.", 3)
        GO.tmFull.stopTimer()
        destroyDevice()
        connected = false
        MainScope().launch {
            withContext(Dispatchers.Main) {
                textMAC.setText(GO.mainContext.getString(R.string.defaultMAC))
            }
        }
        if (!BTA.isEnabled) {
            GO.drawLOG.appendAppLogs("BLE disable.", 0)
            MainScope().launch {
                withContext(Dispatchers.Main) {
                    Toast.makeText(GO.mainContext, GO.mainContext.getString(R.string.bt_toast_disabled), Toast.LENGTH_LONG).show()
                    GO.scanButton.setTextColor(GO.mainContext.resources.getColor(R.color.buttonTextColor, GO.mainContext.theme))
                    GO.scanButton.text = GO.mainContext.getString(R.string.textScan)
                    launch {
                        kotlinx.coroutines.delay(3000L)
                        exitProcess(-1)
                    }
                }
            }
        } else {
            GO.drawLOG.appendAppLogs("Start scan LE.", 3)
            BTS.startScan(leScanCallback)
            Log.d("BluZ-BT", "LE scanning.")
        }
    }

    /** Останавливает [leScanCallback] (используется парно с [startScan]). */
    @SuppressLint("MissingPermission")
    fun stopScan() {
        BTS.stopScan(leScanCallback)
        GO.drawLOG.appendAppLogs("Stop scan.", 1)
    }

    /** Discovery-режим: ищет ВСЕ устройства с именем `BluZ` в течение `durationMs`.
     *  - `onFound(mac)` вызывается при каждом НОВОМ обнаружении (без дублей).
     *  - `onComplete()` — когда сканирование закончилось (по таймауту или отмене через `cancel()` на возвращённой Job).
     *  Все callback-и приходят на главный поток. */
    @SuppressLint("MissingPermission")
    fun scanForDevices(
        durationMs: Long,
        onFound: (String) -> Unit,
        onComplete: () -> Unit
    ): kotlinx.coroutines.Job {
        val found = linkedSetOf<String>()
        val discoveryCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                super.onScanResult(callbackType, result)
                if (result.device == null || TextUtils.isEmpty(result.device.name)) return
                if (result.device.name == GO.propCfgBLEDeviceName) {
                    val mac = result.device.address
                    if (found.add(mac)) {
                        GO.drawLOG.appendAppLogs("Discovery: found $mac", 4)
                        MainScope().launch { onFound(mac) }
                    }
                }
            }
        }
        if (!BTA.isEnabled) {
            GO.drawLOG.appendAppLogs("BLE disable.", 0)
            return MainScope().launch { onComplete() }
        }
        GO.tmFull.stopTimer()
        destroyDevice()
        connected = false
        GO.drawLOG.appendAppLogs("Start discovery scan ($durationMs ms).", 3)
        BTS.startScan(discoveryCallback)
        val job = MainScope().launch {
            try {
                kotlinx.coroutines.delay(durationMs)
            } finally {
                try { BTS.stopScan(discoveryCallback) } catch (e: Exception) {
                    GO.drawLOG.appendAppLogs("stopScan error: ${e.message}", 2)
                }
                GO.drawLOG.appendAppLogs("Discovery finished. ${found.size} device(s).", 3)
                onComplete()
            }
        }
        return job
    }

    // --- Connect ---

    /**
     * Подключается к прибору по `GO.LEMAC` через GATT.
     *
     * **Шаги:**
     *  1. Валидация MAC (длина 17, не начинается с 'X')
     *  2. `bluetoothAdapter.getRemoteDevice(mac).connectGatt(autoConnect=false)`
     *  3. Дальше работает [gattCallback]: onConnectionStateChange → discoverServices →
     *     onServicesDiscovered → requestMtu(251) → onMtuChanged → setCharacteristicNotification
     *  4. Эмитит в [_status]: `Connecting` → `Connected`
     *
     * **Подводный камень.** Если уже было соединение (например при ping другого MAC) —
     * сначала вызвать [destroyDevice]. Иначе будет race.
     */
    @SuppressLint("MissingPermission")
    fun initLeDevice() {
        if (GO.LEMAC.length != 17 || GO.LEMAC[0] == 'X') {
            MainScope().launch {
                withContext(Dispatchers.Main) {
                    Toast.makeText(GO.mainContext, GO.mainContext.getString(R.string.bt_toast_mac_not_set), Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        writeBuffer = ArrayList()
        Log.d("BluZ-BT", "Accept connect...")
        GO.drawLOG.appendAppLogs("Accept connect.", 1)
        if (!BTA.isEnabled) {
            MainScope().launch {
                withContext(Dispatchers.Main) {
                    Toast.makeText(GO.mainContext, GO.mainContext.getString(R.string.bt_toast_disabled_terminated), Toast.LENGTH_LONG).show()
                }
            }
            GO.needTerminate = true
            return
        }
        /* Старый GATT обязан быть закрыт: после close() его колбэки до нас не доходят */
        destroyDevice()
        device = BTA.getRemoteDevice(GO.LEMAC.uppercase())
        GO.drawLOG.appendAppLogs("MAC:${GO.LEMAC}, Status: ${BTA.state}", 1)
        if (device == null) {
            Log.i("BluZ-BT", "Error: Device: ${GO.LEMAC} not connected.")
            GO.drawLOG.appendAppLogs("Device not connect.", 0)
            return
        }
        Log.i("BluZ-BT", "Try gatt connect.")
        GO.drawLOG.appendAppLogs("Try gatt connect.", 1)
        resetHandshake()
        _status.tryEmit(BleStatus.InitBLE)
        gatt = device?.connectGatt(GO.mainContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            Log.i("BluZ-BT", "Error: Gatt create failed.")
            GO.drawLOG.appendAppLogs("Gatt create failed.", 0)
        }
    }

    // --- Handshake hw info ---

    /* Рукопожатие: после подключения запрашиваем hw info, до ответа остальные фреймы игнорируются */
    @Volatile private var hwState = HwInfoState.IDLE
    private var hwRequestedAt = 0L
    /** Момент включения автонотификации (команда 13) и признак того, что после неё пришёл первый кадр */
    private var notifyRequestedAt = 0L
    @Volatile private var firstFrameSeen = false

    /* Переходы состояния рукопожатия идут из потоков таймера и GATT, поэтому под общей блокировкой */
    /** Сброс рукопожатия: при каждом разрыве и перед каждым новым подключением. */
    @Synchronized
    private fun resetHandshake() {
        hwState = HwInfoState.IDLE
        GO.deviceReady = false
    }

    /**
     * Переводит рукопожатие в ожидание ответа hw info.
     *
     * @return false, если рукопожатие в этом соединении уже начато (повторный `onDescriptorWrite`)
     */
    @Synchronized
    private fun beginHandshake(): Boolean {
        if (hwState != HwInfoState.IDLE) return false
        hwRequestedAt = SystemClock.elapsedRealtime()
        hwState = HwInfoState.PENDING
        return true
    }

    /**
     * Вызывается тиком [MyTimerTask]: если ответа на hw info или первого кадра после команды 13
     * нет дольше [HW_INFO_TIMEOUT_MS] - отказ.
     */
    @Synchronized
    fun checkHandshakeTimeout() {
        if (hwState == HwInfoState.PENDING
            && SystemClock.elapsedRealtime() - hwRequestedAt >= HW_INFO_TIMEOUT_MS) {
            rejectDevice("Device did not answer the hardware info request. Please update the device firmware.")
        } else if (hwState == HwInfoState.READY && !firstFrameSeen
            && SystemClock.elapsedRealtime() - notifyRequestedAt >= HW_INFO_TIMEOUT_MS) {
            rejectDevice("Device did not send data after the notification interval was set. Please reconnect the device.")
        }
    }

    /** Ответ на запрос hw info: запоминаем версию протокола и проверяем, что она нам известна. */
    @Synchronized
    private fun onHardwareInfo(major: UInt, minor: UInt) {
        if (hwState != HwInfoState.PENDING) return
        GO.whVersInfo = major
        when {
            major > SUPPORTED_PROTOCOL_MAJOR ->
                rejectDevice("Device protocol version $major.$minor is newer than the app supports. Please update the app.")
            major < SUPPORTED_PROTOCOL_MAJOR ->
                rejectDevice("Device protocol version $major.$minor is not supported. Please update the device firmware.")
            else -> {
                /* Минорная версия только для диагностики: совместимость определяет мажорная */
                GO.drawLOG.appendAppLogs("Proto version: $major.$minor", 1)
                hwState = HwInfoState.READY
                _status.tryEmit(BleStatus.Connected)
                notifyRequestedAt = SystemClock.elapsedRealtime()
                firstFrameSeen = false
                setNotificationInterval(NOTIFICATION_INTERVAL_S, true)
            }
        }
    }

    /**
     * Прибор не поддерживается (нет ответа или неизвестная версия): пишем пользователю и дальше
     * игнорируем все данные. Соединение не рвём, иначе таймер переподключения будет
     * повторять попытку бесконечно.
     */
    @Synchronized
    private fun rejectDevice(message: String) {
        hwState = HwInfoState.REJECTED
        Log.w("BluZ-BT", message)
        GO.drawLOG.appendAppLogs(message, 0)
        MainScope().launch {
            withContext(Dispatchers.Main) {
                Toast.makeText(GO.mainContext, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    // --- GATT callback ---

    @OptIn(ExperimentalUnsignedTypes::class)
    private val gattCallback = object : BluetoothGattCallback() {
        /* Accumulation state for multi-MTU frames */
        private var idxArray: Int = 0
        private var numberMTU: Int = 0
        private var frameHeaderReceivedAtMs: Long = 0L
        private var dataType: Int = 0
        private var checkSum: UShort = 0u
        private var spectrumResolution: Int = 1024
        private var historyResolution: Int = 1024
        private val receiveData = UByteArray(17812)

        /* Per-frame header fields parsed from the first MTU packet */
        private var totalPulses: UInt = 0u
        private var pulsesPerSec: UInt = 0u
        private var measurementTime: UInt = 0u
        private var avgCps: Float = 0f
        private var temperature: Float = 0f
        private var batteryVoltage: Float = 0f
        private var spectrometerRunning: Boolean = false
        private var inhibitAlarm: Boolean = false

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    Log.i("BluZ-BT", "Gatt connect success.")
                    GO.drawLOG.appendAppLogs("Gatt success. pid=${android.os.Process.myPid()}", 3)
                    if (!gatt.discoverServices()) {
                        Log.e("BluZ-BT", "Error: Discover service failed.")
                        GO.drawLOG.appendAppLogs("Discover service failed.", 0)
                    }
                    if (!gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)) {
                        Log.e("BluZ-BT", "High priority set failed.")
                    }
                    _status.tryEmit(BleStatus.Connecting)
                    gatt.readRemoteRssi()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    Log.i("BluZ-BT", "Disconnect.")
                    GO.drawLOG.appendAppLogs("Disconnect.", 1)
                    destroyDevice()
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            Log.d("BluZ-BT", "servicesDiscovered, status $status")
            GO.drawLOG.appendAppLogs("servicesDiscovered, status $status", 1)
            writePending = false
            var charFlag = false
            for (gattService in gatt.services) {
                GO.drawLOG.appendAppLogs("${gattService.uuid}", 4)
                for (ch in gattService.characteristics) {
                    GO.drawLOG.appendAppLogs("-${ch.uuid} prop=${ch.properties}", 4)
                }
                if (gattService.uuid == BLUETOOTH_BLUZ_SERVICE) {
                    wrCharacteristic = gattService.getCharacteristic(BLUETOOTH_BLUZ_CHAR_W)
                    rdCharacteristic = gattService.getCharacteristic(BLUETOOTH_BLUZ_CHAR_R)
                    GO.drawLOG.appendAppLogs("gatt Characteristics Ok.", 3)
                    charFlag = true
                }
            }
            if (!charFlag) GO.drawLOG.appendAppLogs("Characteristics not found.", 0)
            if (!gatt.requestMtu(MAX_MTU)) {
                GO.drawLOG.appendAppLogs("Error set MTU.", 0)
            } else {
                GO.initBT = true
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt?, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.characteristic !== rdCharacteristic) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.e("BluZ-BT", "Error: Write characteristic failed.")
                GO.drawLOG.appendAppLogs("Write characteristic failed.", 0)
            } else {
                Log.i("BluZ-BT", "Connect success.")
                GO.drawLOG.appendAppLogs("Write characteristic Ok.", 3)
                connected = true
                if (beginHandshake()) {
                    GO.drawLOG.appendAppLogs("Request HW info.", 1)
                    sendCommand(10u)
                }
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt?, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (!connected || wrCharacteristic == null) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.i("BluZ-BT", "write finished, status=$status")
                return
            }
            if (characteristic === wrCharacteristic) {
                Log.d("BluZ-BT", "write finished, status=$status")
                writeNext()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            Log.d("BluZ-BT", "mtu size $mtu, status $status")
            GO.drawLOG.appendAppLogs("mtu $mtu status $status", 3)
            if (wrCharacteristic == null) {
                GO.drawLOG.appendAppLogs("characteristic not writable - 1", 0)
                return
            }
            val writeProps = wrCharacteristic!!.properties
            if ((writeProps and (BluetoothGattCharacteristic.PROPERTY_WRITE +
                        BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) == 0) {
                GO.drawLOG.appendAppLogs("characteristic not writable - 2", 0)
                return
            }
            if (!gatt.setCharacteristicNotification(rdCharacteristic, true)) {
                GO.drawLOG.appendAppLogs("No notification for read characteristic", 0)
                return
            }
            val readDescriptor = rdCharacteristic!!.getDescriptor(BLUETOOTH_LE_CCCD) ?: run {
                GO.drawLOG.appendAppLogs("No BLUETOOTH_LE_CCCD descriptor", 0)
                return
            }
            val readProps = rdCharacteristic!!.properties
            val descriptorValue = when {
                (readProps and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0 -> {
                    GO.drawLOG.appendAppLogs("Enable read indication", 3)
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                }
                (readProps and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 -> {
                    GO.drawLOG.appendAppLogs("Enable read notification", 3)
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                }
                else -> {
                    GO.drawLOG.appendAppLogs("No ind/notify for read char ($readProps)", 0)
                    return
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val result = gatt.writeDescriptor(readDescriptor, descriptorValue)
                if (result != 0) GO.drawLOG.appendAppLogs("Failed to write descriptor", 4)
            } else {
                @Suppress("DEPRECATION")
                readDescriptor.value = descriptorValue
                if (!gatt.writeDescriptor(readDescriptor)) {
                    GO.drawLOG.appendAppLogs("Failed to write descriptor", 0)
                }
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt?, rssi: Int, status: Int) {
            _rssiDbm.value = rssi.takeIf { status == BluetoothGatt.GATT_SUCCESS }
        }

        /** Receives a notification packet, assembles multi-MTU frame, parses and emits DeviceFrame. */
        @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (characteristic !== rdCharacteristic) return
            @Suppress("DEPRECATION")
            val data = characteristic.value
            if (data == null || data.isEmpty()) return
            processIncomingPacket(data, gatt)
        }

        @SuppressLint("MissingPermission")
        /**
         * Собирает многопакетный BLE-фрейм из MTU-чанков, проверяет CRC, парсит поля и
         * публикует завершённый [DeviceFrame] владельцу состояния.
         *
         * **Алгоритм:**
         *  1. Первый байт каждого MTU-пакета — порядковый номер (0 = старт нового фрейма)
         *  2. Полезная нагрузка (`data[1..]`) копируется в накопительный буфер по смещению,
         *     зависящему от номера пакета
         *  3. По достижению ожидаемой длины (зависит от [DeviceFrame.frameType]) проверяется
         *     CRC (uint16 = `sum(bytes[0..len-3]) & 0xFFFF`, хранится в последних 2 байтах)
         *  4. Парсится header (58 байт), dosimeterData (512 байт), log (50×5 байт),
         *     spectrum/history (формат по байту 96, см. [SpectrumCodec])
         *  5. [decodeHardwareConfig] извлекает [HardwareConfig] из header'а
         *  6. Обработка состояния и публикация фрейма на главном потоке
         *
         * **Восстановление от сбоев.** Если порядковый номер не совпадает с ожидаемым —
         * текущая сборка отбрасывается, ждём следующего пакета с номером 0.
         */
        private fun processIncomingPacket(data: ByteArray, gatt: BluetoothGatt) {
            val packetReceivedAtElapsedRealtimeMs = SystemClock.elapsedRealtime()
            GO.drawLOG.appendAppLogs("onCharacteristicChanged", 5)
            if (hwState == HwInfoState.REJECTED) return
            /* First packet of a new frame starts with <B> (60, 66, 62) */
            if (data[0].toUByte() == 60.toUByte()
                && data[1].toUByte() == 66.toUByte()
                && data[2].toUByte() == 62.toUByte()
            ) {
                frameHeaderReceivedAtMs = packetReceivedAtElapsedRealtimeMs
                dataType = data[3].toInt()
                idxArray = 0
                checkSum = 0u
                /* Число MTU в кадре — байт 5 заголовка; кадр, не помещающийся в буфер, отбрасывается */
                numberMTU = data[5].toInt() and 0xFF
                if (numberMTU * (data.size - 4) > receiveData.size) numberMTU = 0
                when (dataType) {
                    0, 7 -> { spectrumResolution = 0; historyResolution = 0 }
                    1 -> { spectrumResolution = 1024; historyResolution = 0 }
                    2 -> { spectrumResolution = 2048; historyResolution = 0 }
                    3 -> { spectrumResolution = 4096; historyResolution = 0 }
                    4 -> { spectrumResolution = 0; historyResolution = 1024 }
                    5 -> { spectrumResolution = 0; historyResolution = 2048 }
                    6 -> { spectrumResolution = 0; historyResolution = 4096 }
                }
                totalPulses = ByteBuffer.wrap(data, 10, 4).order(ByteOrder.LITTLE_ENDIAN).int.toUInt()
                pulsesPerSec = ByteBuffer.wrap(data, 14, 4).order(ByteOrder.LITTLE_ENDIAN).int.toUInt()
                measurementTime = (data[18].toUByte().toUInt()
                    or (data[19].toUByte().toUInt() shl 8)
                    or (data[20].toUByte().toUInt() shl 16)
                    or (data[21].toUByte().toUInt() shl 24))
                avgCps = round(java.lang.Float.intBitsToFloat(
                    ByteBuffer.wrap(data, 22, 4).order(ByteOrder.LITTLE_ENDIAN).int) * 100) / 100
                temperature = java.lang.Float.intBitsToFloat(
                    ByteBuffer.wrap(data, 26, 4).order(ByteOrder.LITTLE_ENDIAN).int)
                batteryVoltage = round(java.lang.Float.intBitsToFloat(
                    ByteBuffer.wrap(data, 30, 4).order(ByteOrder.LITTLE_ENDIAN).int) * 100) / 100
                /* Флаги: бит 0 - запрет тревоги, бит 1 - спектрометр запущен */
                inhibitAlarm = (data[4].toUInt() and 1u) == 1u
                spectrometerRunning = (data[4].toUInt() and 2u) != 0u
                if (inhibitAlarm) {
                    Log.d("BluZ-BT", "Alarm disable")
                } else {
                    Log.d("BluZ-BT", "Alarm enable")
                }
                Log.d("BluZ-BT", "Frame start: type=$dataType mtu=$numberMTU pulses=$totalPulses voltage=$batteryVoltage")
            }

            if (numberMTU <= 0) {
                return   // no valid frame start (bad size in header)
            }
            numberMTU--
            /* Copy payload bytes (skip 5-byte footer; skip last 7 bytes on the final MTU for checksum) */
            val endOfData = if (numberMTU == 0) data.size - 7 else data.size - 5
            var idx = 0
            while (idx <= endOfData) {
                val b = data[idx++].toUByte()
                checkSum = (checkSum + b).toUShort()
                receiveData[idxArray++] = b
            }

            if (numberMTU > 0) return   // wait for remaining MTU packets
            val frameCompletedAtMs = SystemClock.elapsedRealtime()

            /* Verify checksum */
            val receivedCS = (data[242].toUByte().toUInt() or (data[243].toUByte().toUInt() shl 8)).toUShort()
            if (receivedCS != checkSum) {
                Log.e("BluZ-BT", "CS mismatch: got $receivedCS calculated $checkSum")
                GO.drawLOG.appendAppLogs("CS incorrect: $receivedCS vs $checkSum", 0)
                return
            }
            GO.drawLOG.appendAppLogs("CS correct: $checkSum", 3)
            if (dataType == 7) {
                onHardwareInfo(receiveData[6].toUInt(), receiveData[7].toUInt())
                return
            }
            if (hwState != HwInfoState.READY) {
                Log.d("BluZ-BT", "Frame ignored: hardware info not received yet")
                return
            }
            if (!firstFrameSeen && dataType !in 1..3) {
                return
            }
            gatt.readRemoteRssi()
            /* Decode hardware config from receiveData */
            val hardwareConfig = decodeHardwareConfig(receiveData)
            //Log.i("BluZ-BT", "Accuracy: ${hw.acquireValue}")

            /* Decode dosimeter histogram (512 uint16 values, offset 100 bytes) */
            val dosimeterData = DoubleArray(512) { i ->
                val base = 100 + i * 2
                (receiveData[base].toUInt() or (receiveData[base + 1].toUInt() shl 8)).toDouble()
            }

            /* Decode log entries (50 entries, 6 bytes each, offset 1124 bytes) */
            val logEntries = (0 until 50).map { i ->
                val base = 1124 + i * 6
                val tm = receiveData[base].toUInt() or
                        (receiveData[base + 1].toUInt() shl 8) or
                        (receiveData[base + 2].toUInt() shl 16) or
                        (receiveData[base + 3].toUInt() shl 24)
                val act = (receiveData[base + 4] + receiveData[base + 5]).toUByte()
                LogEntry(tm, act)
            }

            /* Decode spectrum / history (offset 1424 bytes) */
            val channels = spectrumResolution + historyResolution
            val decoded: DoubleArray? = if (channels > 0) {
                try {
                    SpectrumCodec.decode(receiveData.asByteArray(), 1424, idxArray, channels, receiveData[96].toInt())
                } catch (e: IllegalArgumentException) {
                    Log.e("BluZ-BT", "Spectrum decode error: ${e.message}")
                    GO.drawLOG.appendAppLogs("Spectrum decode error: ${e.message}", 0)
                    return
                }
            } else null
            val spectrumData: DoubleArray? = if (spectrumResolution > 0) decoded else null
            val historyData: DoubleArray? = if (historyResolution > 0) decoded else null

            val overload = (receiveData[97] and 8.toUByte()) != 0.toUByte()

            val initialConfiguration = !firstFrameSeen
            val frame = DeviceFrame(
                frameType = dataType,
                headerReceivedAtMs = frameHeaderReceivedAtMs,
                completedAtMs = frameCompletedAtMs,
                totalPulses = totalPulses,
                pulsesPerSec = pulsesPerSec,
                avgCps = avgCps,
                measurementTime = measurementTime,
                temperature = temperature,
                batteryVoltage = batteryVoltage,
                dosimeterData = dosimeterData,
                logEntries = logEntries,
                spectrumData = spectrumData,
                historyData = historyData,
                spectrometerRunning = spectrometerRunning,
                inhibitAlarm = inhibitAlarm,
                hardwareConfig = hardwareConfig,
                overload = overload,
                initialConfiguration = initialConfiguration
            )

            firstFrameSeen = true
            GO.deviceReady = true
            processDeviceFrame(frame)
        }

        @OptIn(ExperimentalUnsignedTypes::class)
        /**
         * Извлекает [HardwareConfig] из header'а собранного фрейма.
         *
         * Парсит коэффициенты полинома (float16 — конвертируется в Float), битовую
         * конфигурацию (LED/звук/вибро на каждом из 3 уровней), значения АЦП-порогов
         * (`comparator` — `((d[53] shl 8) or d[52]) and 0x3FFu` — 10-битное unsigned),
         * время и счётчик спектрометра.
         *
         * @param d Уже собранный буфер фрейма как [UByteArray].
         * @return [HardwareConfig] для подстановки в [DeviceFrame.hardwareConfig].
         */
        private fun decodeHardwareConfig(d: UByteArray): HardwareConfig {
            val flags0 = d[60].toUInt()
            val flags1 = d[61].toUInt()
            val specTime = ((d[89].toULong() shl 24) or (d[88].toULong() shl 16) or
                    (d[87].toULong() shl 8) or d[86].toULong()).toUInt()
            val specPulse = ((d[93].toULong() shl 24) or (d[92].toULong() shl 16) or
                    (d[91].toULong() shl 8) or d[90].toULong()).toUInt()
            var sampleTime = d[97].toUByte() and 7.toUByte()
            if (sampleTime > 7u) sampleTime = 1u
            return HardwareConfig(
                ledKvant = (flags0 and 1u) != 0u,
                soundKvant = (flags0 and 2u) != 0u,
                soundLevel1 = (flags0 and 4u) != 0u,
                soundLevel2 = (flags0 and 8u) != 0u,
                soundLevel3 = (flags0 and 16u) != 0u,
                vibroLevel1 = (flags0 and 32u) != 0u,
                vibroLevel2 = (flags0 and 64u) != 0u,
                vibroLevel3 = (flags0 and 128u) != 0u,
                autoStartSpectrometer = (flags1 and 1u) != 0u,
                click10 = (flags1 and 2u) != 0u,
                led10 = (flags1 and 4u) != 0u,
                level1 = (d[54].toUInt() or (d[55].toUInt() shl 8)).toInt(),
                level2 = (d[56].toUInt() or (d[57].toUInt() shl 8)).toInt(),
                level3 = (d[58].toUInt() or (d[59].toUInt() shl 8)).toInt(),
                cps2ur = ByteBuffer.wrap(d.asByteArray(), 46, 4).order(ByteOrder.LITTLE_ENDIAN).float,
                hVoltage = (((d[51].toUInt() shl 8) or d[50].toUInt()) and 0x3FFu).toUShort(),
                comparator = (((d[53].toUInt() shl 8) or d[52].toUInt()) and 0x3FFu).toUShort(),
                hvTempCoef = ((d[99].toUInt() shl 8) or d[98].toUInt()).toShort().toInt(),
                coef4096D = ByteBuffer.wrap(d.asByteArray(), 66, 4).order(ByteOrder.LITTLE_ENDIAN).float,
                coef4096E = ByteBuffer.wrap(d.asByteArray(), 70, 4).order(ByteOrder.LITTLE_ENDIAN).float,
                coef4096A = ByteBuffer.wrap(d.asByteArray(), 74, 4).order(ByteOrder.LITTLE_ENDIAN).float,
                coef4096B = ByteBuffer.wrap(d.asByteArray(), 78, 4).order(ByteOrder.LITTLE_ENDIAN).float,
                coef4096C = ByteBuffer.wrap(d.asByteArray(), 82, 4).order(ByteOrder.LITTLE_ENDIAN).float,
                acquireValue = ((d[95].toUInt() shl 8) or d[94].toUInt()).toUShort(),
                sampleTime = sampleTime,
                spectrometerTime = specTime,
                spectrometerPulse = specPulse
            )
        }
    }

    // --- Destroy ---

    /**
     * Идемпотентное освобождение GATT: `disconnect() + close()`, обнуление references,
     * очистка очереди записи. Эмитит `BleStatus.Disconnected`.
     *
     * Вызывается из `STATE_DISCONNECTED` коллбэка (там `disconnect()` уже ничего не делает),
     * из [intervalTimer] перед реконнектом, из [initLeDevice] и из [SettingsFragment.pingDevice]
     * при смене целевого MAC.
     */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun destroyDevice() {
        GO.drawLOG.appendAppLogs("BLE destroy.", 4)
        _rssiDbm.value = null
        device = null
        connected = false
        writePending = false
        writeBuffer?.let { synchronized(it) { it.clear() } }
        resetHandshake()
        _status.tryEmit(BleStatus.Disconnected)
        gatt?.disconnect()
        gatt?.close()
        gatt = null
    }

    // --- Write queue (fixed: no double-remove bug) ---

    /**
     * Достаёт следующий чанк из [writeBuffer] и шлёт через `wrCharacteristic.setValue + gatt.writeCharacteristic`.
     *
     * Очерёдность критична: BLE поддерживает только одну операцию записи за раз.
     * Очередной [writeNext] вызывается из `onCharacteristicWrite` callback (после подтверждения).
     */
    @SuppressLint("MissingPermission")
    private fun writeNext() {
        val chunk: ByteArray?
        synchronized(writeBuffer!!) {
            chunk = if (writeBuffer!!.isNotEmpty()) {
                writePending = true
                writeBuffer!!.removeAt(0)
            } else {
                writePending = false
                null
            }
        }
        chunk?.let { writeChunk(it) }
    }

    /** Шлёт один чанк; gatt и характеристика читаются один раз, т.к. destroyDevice() может обнулить gatt из другого потока. */
    @SuppressLint("MissingPermission")
    private fun writeChunk(chunk: ByteArray) {
        val g = gatt ?: return
        val ch = wrCharacteristic ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, chunk, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
        } else {
            @Suppress("DEPRECATION")
            ch.value = chunk
            @Suppress("DEPRECATION")
            if (!g.writeCharacteristic(ch)) {
                Log.e("BluZ-BT", "Write Characteristic error")
            }
        }
        Log.d("BluZ-BT", "write started, len=${chunk.size}")
    }

    /**
     * Команда 13: прибор шлёт автонотификацию раз в [seconds] секунд, 0 - не шлёт. После подключения интервал равен 0.
     * Ответ - кадр со спектром при [forceSpectrum] (как на команду 11) или кадр по состоянию прибора.
     */
    @Synchronized
    fun setNotificationInterval(seconds: Int, forceSpectrum: Boolean) {
        /* Свой буфер: общий sendBuffer заполняет экран настроек, рукопожатие не должно его портить */
        val packet = UByteArray(sendBuffer.size)
        packet[4] = seconds.coerceIn(0, 255).toUByte()
        packet[5] = if (forceSpectrum) 1u else 0u
        sendPacket(13u, packet)
    }

    /** Sends a command packet to the device, calculating checksum. */
    @OptIn(ExperimentalUnsignedTypes::class)
    /**
     * Отправляет управляющую команду прибору. Заполняет header `sendBuffer`:
     *  - `[0..2]` = `<S>` (0x3C 0x53 0x3E) — маркер начала
     *  - `[3]` = `cmd` — код команды
     *  - `[4..]` = параметры (заполняются caller-ом ДО вызова)
     *  - `[242..243]` = CRC (sum от 0..241, little-endian uint16)
     *
     * Шлёт через [write] (с разбиением на MTU-чанки).
     *
     * **Коды команд** (см. также DEVELOPER_GUIDE.md раздел 5.3):
     *  - 0 — Стоп, 1 — Очистить спектр, 2 — Старт/стоп спектрометра, 3 — Сброс дозиметра
     *  - 4 — Очистить логи, 5 — Запрос истории, 6 — Найти прибор (звук+вибро)
     *  - 7 — Передать реальное напряжение АКБ (параметр: float в `sendBuffer[4..7]`)
     *  - 8 — Очистить историю
     *  - 9 — Отключить тревогу временно
     *  - 10 - Запрос hw info (ответ - фрейм типа 7 с версией протокола).
     *  - 11 - Запрос кадра со спектром (ответ - фрейм типа 1..3, даже если спектрометр выключен).
     *  - 12 - Запрос кадра дозиметра (ответ - фрейм типа 0).
     *  - 13 - Интервал автонотификации: секунды в `sendBuffer[4]`, 0 - выключить; `sendBuffer[5]` бит 0 - forceSpectrum: ответ кадром со спектром, иначе кадром по состоянию прибора. См. [setNotificationInterval].
     *
     */
    @Synchronized
    fun sendCommand(cmd: UByte) = sendPacket(cmd, sendBuffer)

    @OptIn(ExperimentalUnsignedTypes::class)
    @Synchronized
    fun sendBatteryCalibration(voltage: Float) {
        val bytes = ByteBuffer.allocate(4).putFloat(voltage).array()
        for (index in bytes.indices) sendBuffer[4 + index] = bytes[index].toUByte()
        sendCommand(7u)
    }

    /**
     * Заполняет `sendBuffer` из текущих `GO.prop*` и шлёт `cmd_setup` (0u).
     * Раскладка соответствует прошивке (`bluz_app.c`, cmd_setup).
     */
    @OptIn(ExperimentalUnsignedTypes::class)
    @Synchronized
    fun sendConfig() = sendConfig(legacyHardwareConfig())

    @OptIn(ExperimentalUnsignedTypes::class)
    @Synchronized
    fun sendConfig(config: HardwareConfigValues) {
        val buf = sendBuffer
        fun put(offset: Int, bytes: ByteArray) { for (i in bytes.indices) buf[offset + i] = bytes[i].toUByte() }
        fun putInt(offset: Int, v: Int) = put(offset, ByteBuffer.allocate(4).putInt(v).array())
        fun putFloat(offset: Int, v: Float) = put(offset, ByteBuffer.allocate(4).putFloat(v).array())
        fun putUShort(offset: Int, value: Int) {
            val safeValue = value.coerceIn(0, 65535)
            buf[offset] = (safeValue and 255).toUByte()
            buf[offset + 1] = ((safeValue shr 8) and 255).toUByte()
        }

        putInt(4, config.level1)
        putInt(8, config.level2)
        putInt(12, config.level3)
        putFloat(16, config.cpsToMicroRoentgenPerHour)

        var bits = 0
        if (config.ledFeedbackEnabled) bits = bits or 0b00000001
        if (config.soundFeedbackEnabled) bits = bits or 0b00000010
        if (config.soundLevel1) bits = bits or 0b00000100
        if (config.soundLevel2) bits = bits or 0b00001000
        if (config.soundLevel3) bits = bits or 0b00010000
        if (config.vibrationLevel1) bits = bits or 0b00100000
        if (config.vibrationLevel2) bits = bits or 0b01000000
        if (config.vibrationLevel3) bits = bits or 0b10000000
        buf[20] = bits.toUByte()

        putFloat(43, config.calCoefficientD)
        putFloat(47, config.calCoefficientE)
        putFloat(51, config.calCoefficientA)
        putFloat(55, config.calCoefficientB)
        putFloat(59, config.calCoefficientC)

        putUShort(63, config.acquireValue)

        putUShort(33, config.highVoltage)
        putUShort(35, config.comparator)
        buf[37] = when (config.resolution) {
            SpectrumResolution.CHANNELS_1024 -> 0u
            SpectrumResolution.CHANNELS_2048 -> 1u
            SpectrumResolution.CHANNELS_4096 -> 2u
        }

        var b38 = if (config.autoStartSpectrometer) 1 else 0
        b38 = b38 or ((config.sampleTime.coerceIn(0, 7) and 7) shl 1)
        if (config.soundFeedbackEveryTenth) b38 = b38 or 16
        if (config.ledFeedbackEveryTenth) b38 = b38 or 32
        buf[38] = b38.toUByte()

        // Температурная коррекция ВВ, int16 LE, 0.001 кода DAC на °C, 0 - выключена
        val temperatureCoefficient = config.highVoltageTemperatureCoefficient.coerceIn(-32768, 32767)
        buf[65] = (temperatureCoefficient and 255).toUByte()
        buf[66] = ((temperatureCoefficient shr 8) and 255).toUByte()

        sendPacket(0u, buf)
    }

    private fun legacyHardwareConfig(): HardwareConfigValues = HardwareConfigValues(
        soundFeedbackEnabled = GO.propSoundKvant != 0,
        soundFeedbackEveryTenth = GO.propSoundKvant == 2,
        ledFeedbackEnabled = GO.propLedKvant != 0,
        ledFeedbackEveryTenth = GO.propLedKvant == 2,
        level1 = GO.propLevel1,
        level2 = GO.propLevel2,
        level3 = GO.propLevel3,
        soundLevel1 = GO.propSoundLevel1,
        soundLevel2 = GO.propSoundLevel2,
        soundLevel3 = GO.propSoundLevel3,
        vibrationLevel1 = GO.propVibroLevel1,
        vibrationLevel2 = GO.propVibroLevel2,
        vibrationLevel3 = GO.propVibroLevel3,
        autoStartSpectrometer = GO.propAutoStartSpectrometr,
        cpsToMicroRoentgenPerHour = GO.propCPS2UR,
        highVoltage = GO.propHVoltage.toInt(),
        highVoltageTemperatureCoefficient = GO.propHVTempCoef,
        comparator = GO.propComparator.toInt(),
        calCoefficientA = GO.propCoef4096A,
        calCoefficientB = GO.propCoef4096B,
        calCoefficientC = GO.propCoef4096C,
        calCoefficientD = GO.propCoef4096D,
        calCoefficientE = GO.propCoef4096E,
        resolution = when (GO.spectrResolution) {
            1 -> SpectrumResolution.CHANNELS_2048
            2 -> SpectrumResolution.CHANNELS_4096
            else -> SpectrumResolution.CHANNELS_1024
        },
        acquireValue = GO.aqureValue,
        sampleTime = GO.sampleTime,
    )

    /** Sends the full configuration and reports exactly one subsequent complete frame or a timeout. */
    @OptIn(ExperimentalUnsignedTypes::class)
    fun sendConfig(
        timeoutMs: Long = CONFIG_WRITE_CONFIRM_TIMEOUT_MS,
        onResponse: () -> Unit,
        onFailure: () -> Unit,
        config: HardwareConfigValues? = null,
    ): ConfigWriteRequest {
        if (!connected) {
            callbackHandler.post { onFailure() }
            return ConfigWriteRequest {}
        }

        lateinit var pending: PendingConfigWrite
        val timeout = Runnable { failConfigWrite(pending) }
        pending = PendingConfigWrite(onResponse, onFailure, timeout)
        val armed = synchronized(configWriteLock) {
            if (pendingConfigWrite != null) {
                false
            } else {
                pendingConfigWrite = pending
                callbackHandler.postDelayed(timeout, timeoutMs)
                true
            }
        }
        if (!armed) {
            callbackHandler.post { onFailure() }
            return ConfigWriteRequest {}
        }

        try {
            sendConfig(config ?: legacyHardwareConfig())
            // Очередь GATT может задержать отправку: чужой кадр после этой метки может быть принят за ответ.
            markConfigWriteSent(pending, timeoutMs)
        } catch (error: Exception) {
            Log.e("BluZ-BT", "Failed to send device configuration", error)
            GO.drawLOG.appendAppLogs("Failed to send device configuration: ${error.message}", 0)
            failConfigWrite(pending)
        }
        return ConfigWriteRequest { cancelConfigWrite(pending) }
    }

    private fun processDeviceFrame(frame: DeviceFrame) {
        val pending = synchronized(configWriteLock) {
            val pending = pendingConfigWrite ?: return@synchronized null
            val sentAt = pending.sentAtElapsedRealtimeMs
            if (sentAt == 0L || frame.headerReceivedAtMs < sentAt) {
                null
            } else {
                pendingConfigWrite = null
                callbackHandler.removeCallbacks(pending.timeout)
                pending
            }
        }
        callbackHandler.post {
            if (pending != null) {
                try {
                    pending.onResponse()
                } catch (error: Exception) {
                    Log.e("BluZ-BT", "Configuration response callback failed", error)
                }
            }
            _deviceFrameUpdates.tryEmit(
                DeviceFrameUpdate(
                    frame = frame,
                    shouldUpdateActiveConfig = frame.initialConfiguration || pending != null,
                )
            )
        }
    }

    private fun failConfigWrite(pending: PendingConfigWrite) {
        if (clearConfigWrite(pending)) callbackHandler.post { pending.onFailure() }
    }

    private fun cancelConfigWrite(pending: PendingConfigWrite) {
        clearConfigWrite(pending)
    }

    private fun clearConfigWrite(pending: PendingConfigWrite): Boolean {
        return synchronized(configWriteLock) {
            if (pendingConfigWrite !== pending) {
                false
            } else {
                pendingConfigWrite = null
                callbackHandler.removeCallbacks(pending.timeout)
                true
            }
        }
    }

    private fun markConfigWriteSent(pending: PendingConfigWrite, timeoutMs: Long) {
        synchronized(configWriteLock) {
            if (pendingConfigWrite !== pending) return
            pending.sentAtElapsedRealtimeMs = SystemClock.elapsedRealtime()
            callbackHandler.removeCallbacks(pending.timeout)
            callbackHandler.postDelayed(pending.timeout, timeoutMs)
        }
    }

    /** Заполняет заголовок и контрольную сумму пакета [buffer] и отправляет его. */
    @Synchronized
    private fun sendPacket(cmd: UByte, buffer: UByteArray) {
        /* Отклонённому прибору команды не шлём */
        if (hwState == HwInfoState.REJECTED) {
            GO.drawLOG.appendAppLogs("Command $cmd not sent: device is not supported.", 0)
            MainScope().launch {
                withContext(Dispatchers.Main) {
                    Toast.makeText(GO.mainContext, GO.mainContext.getString(R.string.bt_toast_cmd_unsupported), Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        buffer[0] = '<'.code.toUByte()
        buffer[1] = 'S'.code.toUByte()
        buffer[2] = '>'.code.toUByte()
        buffer[3] = cmd
        var cs: UShort = 0u
        for (i in 0..241) cs = (cs + buffer[i]).toUShort()
        buffer[242] = (cs and 255u).toUByte()
        buffer[243] = ((cs.toUInt() shr 8) and 255u).toUByte()
        write(buffer.toByteArray())
    }

    /**
     * Разбивает массив байт на MTU-чанки (по 248 байт = MTU-3 для GATT-заголовка)
     * и кладёт в [writeBuffer]. Если запись ещё не идёт ([writePending] == false) — стартует
     * [writeNext]. Дальше очередь обрабатывается через `onCharacteristicWrite` callback.
     *
     * @throws IOException если соединение не установлено или TX-характеристика null.
     */
    @SuppressLint("MissingPermission")
    @Throws(IOException::class)
    fun write(data: ByteArray) {
        if (!connected || wrCharacteristic == null) return
        var firstChunkToWrite: ByteArray? = null
        synchronized(writeBuffer!!) {
            val firstChunk = if (data.size <= payloadSize) data else data.copyOfRange(0, payloadSize)
            if (!writePending && writeBuffer!!.isEmpty()) {
                writePending = true
                firstChunkToWrite = firstChunk
            } else {
                writeBuffer!!.add(firstChunk)
                Log.d("BluZ-BT", "write queued, len=${firstChunk.size}")
            }
            if (data.size > payloadSize) {
                var i = 1
                while (i * payloadSize < data.size) {
                    val from = i * payloadSize
                    val to = minOf(from + payloadSize, data.size)
                    writeBuffer!!.add(data.copyOfRange(from, to))
                    i++
                }
            }
        }
        firstChunkToWrite?.let { writeChunk(it) }
    }

    private val mGattUpdateReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.i("BluZ-BT", "Broadcast.")
        }
    }
}

/** Состояние рукопожатия hw info после подключения. */
private enum class HwInfoState { IDLE, PENDING, READY, REJECTED }
