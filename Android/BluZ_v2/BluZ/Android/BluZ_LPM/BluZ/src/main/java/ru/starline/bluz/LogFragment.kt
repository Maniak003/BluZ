package ru.starline.bluz

import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Просмотр логов: application log ([AppLogStore]) и hardware log с прибора ([drawLogs.updateLogs]).
 *
 * **Layout:** `log_layout.xml`. Два ScrollView: верхний для app-лога с HTML-форматированием,
 * нижний — для hardware-лога (50 последних событий прибора).
 *
 * **Кнопки:**
 *  - Save App-log → экспорт в `/Documents/BluZ/applog_*.html`
 *  - Clear App-log — очистка накопленного журнала приложения
 *  - Clear HW-log → `sendCommand(4u)` — стереть лог в приборе
 *
 * Открывается из [SettingsFragment] через отдельную [LogActivity] (не в bottom-nav).
 */
class LogFragment : Fragment() {

    private val app: App
        get() = requireActivity().application as App
    private val logRenderer: drawLogs
        get() = app.logRenderer
    private val appViewModel: AppViewModel by lazy(LazyThreadSafetyMode.NONE) {
        ViewModelProvider(requireActivity())[AppViewModel::class.java]
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.log_layout, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        app.bluetoothInterface?.let(appViewModel::observeBle)

        val btnSaveAppLogs: Button = view.findViewById(R.id.buttonSaveAppLog)
        btnSaveAppLogs.setOnClickListener {
            val simpleDateFormat = SimpleDateFormat("yyyyMMdd'_'HHmmss", Locale.getDefault())
            val fileName = "AppLog" + simpleDateFormat.format(Date().time)
            var errFlag = false
            try {
                val SDPath = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).absolutePath
                val direct = File("$SDPath/BluZ")
                if (!direct.exists()) {
                    if (direct.mkdir()) {
                        Log.d("BluZ-BT", "SD Path: $SDPath/BluZ")
                        AppLogStore.append("Create ok dir: ${direct}", 3)
                    } else {
                        Log.d("BluZ-BT", "Create dir error.")
                        Toast.makeText(context, getString(R.string.log_toast_dir_error), Toast.LENGTH_LONG).show()
                        AppLogStore.append("Create error dir: ${direct}", 0)
                        errFlag = true
                    }
                }
                if (!errFlag) {
                    val myFile = File("$SDPath/BluZ/$fileName.html")
                    if (myFile.createNewFile()) {
                        Log.d("BluZ-BT", "File create Ok.")
                        AppLogStore.append("Create ok file: ${myFile}", 3)
                        val outputStream = FileOutputStream(myFile)
                        outputStream.write(AppLogStore.toHtml(AppLogStore.entries.value).toByteArray())
                        outputStream.close()
                        Toast.makeText(context, getString(R.string.log_toast_saved, myFile.toString()), Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(context, getString(R.string.log_toast_file_error), Toast.LENGTH_LONG).show()
                        Log.d("BluZ-BT", "Create file error.")
                    }
                }
            } catch (e: Exception) {
                Log.e("BluZ-BT", "Error: ${e.message}")
                AppLogStore.append("Save: ${e.message}", 0)
            }
        }

        val buttonClearAppLog: Button = view.findViewById(R.id.buttonClearAppLog)
        buttonClearAppLog.setOnClickListener {
            AppLogStore.clear()
        }

        /* Запрос аппаратного конфига */
        val btnGetHWInfo: Button = view.findViewById(R.id.btnGetHWInfo)
        btnGetHWInfo.setOnClickListener {
            if (appViewModel.sendDeviceCommand(10u)) {
                Toast.makeText(requireContext(), getString(R.string.log_toast_hw_request), Toast.LENGTH_SHORT).show()
            }
        }

        val btnClearLog: Button = view.findViewById(R.id.buttonClearLog)
        btnClearLog.setOnClickListener {
            if (appViewModel.sendDeviceCommand(4u)) {
                Toast.makeText(requireContext(), R.string.resetLogs, Toast.LENGTH_LONG).show()
            }
        }

        logRenderer.logView = view.findViewById(R.id.logScrolView)
        logRenderer.logsText = view.findViewById(R.id.logsText)
        logRenderer.appLogView = view.findViewById(R.id.appScrolView)
        logRenderer.appLogText = view.findViewById(R.id.appLogText)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                AppLogStore.entries.collect { entries ->
                    logRenderer.renderAppLogs(entries)
                }
            }
        }

        if (!logRenderer.logsDrawIsInit) {
            logRenderer.updateLogs(appViewModel.state.value.measurements.totalTimeSeconds ?: 0u)
            logRenderer.logsDrawIsInit = true
        }

        logRenderer.appLogView.viewTreeObserver.addOnGlobalLayoutListener(
            object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    logRenderer.appLogView.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    logRenderer.updateLogs(appViewModel.state.value.measurements.totalTimeSeconds ?: 0u)
                }
            }
        )
    }
}
