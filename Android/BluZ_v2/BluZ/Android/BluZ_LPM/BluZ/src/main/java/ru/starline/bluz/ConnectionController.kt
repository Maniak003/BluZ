package ru.starline.bluz

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Автомат подключения к прибору (`bluetooth.connectionController`). Единственный, кто решает,
 * когда создавать и когда закрывать GATT-соединение; таймеры и переходы живут на главном потоке.
 *
 * ```
 * IDLE / NO_PERMISSIONS / NO_MAC / BLUETOOTH_OFF  --(всё готово)-->  CONNECTING
 * CONNECTING --(CCCD записан)--> ONLINE      --(hw info отклонён)--> REJECTED
 * CONNECTING | ONLINE | REJECTED --(разрыв, ошибка, таймаут 30 с)--> BACKOFF --(1.5 с)--> CONNECTING
 * ```
 *
 * Входы: приложение запущено ([start]/[stop]), разрешения ([setPermissionsGranted]), MAC
 * ([BluetoothInterface.macAddress] + [restart]), адаптер вкл/выкл (broadcast). При любом
 * изменении [reconcile] сверяет их с текущим состоянием.
 *
 * Рукопожатие (hw info, первый кадр) ведёт [BluetoothInterface]; о результате он сообщает
 * через [onLinkReady] и [onRejected]. Отклонённый прибор не переподключается: ошибка не лечится
 * повтором, пользователь получает сообщение.
 *
 * [start], [stop], [pauseForScan], [resumeAfterScan], [restart], [setPermissionsGranted] вызываются с главного потока;
 * `onLink*` и [onRejected] можно вызывать из любого.
 */
class ConnectionController(
    private val bluetooth: BluetoothInterface,
    private val context: Context,
) {
    enum class State { IDLE, NO_PERMISSIONS, NO_MAC, BLUETOOTH_OFF, CONNECTING, ONLINE, BACKOFF, REJECTED }

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var scanning = false
    private var permissionsGranted = false
    private var adapterReceiverRegistered = false

    var state = State.IDLE
        private set

    private val _macMissing = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Приложение запущено, а MAC не задан: UI должен показать подсказку и открыть настройки. */
    val macMissing: SharedFlow<Unit> = _macMissing.asSharedFlow()

    private val connectTimeout = Runnable { fail("Connect timeout.") }
    private val retry = Runnable {
        if (state == State.BACKOFF) {
            state = State.IDLE
            reconcile()
        }
    }
    private val adapterReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = reconcile()
    }

    /** Запуск автоподключения при старте приложения. */
    fun start() {
        if (!adapterReceiverRegistered) {
            ContextCompat.registerReceiver(
                context, adapterReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            adapterReceiverRegistered = true
        }
        AppLogStore.append("Start BLE connection.", 4)
        running = true
        reconcile()
    }

    /** Закрывает соединение и больше не подключается (выход из приложения). */
    fun stop() {
        running = false
        reconcile()
    }

    /** Сканирование эфира: закрывает соединение и не подключается, пока сканы не закончатся. */
    fun pauseForScan() {
        scanning = true
        reconcile()
    }

    fun resumeAfterScan() {
        scanning = false
        reconcile()
    }

    /** Пользователь выбрал прибор или сменил MAC: рвёт текущее соединение и подключается заново. */
    fun restart() {
        scanning = false
        cancelTimers()
        bluetooth.destroyDevice()
        state = State.IDLE
        reconcile()
    }

    fun setPermissionsGranted(granted: Boolean) {
        permissionsGranted = granted
        reconcile()
    }

    /**
     * GATT настроен: MTU согласован, уведомления включены. Дальше работает рукопожатие.
     * [source] - GATT, приславший событие; событие закрытого или заменённого GATT игнорируется.
     */
    fun onLinkReady(source: BluetoothGatt?) {
        handler.post {
            if (state == State.CONNECTING && bluetooth.isCurrentGatt(source)) {
                handler.removeCallbacks(connectTimeout)
                state = State.ONLINE
            }
        }
    }

    /** Разрыв связи или ошибка настройки GATT: закрыть соединение и повторить позже. */
    fun onLinkFailed(source: BluetoothGatt?, reason: String) {
        handler.post { if (bluetooth.isCurrentGatt(source)) fail(reason) }
    }

    /** Прибор не прошёл рукопожатие: соединение остаётся, повторы не нужны. */
    fun onRejected() {
        handler.post {
            if (state == State.ONLINE) state = State.REJECTED
        }
    }

    private fun reconcile() {
        val blocked = when {
            !running || scanning -> State.IDLE
            !permissionsGranted -> State.NO_PERMISSIONS
            !bluetooth.macConfigured -> State.NO_MAC
            !bluetooth.adapterEnabled -> State.BLUETOOTH_OFF
            else -> null
        }
        if (blocked != null) {
            enter(blocked)
        } else if (state.canConnect()) {
            connect()
        }
    }

    private fun enter(blocked: State) {
        if (state == blocked) return
        cancelTimers()
        bluetooth.destroyDevice()
        state = blocked
        when (blocked) {
            State.NO_MAC -> {
                AppLogStore.append("MAC address not set.", 0)
                _macMissing.tryEmit(Unit)
            }
            State.BLUETOOTH_OFF -> {
                AppLogStore.append("Bluetooth is off.", 0)
                Toast.makeText(context, R.string.bt_toast_disabled, Toast.LENGTH_LONG).show()
            }
            else -> Unit
        }
    }

    private fun connect() {
        state = State.CONNECTING
        handler.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS)
        val created = try {
            bluetooth.initLeDevice()
        } catch (e: Exception) {
            /* Некорректный MAC или отозванное разрешение: без перехвата упало бы приложение */
            AppLogStore.append("Connect error: ${e.message}", 0)
            false
        }
        if (!created) fail("Gatt create failed.")
    }

    private fun fail(reason: String) {
        if (state != State.CONNECTING && state != State.ONLINE && state != State.REJECTED) return
        AppLogStore.append("Connection failed: $reason", 1)
        cancelTimers()
        bluetooth.destroyDevice()
        state = State.BACKOFF
        handler.postDelayed(retry, RETRY_DELAY_MS)
    }

    private fun cancelTimers() {
        handler.removeCallbacks(connectTimeout)
        handler.removeCallbacks(retry)
    }

    private fun State.canConnect() =
        this == State.IDLE || this == State.NO_PERMISSIONS || this == State.NO_MAC || this == State.BLUETOOTH_OFF

    private companion object {
        /** Максимум на connect, discoverServices, MTU и запись CCCD. */
        const val CONNECT_TIMEOUT_MS = 30_000L
        /** Пауза после закрытия GATT перед новой попыткой. */
        const val RETRY_DELAY_MS = 1_500L
    }
}
