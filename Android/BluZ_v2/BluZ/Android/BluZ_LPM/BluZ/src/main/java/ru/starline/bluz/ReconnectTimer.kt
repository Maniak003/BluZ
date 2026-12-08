package ru.starline.bluz

import android.util.Log
import java.util.Timer
import java.util.TimerTask

/**
 * Таймер автоматического переподключения к прибору по BLE. Принадлежит [BluetoothInterface]
 * (`bluetooth.reconnectTimer`).
 *
 * Каждые 10 секунд (с начальной задержкой 2 сек) вызывает [tick]:
 *  - Если нет runtime-разрешений ([permissionsGranted] == false) — помечает связь потерянной
 *  - Если `bluetooth.terminateRequested` — `System.exit(0)` (Bluetooth выключен)
 *  - Иначе если `bluetooth.connected == false` → `destroyDevice() + initLeDevice()` —
 *    попытка переподключения
 *  - Иначе проверяет, что прибор ответил на запрос hw info и прислал первый кадр после команды 13
 *    ([BluetoothInterface.checkHandshakeTimeout])
 *
 * Останавливается через [stopTimer]. Используется в обработчиках смены MAC, выхода
 * и переключения сценариев.
 */
class ReconnectTimer(private val bluetooth: BluetoothInterface) {
    private var timer: Timer? = null
    private var isRunning: Boolean = false
    private var launched: Boolean = false

    /** Все runtime-разрешения для BLE получены; до этого момента реконнект не выполняется. */
    @Volatile
    var permissionsGranted: Boolean = false

    /**
     * Первый запуск таймера после старта приложения или получения разрешений. Повторный вызов
     * игнорируется до [release].
     *
     * @param onMacMissing вызывается, если MAC прибора не задан — таймер при этом не стартует
     */
    fun launch(onMacMissing: () -> Unit) {
        if (launched) return
        launched = true
        AppLogStore.append("Start BLE timer.", 4)
        bluetooth.terminateRequested = false
        Log.d("BluZ-BT", "mac addr: " + bluetooth.macAddress)

        if (bluetooth.macAddress.length == 17 && bluetooth.macAddress[0] != 'X') {
            Log.d("BluZ-BT", "Start timer")
            startTimer()
        } else {
            AppLogStore.append("MAC address not set.", 0)
            onMacMissing()
        }
    }

    /** Старт таймера. Защита от дубля через [isRunning]. Период 10 сек, начальная задержка 2 сек. */
    fun startTimer() {
        if (!isRunning) {
            timer?.cancel() // на всякий случай
            timer = Timer().also { newTimer ->
                newTimer.schedule(object : TimerTask() {
                    override fun run() = tick()
                }, 2000, 10000)
            }
            isRunning = true
        }
    }

    /** Останавливает таймер, отменяет pending TimerTask. Безопасно вызывать многократно. */
    fun stopTimer() {
        if (isRunning) {
            isRunning = false
            timer?.purge()
            timer?.cancel()
        }
    }

    /** Останавливает таймер и разрешает следующий [launch] (выход из приложения). */
    fun release() {
        stopTimer()
        launched = false
    }

    private fun tick() {
        if (permissionsGranted) {
            if (bluetooth.terminateRequested) {     // Завершение приложения
                System.exit(0)
            }
            if (bluetooth.connected) {
                bluetooth.checkHandshakeTimeout()
            } else {
                bluetooth.destroyDevice()
                bluetooth.initLeDevice()
            }
        } else {
            bluetooth.connected = false
        }
    }
}
