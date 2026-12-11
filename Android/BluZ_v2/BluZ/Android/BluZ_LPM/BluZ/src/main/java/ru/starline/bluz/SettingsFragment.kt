package ru.starline.bluz

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.SeekBar.OnSeekBarChangeListener
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import ru.starline.bluz.utils.setControlsEnabled

private class SettingsViews(root: View) {
    val rbGistogramSpectr = root.findViewById<RadioButton>(R.id.rbGistogram)
    val rbLineSpectr = root.findViewById<RadioButton>(R.id.rbLine)
    val rbClickNone = root.findViewById<RadioButton>(R.id.rbClickNone)
    val rbClick1 = root.findViewById<RadioButton>(R.id.rbClick1)
    val rbClick10 = root.findViewById<RadioButton>(R.id.rbClick10)
    val rbLedNone = root.findViewById<RadioButton>(R.id.rbLedNone)
    val rbLed1 = root.findViewById<RadioButton>(R.id.rbLed1)
    val rbLed10 = root.findViewById<RadioButton>(R.id.rbLed10)
    val editPolinomA = root.findViewById<EditText>(R.id.editPolA)
    val editPolinomB = root.findViewById<EditText>(R.id.editPolB)
    val editPolinomC = root.findViewById<EditText>(R.id.editPolC)
    val editPolinomD = root.findViewById<EditText>(R.id.editPolD)
    val editPolinomE = root.findViewById<EditText>(R.id.editPolE)
    val editLevel1 = root.findViewById<EditText>(R.id.editLevel1)
    val editLevel2 = root.findViewById<EditText>(R.id.editLevel2)
    val editLevel3 = root.findViewById<EditText>(R.id.editLevel3)
    val cbSoundLevel1 = root.findViewById<CheckBox>(R.id.CBSoudLevel1)
    val cbSoundLevel2 = root.findViewById<CheckBox>(R.id.CBSoudLevel2)
    val cbSoundLevel3 = root.findViewById<CheckBox>(R.id.CBSoudLevel3)
    val cbVibroLevel1 = root.findViewById<CheckBox>(R.id.CBVibroLevel1)
    val cbVibroLevel2 = root.findViewById<CheckBox>(R.id.CBVibroLevel2)
    val cbVibroLevel3 = root.findViewById<CheckBox>(R.id.CBVibroLevel3)
    val editCPS2Rh = root.findViewById<EditText>(R.id.editCPS2RH)
    val rbResolution1024 = root.findViewById<RadioButton>(R.id.RBResol1024)
    val rbResolution2048 = root.findViewById<RadioButton>(R.id.RBResol2048)
    val rbResolution4096 = root.findViewById<RadioButton>(R.id.RBResol4096)
    val editHVoltage = root.findViewById<EditText>(R.id.editHvoltage)
    val editHVTempCoef = root.findViewById<EditText>(R.id.editHVTempCoef)
    val textHVActual = root.findViewById<TextView>(R.id.textHVActual)
    val editComparator = root.findViewById<EditText>(R.id.editComparator)
    val cbSpectrometr = root.findViewById<CheckBox>(R.id.CBSpectrometer)
    val editSMA = root.findViewById<EditText>(R.id.editTextSMAWindow)
    val editRejectChann = root.findViewById<EditText>(R.id.editTextRejectCann)
    val rbSpctTypeBq = root.findViewById<RadioButton>(R.id.rbBqMon)
    val rbSpctTypeSPE = root.findViewById<RadioButton>(R.id.rbSPE)
    val rbSpctType = root.findViewById<RadioGroup>(R.id.rbSpctType)
    val textMACADR = root.findViewById<TextView>(R.id.textMACADDR)
    val aqureEdit = root.findViewById<EditText>(R.id.editAquracy)
    val cbFullScrn = root.findViewById<CheckBox>(R.id.CBFullScreen)
    val rbGPXType = root.findViewById<RadioButton>(R.id.rbGPX)
    val rbKMLType = root.findViewById<RadioButton>(R.id.rbKML)
    val rbTrackFmt = root.findViewById<RadioGroup>(R.id.RGTrackFormat)
    val sampleTimeEdit = root.findViewById<EditText>(R.id.editSampleTime)
    val textAppLogLevel = root.findViewById<EditText>(R.id.editTextApplucationLog)
    val textXZoom = root.findViewById<EditText>(R.id.editTextXZoom)
    val buttonAlarmOff = root.findViewById<Button>(R.id.buttonAlarmOff)
    val scanButton = root.findViewById<Button>(R.id.buttonScanBT)
    val btnWriteToDevice = root.findViewById<Button>(R.id.buttonWriteToDevice)
}

@OptIn(ExperimentalUnsignedTypes::class)
class SettingsFragment : Fragment() {

    private val app: App
        get() = requireActivity().application as App

    private val appViewModel: AppViewModel by lazy(LazyThreadSafetyMode.NONE) {
        ViewModelProvider(requireActivity())[AppViewModel::class.java]
    }
    private lateinit var settingsViews: SettingsViews

    private lateinit var rbLine: RadioButton
    private lateinit var rbLg: RadioButton
    private lateinit var rbFoneLin: RadioButton
    private lateinit var rbFoneLg: RadioButton
    private lateinit var selA: SeekBar
    private lateinit var selR: SeekBar
    private lateinit var selG: SeekBar
    private lateinit var selB: SeekBar
    private lateinit var rgTypeSpec: RadioGroup
    private lateinit var rbResolution: RadioGroup
    private var noChange: Boolean = true
    private lateinit var paddingTextLeft: EditText
    private lateinit var paddingTextRight: EditText
    private lateinit var rgUnit: RadioGroup
    private lateinit var rbuRh: RadioButton
    private lateinit var rbuSvh: RadioButton
    private lateinit var tvLevelUnits: List<TextView>
    private lateinit var textDetectName: TextView
    private var previewRenderer: drawExmple? = null

    private fun updateHvActual() {
        val state = appViewModel.state.value
        val highVoltage = settingsViews.editHVoltage.text.toString().trim().toIntOrNull()
        val temperatureCoefficient = settingsViews.editHVTempCoef.text.toString().trim().toIntOrNull()
        settingsViews.textHVActual.text = if (!state.connection.deviceReady || highVoltage == null || temperatureCoefficient == null) {
            "—"
        } else {
            val temperature = state.measurements.temperatureCelsius ?: 20f
            val actualVoltage = (highVoltage + temperatureCoefficient / 1000f * (20f - temperature))
                .coerceIn(0f, 1023f)
            (actualVoltage + 0.5f).toInt().toString()
        }
    }

    override fun onResume() {
        super.onResume()

        val config = appViewModel.takeCalibrationPolynomial() ?: return
        val df = DecimalFormat("###0.##################", DecimalFormatSymbols(Locale.US))
        view?.findViewById<EditText>(R.id.editPolA)?.setText(df.format(config.calCoefficientA))
        view?.findViewById<EditText>(R.id.editPolB)?.setText(df.format(config.calCoefficientB))
        view?.findViewById<EditText>(R.id.editPolC)?.setText(df.format(config.calCoefficientC))
        view?.findViewById<EditText>(R.id.editPolD)?.setText(df.format(config.calCoefficientD))
        view?.findViewById<EditText>(R.id.editPolE)?.setText(df.format(config.calCoefficientE))

    }

    override fun onPause() {
        persistAppSettingsFromView()
        super.onPause()
    }

    override fun onDestroyView() {
        previewRenderer = null
        super.onDestroyView()
    }

    private fun parseMacAddress(value: String): String? {
        val address = value.trim()
        val macRegex = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")
        return address.takeIf {
            it.matches(macRegex) && it.split(":").all { octet -> octet.toInt(16) in 0..255 }
        }?.uppercase()
    }

    private fun persistAppSettingsFromView() {
        val settingsView = view ?: return
        val currentSettings = appViewModel.state.value.appSettings
        val currentGraph = currentSettings.graph
        val smoothingWindow = settingsView.findViewById<EditText>(R.id.editTextSMAWindow)
            .text.toString().toIntOrNull()
            ?.let { (it / 2) * 2 + 1 }
            ?.coerceAtLeast(3)
            ?: currentGraph.smoothingWindow
        val zoom = settingsView.findViewById<EditText>(R.id.editTextXZoom)
            .text.toString().toFloatOrNull()
            ?.takeIf { it > 0f }
            ?: currentGraph.spectrumZoom
        val batteryPercent = settingsView
            .findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.bzSwitchBatteryPercent)
            .isChecked

        appViewModel.updateAppSettings(
            currentSettings.copy(
                doseUnitMode = if (rbuSvh.isChecked) DoseUnitMode.MICRO_SIEVERT else DoseUnitMode.MICRO_ROENTGEN,
                showBatteryPercent = batteryPercent,
                fullScreen = settingsView.findViewById<CheckBox>(R.id.CBFullScreen).isChecked,
                graph = currentGraph.copy(
                    spectrumType = if (settingsView.findViewById<RadioButton>(R.id.rbGistogram).isChecked) {
                        SpectrumGraphType.HISTOGRAM
                    } else {
                        SpectrumGraphType.LINE
                    },
                    smoothingWindow = smoothingWindow,
                    rejectedChannels = settingsView.findViewById<EditText>(R.id.editTextRejectCann)
                        .text.toString().toIntOrNull() ?: currentGraph.rejectedChannels,
                    spectrumZoom = zoom,
                    paddingLeft = paddingTextLeft.text.toString().toIntOrNull() ?: currentGraph.paddingLeft,
                    paddingRight = paddingTextRight.text.toString().toIntOrNull() ?: currentGraph.paddingRight,
                ),
                spectrumExportFormat = if (settingsView.findViewById<RadioButton>(R.id.rbSPE).isChecked) {
                    SpectrumExportFormat.SPE
                } else {
                    SpectrumExportFormat.BQMON
                },
                trackExportFormat = if (settingsView.findViewById<RadioButton>(R.id.rbGPX).isChecked) {
                    TrackExportFormat.GPX
                } else {
                    TrackExportFormat.KML
                },
                applicationLogLevel = settingsView.findViewById<EditText>(R.id.editTextApplucationLog)
                    .text.toString().toIntOrNull() ?: currentSettings.applicationLogLevel,
            )
        )
    }

    private fun ensureGraphColorDefaults() {
        val currentSettings = appViewModel.state.value.appSettings
        val colors = currentSettings.graph.activeColors(requireContext())
        val resolvedColors = colors.copy(
            dosimeter = colors.dosimeter ?: ContextCompat.getColor(requireContext(), R.color.ColorDosimeter),
            dosimeterSma = colors.dosimeterSma ?: ContextCompat.getColor(requireContext(), R.color.ColorDosimeterSMA),
            spectrumLineLinear = colors.spectrumLineLinear ?: ContextCompat.getColor(requireContext(), R.color.specterColorLin),
            spectrumLineLogarithmic = colors.spectrumLineLogarithmic ?: ContextCompat.getColor(requireContext(), R.color.specterColorLog),
            spectrumLineBackgroundLinear = colors.spectrumLineBackgroundLinear ?: ContextCompat.getColor(requireContext(), R.color.specterColorFone),
            spectrumLineBackgroundLogarithmic = colors.spectrumLineBackgroundLogarithmic ?: ContextCompat.getColor(requireContext(), R.color.specterColorFoneLg),
            spectrumBarLinear = colors.spectrumBarLinear ?: ContextCompat.getColor(requireContext(), R.color.specterColorLinGisto),
            spectrumBarLogarithmic = colors.spectrumBarLogarithmic ?: ContextCompat.getColor(requireContext(), R.color.specterColorLogGisto),
            spectrumBarBackgroundLinear = colors.spectrumBarBackgroundLinear ?: ContextCompat.getColor(requireContext(), R.color.specterColorFoneGisto),
            spectrumBarBackgroundLogarithmic = colors.spectrumBarBackgroundLogarithmic ?: ContextCompat.getColor(requireContext(), R.color.specterColorFoneLgGisto),
        )
        if (resolvedColors != colors) {
            appViewModel.updateAppSettings(
                currentSettings.copy(graph = currentSettings.graph.withActiveColors(requireContext(), resolvedColors)),
                persist = false,
            )
        }
    }

    private fun selectedGraphColor(spectrumType: SpectrumGraphType? = null): Int? {
        val currentSettings = appViewModel.state.value.appSettings
        val colors = currentSettings.graph.activeColors(requireContext())
        val isHistogram = (spectrumType ?: currentSettings.graph.spectrumType) == SpectrumGraphType.HISTOGRAM
        return when {
            isHistogram && rbLine.isChecked -> colors.spectrumBarLinear
            isHistogram && rbLg.isChecked -> colors.spectrumBarLogarithmic
            isHistogram && rbFoneLin.isChecked -> colors.spectrumBarBackgroundLinear
            isHistogram && rbFoneLg.isChecked -> colors.spectrumBarBackgroundLogarithmic
            !isHistogram && rbLine.isChecked -> colors.spectrumLineLinear
            !isHistogram && rbLg.isChecked -> colors.spectrumLineLogarithmic
            !isHistogram && rbFoneLin.isChecked -> colors.spectrumLineBackgroundLinear
            !isHistogram && rbFoneLg.isChecked -> colors.spectrumLineBackgroundLogarithmic
            else -> null
        }
    }

    private fun selectedGraphColorLayer(): Int = when {
        rbLine.isChecked -> 0
        rbLg.isChecked -> 1
        rbFoneLin.isChecked -> 2
        rbFoneLg.isChecked -> 3
        else -> 0
    }

    private fun updateSelectedGraphColorChannel(channel: Int, progress: Int): Int? {
        val currentSettings = appViewModel.state.value.appSettings
        val currentColors = currentSettings.graph.activeColors(requireContext())
        val isHistogram = currentSettings.graph.spectrumType == SpectrumGraphType.HISTOGRAM
        val selectedLayer = selectedGraphColorLayer()
        val selectedColor = selectedGraphColor() ?: return null
        val updatedColor = when (channel) {
            0 -> Color.argb(progress, Color.red(selectedColor), Color.green(selectedColor), Color.blue(selectedColor))
            1 -> Color.argb(Color.alpha(selectedColor), progress, Color.green(selectedColor), Color.blue(selectedColor))
            2 -> Color.argb(Color.alpha(selectedColor), Color.red(selectedColor), progress, Color.blue(selectedColor))
            else -> Color.argb(Color.alpha(selectedColor), Color.red(selectedColor), Color.green(selectedColor), progress)
        }
        val updatedColors = if (isHistogram) {
            when (selectedLayer) {
                0 -> currentColors.copy(spectrumBarLinear = updatedColor)
                1 -> currentColors.copy(spectrumBarLogarithmic = updatedColor)
                2 -> currentColors.copy(spectrumBarBackgroundLinear = updatedColor)
                else -> currentColors.copy(spectrumBarBackgroundLogarithmic = updatedColor)
            }
        } else {
            when (selectedLayer) {
                0 -> currentColors.copy(spectrumLineLinear = updatedColor)
                1 -> currentColors.copy(spectrumLineLogarithmic = updatedColor)
                2 -> currentColors.copy(spectrumLineBackgroundLinear = updatedColor)
                else -> currentColors.copy(spectrumLineBackgroundLogarithmic = updatedColor)
            }
        }
        appViewModel.updateAppSettings(
            currentSettings.copy(graph = currentSettings.graph.withActiveColors(requireContext(), updatedColors)),
            persist = false,
        )
        return updatedColor
    }

    private fun redrawGraphPreview() {
        previewRenderer?.exampRedraw(appViewModel.state.value.appSettings.graph)
    }

    private val chiFileLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { handleChiFileSelection(it) }
    }

    private val exportSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri?.let { exportSettings(it) }
    }

    private val importSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { importSettings(it) }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.setup_layout, container, false)

    @SuppressLint("ClickableViewAccessibility", "MissingPermission")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        settingsViews = SettingsViews(view)
        ensureGraphColorDefaults()

        val hvActualWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { updateHvActual() }
        }
        settingsViews.editHVoltage.addTextChangedListener(hvActualWatcher)
        settingsViews.editHVTempCoef.addTextChangedListener(hvActualWatcher)

        paddingTextLeft = view.findViewById(R.id.editTextPaddingLeft)
        paddingTextRight = view.findViewById(R.id.editTextPaddingRight)

        val buttonNewDetect: Button = view.findViewById(R.id.buttonNewDetector)
        val buttomLoadDetect: Button = view.findViewById(R.id.buttonLoadDetector)
        val buttonSelectDetect: Button = view.findViewById(R.id.buttonSelectDetector)
        textDetectName = view.findViewById(R.id.textDetectorName)
        viewLifecycleOwner.lifecycleScope.launch {
            appViewModel.state.collect { state ->
                textDetectName.text = state.detector.available
                    .firstOrNull { it.id == state.appSettings.selectedDetectorId }
                    ?.name.orEmpty()
            }
        }

        /* Включение/выключение тревоги */
        settingsViews.buttonAlarmOff.setOnClickListener {
            val state = appViewModel.state.value
            if (state.connection.deviceReady) {
                if (state.measurements.alarmInhibited == true) {
                    settingsViews.buttonAlarmOff.setText(R.string.setup_alarm_off)
                } else {
                    settingsViews.buttonAlarmOff.setText(R.string.setup_alarm_on)
                }
                appViewModel.sendDeviceCommand(9u)
            }
        }
        buttomLoadDetect.setOnClickListener {
            val bluZDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                "BluZ"
            )
            if (!bluZDir.exists()) {
                bluZDir.mkdirs()
            }
            if (bluZDir.canRead()) {
                chiFileLauncher.launch("application/octet-stream")
            } else {
                Toast.makeText(context, getString(R.string.setup_toast_access_denied, bluZDir.name), Toast.LENGTH_SHORT).show()
            }
        }

        /* Диалог для редактирования детектора */
        textDetectName.setOnClickListener {
            val detectorId = appViewModel.state.value.appSettings.selectedDetectorId
            if (textDetectName.text.isNotEmpty() && detectorId != null) {
                val context = requireContext()
                val input = EditText(context)
                input.setText(textDetectName.text)
                AlertDialog.Builder(context)
                    .setTitle(R.string.setup_detector_edit)
                    .setView(input)
                    .setPositiveButton(R.string.action_save) { dialog, _ ->
                        val name = input.text.toString().trim()
                        if (name.isEmpty()) {
                            Toast.makeText(context, getString(R.string.msg_name_empty), Toast.LENGTH_SHORT).show()
                            return@setPositiveButton
                        }
                        appViewModel.renameDetector(detectorId, name)
                        textDetectName.text = name
                        dialog.dismiss()
                    }
                    .setNegativeButton(R.string.action_close) { dialog, _ -> dialog.cancel() }
                    .setNeutralButton(R.string.action_delete) { _, _ ->
                        if (detectorId > 1) {
                            appViewModel.deleteDetector(detectorId)
                            textDetectName.text = ""
                        }
                    }
                    .show()
            }
        }

        /* Выбор детектора из базы */
        buttonSelectDetect.setOnClickListener {
            val detect = appViewModel.state.value.detector.available
            if (detect.isEmpty()) appViewModel.reloadDetectors()
            val names = detect.map { it.name }.toTypedArray()
            val adapter = object : ArrayAdapter<String>(requireContext(), R.layout.item_track_dialog, names) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getView(position, convertView, parent)
                    val textView = v.findViewById<TextView>(R.id.textView)
                    val fullText = names[position]
                    val dateLength = 20
                    if (fullText.length >= dateLength) {
                        val spannable = SpannableString(fullText)
                        val dateColor = ContextCompat.getColor(requireContext(), R.color.labelTextColor2)
                        spannable.setSpan(ForegroundColorSpan(dateColor), 0, dateLength, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        textView.text = spannable
                    } else {
                        textView.text = fullText
                    }
                    return v
                }
            }
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.setup_detector_select)
                .setAdapter(adapter) { _, which ->
                    val selectedDetector = detect[which]
                    appViewModel.selectDetector(selectedDetector.id)
                    textDetectName.text = selectedDetector.name
                }
                .setNegativeButton(R.string.action_close, null)
                .show()
        }

        /* Создание нового детектора */
        buttonNewDetect.setOnClickListener {
            val context = requireContext()
            val input = EditText(context)
            input.setHint(R.string.setup_detector_hint)
            AlertDialog.Builder(context)
                .setTitle(R.string.setup_detector_new)
                .setView(input)
                .setPositiveButton(R.string.action_create) { dialog, _ ->
                    val name = input.text.toString().trim()
                    if (name.isEmpty()) {
                        Toast.makeText(context, getString(R.string.msg_name_empty), Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    appViewModel.createDetector(name)
                    textDetectName.text = name
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.action_close) { dialog, _ -> dialog.cancel() }
                .show()
        }

        rgUnit = view.findViewById(R.id.RGUnits)
        rbuRh = view.findViewById(R.id.rbURH)
        rbuSvh = view.findViewById(R.id.rbUSVH)
        tvLevelUnits = listOf(
            view.findViewById(R.id.tvLevelUnit1),
            view.findViewById(R.id.tvLevelUnit2),
            view.findViewById(R.id.tvLevelUnit3)
        )

        reloadConfigParameters()

        rgUnit.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId != -1) {
                switchLevelUnits(if (checkedId == rbuSvh.id) 1 else 0)
            }
        }

        settingsViews.cbFullScrn.setOnCheckedChangeListener { _, isChecked ->
            val currentSettings = appViewModel.state.value.appSettings
            appViewModel.updateAppSettings(currentSettings.copy(fullScreen = isChecked))
            val window = requireActivity().window
            WindowCompat.setDecorFitsSystemWindows(window, !isChecked)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes.layoutInDisplayCutoutMode =
                    if (isChecked) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            }

            // Status/nav bar colors are set by the theme (Theme.BluZ → bz_bg).
            // Don't override them here — that breaks day/night theme switching.
        }

        view.findViewById<Button>(R.id.buttonRestoreSetup).apply {
            isEnabled = true
            setOnClickListener { importSettingsLauncher.launch(arrayOf("application/json", "text/plain")) }
        }
        view.findViewById<Button>(R.id.buttonSaveSetup).apply {
            isEnabled = true
            setOnClickListener { exportSettingsLauncher.launch("bluz_settings.json") }
        }

        settingsViews.scanButton.setOnClickListener { startDeviceDiscovery() }

        val deviceActionButtons = listOf(
            settingsViews.buttonAlarmOff,
            view.findViewById<Button>(R.id.buttonFind),
            view.findViewById<Button>(R.id.buttonCalibrateBatt),
            view.findViewById<Button>(R.id.buttonAutoCalibrate),
            view.findViewById<Button>(R.id.buttonTuneComparator)
        )

        val deviceSettingViews = listOf<View>(
            settingsViews.rbClickNone, settingsViews.rbClick1, settingsViews.rbClick10,
            settingsViews.rbLedNone, settingsViews.rbLed1, settingsViews.rbLed10, settingsViews.cbSpectrometr,
            settingsViews.editLevel1, settingsViews.editLevel2, settingsViews.editLevel3,
            settingsViews.cbSoundLevel1, settingsViews.cbSoundLevel2, settingsViews.cbSoundLevel3,
            settingsViews.cbVibroLevel1, settingsViews.cbVibroLevel2, settingsViews.cbVibroLevel3,
            settingsViews.editCPS2Rh, settingsViews.rbResolution1024, settingsViews.rbResolution2048, settingsViews.rbResolution4096,
            settingsViews.editPolinomA, settingsViews.editPolinomB, settingsViews.editPolinomC, settingsViews.editPolinomD, settingsViews.editPolinomE,
            settingsViews.editHVoltage, settingsViews.editHVTempCoef, settingsViews.editComparator,
            settingsViews.aqureEdit, settingsViews.sampleTimeEdit
        )
        bindBleAvailability(
            appViewModel,
            deviceSettingViews + listOf(settingsViews.btnWriteToDevice) + deviceActionButtons
        )

        viewLifecycleOwner.lifecycleScope.launch {
            var shown: ActiveHardwareConfig? = null
            appViewModel.state.collect { state ->
                updateHvActual() // температура/готовность меняются независимо от перезагрузки полей
                // Поля берутся из activeConfig при открытии и при его смене (подключение, подтверждённая запись),
                // а не на каждом кадре (раз в 5 с) — иначе ввод пользователя затирается.
                val active = state.hardwareConfig.activeConfig
                if (active != null && active != shown) {
                    shown = active
                    reloadDeviceConfigParameters()
                }
            }
        }

        settingsViews.btnWriteToDevice.setOnClickListener {
            if (!appViewModel.state.value.connection.deviceReady) return@setOnClickListener
            val currentState = appViewModel.state.value
            val previousConfig = currentState.hardwareConfig.activeConfig?.values ?: HardwareConfigValues()
            val isSievert = currentState.appSettings.doseUnitMode == DoseUnitMode.MICRO_SIEVERT
            val config = previousConfig.copy(
                soundFeedbackEnabled = !settingsViews.rbClickNone.isChecked,
                soundFeedbackEveryTenth = settingsViews.rbClick10.isChecked,
                ledFeedbackEnabled = !settingsViews.rbLedNone.isChecked,
                ledFeedbackEveryTenth = settingsViews.rbLed10.isChecked,
                level1 = textToLevel(settingsViews.editLevel1.text.toString(), isSievert),
                level2 = textToLevel(settingsViews.editLevel2.text.toString(), isSievert),
                level3 = textToLevel(settingsViews.editLevel3.text.toString(), isSievert),
                soundLevel1 = settingsViews.cbSoundLevel1.isChecked,
                soundLevel2 = settingsViews.cbSoundLevel2.isChecked,
                soundLevel3 = settingsViews.cbSoundLevel3.isChecked,
                vibrationLevel1 = settingsViews.cbVibroLevel1.isChecked,
                vibrationLevel2 = settingsViews.cbVibroLevel2.isChecked,
                vibrationLevel3 = settingsViews.cbVibroLevel3.isChecked,
                autoStartSpectrometer = settingsViews.cbSpectrometr.isChecked,
                cpsToMicroRoentgenPerHour = settingsViews.editCPS2Rh.text.toString().trim().replace(',', '.')
                    .toFloatOrNull() ?: previousConfig.cpsToMicroRoentgenPerHour,
                highVoltage = (settingsViews.editHVoltage.text.toString().trim().toIntOrNull() ?: previousConfig.highVoltage)
                    .coerceIn(0, 65535),
                highVoltageTemperatureCoefficient = (settingsViews.editHVTempCoef.text.toString().trim().toIntOrNull()
                    ?: previousConfig.highVoltageTemperatureCoefficient).coerceIn(-32768, 32767),
                comparator = (settingsViews.editComparator.text.toString().trim().toIntOrNull() ?: previousConfig.comparator)
                    .coerceIn(0, 65535),
                calCoefficientA = settingsViews.editPolinomA.text.toString().trim().replace(',', '.')
                    .toFloatOrNull() ?: previousConfig.calCoefficientA,
                calCoefficientB = settingsViews.editPolinomB.text.toString().trim().replace(',', '.')
                    .toFloatOrNull() ?: previousConfig.calCoefficientB,
                calCoefficientC = settingsViews.editPolinomC.text.toString().trim().replace(',', '.')
                    .toFloatOrNull() ?: previousConfig.calCoefficientC,
                calCoefficientD = settingsViews.editPolinomD.text.toString().trim().replace(',', '.')
                    .toFloatOrNull() ?: previousConfig.calCoefficientD,
                calCoefficientE = settingsViews.editPolinomE.text.toString().trim().replace(',', '.')
                    .toFloatOrNull() ?: previousConfig.calCoefficientE,
                resolution = when {
                    settingsViews.rbResolution2048.isChecked -> SpectrumResolution.CHANNELS_2048
                    settingsViews.rbResolution4096.isChecked -> SpectrumResolution.CHANNELS_4096
                    else -> SpectrumResolution.CHANNELS_1024
                },
                acquireValue = (settingsViews.aqureEdit.text.toString().trim().toIntOrNull() ?: previousConfig.acquireValue)
                    .coerceIn(0, 65535),
                sampleTime = (settingsViews.sampleTimeEdit.text.toString().trim().toIntOrNull() ?: previousConfig.sampleTime)
                    .coerceIn(0, 7),
            )
            val controls = deviceSettingViews + listOf(settingsViews.btnWriteToDevice) + deviceActionButtons
            setControlsEnabled(controls, enabled = false)
            viewLifecycleOwner.lifecycleScope.launch {
                val confirmed = appViewModel.writeHardwareConfigConfirmed(config)
                if (confirmed) {
                    Toast.makeText(requireContext(), R.string.settings_toast_write_response, Toast.LENGTH_SHORT).show()
                } else if (appViewModel.state.value.hardwareConfig.writePhase == HardwareConfigWritePhase.FAILED) {
                    Toast.makeText(requireContext(), R.string.settings_toast_write_timeout, Toast.LENGTH_SHORT).show()
                }
                setControlsEnabled(controls, enabled = appViewModel.state.value.connection.deviceReady && !appViewModel.state.value.connection.commandBusy)
            }
        }

        rbLine = view.findViewById(R.id.RBLin)
        rbLg = view.findViewById(R.id.RBLg)
        rbFoneLin = view.findViewById(R.id.RBFoneLin)
        rbFoneLg = view.findViewById(R.id.RBFoneLg)
        rgTypeSpec = view.findViewById(R.id.rgTypeSpectr)
        rgTypeSpec.setOnCheckedChangeListener { _, checkedId ->
            view.findViewById<RadioButton>(checkedId)?.apply {
                noChange = false
                val spectrumType = if (checkedId == R.id.rbGistogram) {
                    SpectrumGraphType.HISTOGRAM
                } else {
                    SpectrumGraphType.LINE
                }
                val currentSettings = appViewModel.state.value.appSettings
                appViewModel.updateAppSettings(
                    currentSettings.copy(
                        graph = currentSettings.graph.copy(spectrumType = spectrumType)
                    ),
                    persist = false,
                )
                selectedGraphColor(spectrumType)?.let { color ->
                    selA.setProgress(Color.alpha(color), false)
                    selR.setProgress(Color.red(color), false)
                    selG.setProgress(Color.green(color), false)
                    selB.setProgress(Color.blue(color), false)
                }
                redrawGraphPreview()
                noChange = true
            }
        }

        val radioButtons = listOf(rbLine, rbLg, rbFoneLin, rbFoneLg)
        radioButtons.forEach { radioButton ->
            radioButton.setOnClickListener {
                radioButtons.filter { it != radioButton }.forEach { it.isChecked = false }
                changeSpectrType(radioButton.id)
            }
        }

        selA = view.findViewById(R.id.seekBarA)
        selA.setProgress(Color.alpha(selectedGraphColor() ?: Color.WHITE), false)
        selA.setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (noChange) {
                    updateSelectedGraphColorChannel(0, progress)
                    redrawGraphPreview()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })

        selR = view.findViewById(R.id.seekBarR)
        selR.setProgress(Color.red(selectedGraphColor() ?: Color.WHITE), false)
        selR.setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (noChange) {
                    updateSelectedGraphColorChannel(1, progress)
                    redrawGraphPreview()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })

        selG = view.findViewById(R.id.seekBarG)
        selG.setProgress(Color.green(selectedGraphColor() ?: Color.WHITE), false)
        selG.setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (noChange) {
                    updateSelectedGraphColorChannel(2, progress)
                    redrawGraphPreview()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })

        selB = view.findViewById(R.id.seekBarB)
        selB.setProgress(Color.blue(selectedGraphColor() ?: Color.WHITE), false)
        selB.setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (noChange) {
                    updateSelectedGraphColorChannel(3, progress)
                    redrawGraphPreview()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })

        val preview = drawExmple()
        previewRenderer = preview
        preview.exampleImgView = view.findViewById(R.id.tvColor)
        preview.exampleImgView.viewTreeObserver.addOnGlobalLayoutListener(
            object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    preview.exampleImgView.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    preview.init()
                    redrawGraphPreview()
                }
            }
        )

        val buttonFnd = view.findViewById<Button>(R.id.buttonFind)
        buttonFnd.setOnClickListener {
            appViewModel.sendDeviceCommand(6u)
        }

        val buttonLogs = view.findViewById<Button>(R.id.buttonLogs)
        buttonLogs.setOnClickListener {
            startActivity(Intent(requireContext(), LogActivity::class.java))
        }

        val buttonCalibrateBatt = view.findViewById<Button>(R.id.buttonCalibrateBatt)
        buttonCalibrateBatt.setOnClickListener {
            showBatteryCalibrationDialog()
        }

        val buttonAutoCal = view.findViewById<Button>(R.id.buttonAutoCalibrate)
        buttonAutoCal.setOnClickListener {
            showAutoCalibrationModeDialog()
        }

        val buttonTuneComp = view.findViewById<Button>(R.id.buttonTuneComparator)
        buttonTuneComp.setOnClickListener {
            showStandaloneComparatorTuningDialog()
        }

        val switchDayTheme = view.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.bzSwitchDayTheme)
        switchDayTheme.isChecked = appViewModel.state.value.appSettings.themeMode == ThemeMode.DAY
        switchDayTheme.setOnCheckedChangeListener { _, isChecked ->
            Log.d("BluZ-Theme", "Switching dayTheme=$isChecked")
            val currentSettings = appViewModel.state.value.appSettings
            appViewModel.updateAppSettings(
                currentSettings.copy(themeMode = if (isChecked) ThemeMode.DAY else ThemeMode.NIGHT)
            )
            view.post {
                Log.d("BluZ-Theme", "Recreating activity")
                requireActivity().recreate()
            }
        }

        val switchBatteryPercent = view.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.bzSwitchBatteryPercent)
        switchBatteryPercent.isChecked = appViewModel.state.value.appSettings.showBatteryPercent
        switchBatteryPercent.setOnCheckedChangeListener { _, isChecked ->
            val currentSettings = appViewModel.state.value.appSettings
            appViewModel.updateAppSettings(
                currentSettings.copy(showBatteryPercent = isChecked)
            )
        }
    }

    private val scanDurationMs: Long = 15000L
    private var scanJob: kotlinx.coroutines.Job? = null
    private var scanCountdownJob: kotlinx.coroutines.Job? = null
    private var scanDialog: AlertDialog? = null

    /** Открывает диалог "Поиск BluZ" и сразу запускает сканирование на 8 сек. */
    /**
     * Открывает диалог «Поиск BluZ» (`dialog_bz_scan.xml`) с обратным отсчётом 15 секунд
     * и динамическим списком найденных приборов.
     *
     * **Layout элементы:**
     *  - `bzScanCountdown` — таймер «(N с)» сверху справа
     *  - `bzScanHint` — статус строки «Найдено: N» или «Устройства BluZ не найдены»
     *  - `bzScanList` — `LinearLayout`, в который [addDeviceRow] динамически добавляет строки
     *  - `bzScanClose` / `bzScanRestart` — кнопки внизу
     *
     * `setOnDismissListener` отменяет `scanJob` и `scanCountdownJob` при закрытии.
     * Первый цикл стартует сразу через [launchScanCycle].
     */
    private fun startDeviceDiscovery() {
        val ctx = requireContext()
        val content = LayoutInflater.from(ctx).inflate(R.layout.dialog_bz_scan, null)
        val countdownTv = content.findViewById<TextView>(R.id.bzScanCountdown)
        val hintTv = content.findViewById<TextView>(R.id.bzScanHint)
        val listContainer = content.findViewById<android.widget.LinearLayout>(R.id.bzScanList)
        val restartBtn = content.findViewById<Button>(R.id.bzScanRestart)
        val manualMacBtn = content.findViewById<Button>(R.id.bzScanManualMac)
        val closeBtn = content.findViewById<Button>(R.id.bzScanClose)

        val dialog = AlertDialog.Builder(ctx)
            .setView(content)
            .create()
        scanDialog = dialog
        closeBtn.setOnClickListener { dialog.dismiss() }

        dialog.setOnDismissListener {
            scanJob?.cancel(); scanJob = null
            scanCountdownJob?.cancel(); scanCountdownJob = null
            scanDialog = null
        }

        restartBtn.setOnClickListener {
            listContainer.removeAllViews()
            hintTv.text = getString(R.string.scan_waiting)
            launchScanCycle(countdownTv, hintTv, listContainer)
        }
        manualMacBtn.setOnClickListener { showManualMacDialog() }

        dialog.show()
        launchScanCycle(countdownTv, hintTv, listContainer)
    }

    private fun showManualMacDialog() {
        val context = requireContext()
        val input = EditText(context).apply {
            hint = getString(R.string.scan_manual_mac_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters = arrayOf(InputFilter.LengthFilter(17))
            setSingleLine(true)
            setText(appViewModel.state.value.appSettings.selectedDeviceAddress)
            setSelection(text.length)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.scan_manual_mac_title)
            .setView(input)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.scan_manual_mac_use, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val address = parseMacAddress(input.text.toString())
                if (address == null) {
                    Toast.makeText(
                        context,
                        getString(R.string.mac_incorrect, input.text.toString().trim()),
                        Toast.LENGTH_LONG
                    ).show()
                    input.requestFocus()
                    return@setOnClickListener
                }
                dialog.dismiss()
                scanDialog?.dismiss()
                applySelectedMac(address)
            }
        }
        dialog.show()
        input.requestFocus()
    }

    /** Запускает один цикл сканирования: countdown в заголовке + динамическое добавление найденных. */
    /**
     * Запускает один цикл сканирования (15 сек) + параллельный обратный отсчёт.
     *
     *  - `scanCountdownJob` — корутина с `delay(1000)` для обновления `countdownTv` раз в секунду
     *  - `scanJob` — вызов [BluetoothInterface.scanForDevices] с callback'ами `onFound`
     *    (добавляет строку через [addDeviceRow]) и `onComplete` (скрывает countdown,
     *    обновляет hint)
     *
     * При повторном вызове (кнопка «Повторить поиск») — обе корутины отменяются и
     * стартуют заново.
     */
    private fun launchScanCycle(
        countdownTv: TextView,
        hintTv: TextView,
        listContainer: android.widget.LinearLayout
    ) {
        scanJob?.cancel()
        scanCountdownJob?.cancel()

        val totalSec = (scanDurationMs / 1000).toInt()
        countdownTv.visibility = View.VISIBLE
        countdownTv.text = getString(R.string.scan_countdown, totalSec)

        // Обратный отсчёт обновляет заголовок раз в секунду
        scanCountdownJob = viewLifecycleOwner.lifecycleScope.launch {
            var remaining = totalSec
            while (remaining > 0) {
                kotlinx.coroutines.delay(1000L)
                remaining--
                if (isAdded) countdownTv.text = getString(R.string.scan_countdown, remaining)
            }
        }

        scanJob = viewLifecycleOwner.lifecycleScope.launch {
            // BluetoothInterface.scanForDevices сам уже возвращает Job, но удобнее обернуть.
            val bluetooth = app.bluetoothInterface
            val innerJob = bluetooth.scanForDevices(scanDurationMs,
                onFound = { mac ->
                    if (!isAdded) return@scanForDevices
                    addDeviceRow(listContainer, mac)
                    hintTv.text = getString(R.string.scan_found, listContainer.childCount)
                },
                onComplete = {
                    if (!isAdded) return@scanForDevices
                    countdownTv.visibility = View.GONE
                    if (listContainer.childCount == 0) {
                        hintTv.text = getString(R.string.scan_none)
                    } else {
                        hintTv.text = getString(R.string.scan_found_done, listContainer.childCount)
                    }
                }
            )
            try { innerJob.join() } catch (_: Exception) {}
        }
    }

    /** Создаёт строку списка устройств с MAC и колокольчиком. */
    /**
     * Инфлейтит `item_bz_scan_device.xml` (TextView с MAC + ImageButton с колокольчиком)
     * и добавляет в контейнер.
     *
     * **Обработчики:**
     *  - Клик по всей строке → закрывает диалог + [applySelectedMac] (применить MAC)
     *  - Клик по колокольчику → [pingDevice] (опознать прибор сигналом)
     */
    private fun addDeviceRow(container: android.widget.LinearLayout, mac: String) {
        val row = LayoutInflater.from(container.context)
            .inflate(R.layout.item_bz_scan_device, container, false)
        row.findViewById<TextView>(R.id.bzScanItemMac).text = mac
        row.setOnClickListener {
            scanDialog?.dismiss()
            applySelectedMac(mac)
        }
        row.findViewById<ImageButton>(R.id.bzScanItemBell).setOnClickListener {
            pingDevice(mac)
        }
        container.addView(row)
    }

    /** Подключается к указанному MAC и шлёт команду `find` (звук/вибро) — чтобы пользователь
     *  смог опознать нужный прибор среди нескольких. Команду физически нельзя «бросить в воздух» —
     *  BLE-связь приложение→прибор всегда через GATT-write. Если мы уже подключены к этому MAC,
     *  повторное нажатие шлёт команду мгновенно, без переподключения. */
    private fun pingDevice(mac: String) {
        val bluetooth = app.bluetoothInterface
        val selectedAddress = appViewModel.state.value.appSettings.selectedDeviceAddress
        // Быстрый путь: уже подключены к нужному прибору — просто шлём команду.
        if (bluetooth.connected && selectedAddress == mac) {
            bluetooth.sendCommand(6u)
            Toast.makeText(requireContext(), getString(R.string.scan_toast_ping, mac), Toast.LENGTH_SHORT).show()
            return
        }

        Toast.makeText(requireContext(), getString(R.string.scan_toast_ping_connecting, mac), Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            // Меняем MAC — автомат подключения синхронно рвёт текущее GATT-соединение (статус уже
            // не Connected, `first { Connected }` ниже не поймает старое соединение) и подключается к новому MAC.
            app.bluetoothInterface.macAddress = mac
            persistSelectedDeviceAddress(mac)
            bluetooth.connectionController.restart()

            val ok = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                bluetooth.status.first { it is BleStatus.Connected }
            }
            if (ok != null) {
                bluetooth.sendCommand(6u)
            } else if (isAdded) {
                Toast.makeText(requireContext(), getString(R.string.scan_toast_connect_failed, mac), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun applySelectedMac(mac: String) {
        val currentAddress = appViewModel.state.value.appSettings.selectedDeviceAddress
        val changed = !currentAddress.equals(mac, ignoreCase = true)
        app.bluetoothInterface.macAddress = mac
        settingsViews.textMACADR.setText(mac)
        persistSelectedDeviceAddress(mac)
        Toast.makeText(requireContext(), getString(R.string.settings_toast_mac_saved, mac), Toast.LENGTH_SHORT).show()
        /* Тот же MAC не рвём, если связь работает или идёт попытка; после отказа или паузы повторяем явно */
        val connectionState = app.bluetoothInterface.connectionController.state
        if (changed || (connectionState != ConnectionController.State.ONLINE && connectionState != ConnectionController.State.CONNECTING)) {
            app.bluetoothInterface.connectionController.restart()
        }
    }

    private fun persistSelectedDeviceAddress(mac: String) {
        val currentSettings = appViewModel.state.value.appSettings
        appViewModel.updateAppSettings(
            currentSettings.copy(selectedDeviceAddress = mac)
        )
    }

    /**
     * Диалог калибровки АКБ. Показывает текущее измеренное напряжение, принимает реальное
     * (через мультиметр) от пользователя и шлёт его в прибор (`sendCommand(7u)` + float
     * в `sendBuffer[4..7]`).
     *
     * **UX:**
     *  - Заголовок «Калибровка АКБ»
     *  - Текст с последним напряжением из measurement state
     *  - EditText с hint «введите измеренное», `DigitsKeyListener("0123456789.,")` — принимает оба разделителя
     *  - Диапазон 2.00..5.00 В; вне — Toast с ошибкой
     *
     * Не открывается если прибор не подключён.
     */
    private fun showBatteryCalibrationDialog() {
        val state = appViewModel.state.value
        if (!state.connection.deviceReady || !app.bluetoothInterface.connected) {
            Toast.makeText(requireContext(), getString(R.string.msg_device_not_connected), Toast.LENGTH_SHORT).show()
            return
        }

        val ctx = requireContext()
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, 0)
        }

        val currentVoltageText = TextView(ctx).apply {
            text = getString(R.string.batt_voltage, state.measurements.batteryVoltage ?: 0f)
            textSize = 14f
            setTextColor(ContextCompat.getColor(ctx, R.color.bz_text))
        }
        container.addView(currentVoltageText)

        val input = EditText(ctx).apply {
            hint = getString(R.string.batt_hint)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,")
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = (12 * resources.displayMetrics.density).toInt()
            layoutParams = lp
        }
        container.addView(input)

        AlertDialog.Builder(ctx)
            .setTitle(R.string.batt_title)
            .setView(container)
            .setPositiveButton(R.string.action_send) { _, _ ->
                val raw = input.text.toString().trim().replace(',', '.')
                val value = raw.toFloatOrNull()
                if (value == null || value < 2.0f || value > 5.0f) {
                    Toast.makeText(
                        ctx,
                        getString(R.string.batt_invalid),
                        Toast.LENGTH_LONG
                    ).show()
                    return@setPositiveButton
                }
                /* Передача напряжения в прибор (команда 7) */
                if (appViewModel.sendBatteryCalibration(value)) {
                    Toast.makeText(ctx, getString(R.string.batt_sent, value), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(ctx, getString(R.string.msg_device_not_connected), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.action_cancel) { dialog, _ -> dialog.cancel() }
            .show()
    }

    // ───────────────────── Автокалибровка по Ra-226 ─────────────────────

    /**
     * Создаёт `AlertDialog` с надутым layout-файлом из `res/layout` и убирает системный
     * фон окна (заменяет на прозрачный `ColorDrawable`).
     *
     * **Зачем убирать фон.** Стандартный `AlertDialog` рисует свой светлый фон под
     * контентом. Наши XML-разметки в `dialog_bz_*.xml` сами устанавливают `bz_bg`
     * на корневой `LinearLayout`. Без прозрачного фона диалога получалась бы «двойная
     * рамка»: светлая системная подложка вокруг тёмного `bz_bg`.
     *
     * @param layoutRes ID разметки `R.layout.dialog_bz_*` со своим фоном/паддингами.
     * @param cancelable `false` — нельзя закрыть кнопкой Back и тапом снаружи; нужно
     *   для прогресс-диалогов и UserPrompt'ов, чтобы пользователь не оборвал процедуру
     *   случайным тапом.
     * @return пара (диалог, корневой View разметки) — вызывающий код находит свои `findViewById`.
     */
    private fun makeStyledBzDialog(layoutRes: Int, cancelable: Boolean = true): Pair<AlertDialog, View> {
        val view = LayoutInflater.from(requireContext()).inflate(layoutRes, null, false)
        val dialog = AlertDialog.Builder(requireContext())
            .setView(view)
            .setCancelable(cancelable)
            .create()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        return dialog to view
    }

    /**
     * Диалог выбора режима автокалибровки по Ra-226. Три варианта (см. [AutoCalibrationController.Mode]):
     *  - **Полная** ([Mode.PRIMARY][AutoCalibrationController.Mode.PRIMARY]) — ВВ + компаратор
     *    + полином, суммарный набор ≈2.5М импульсов.
     *  - **Высокое и компаратор** ([Mode.HV_AND_COMPARATOR][AutoCalibrationController.Mode.HV_AND_COMPARATOR])
     *    — ВВ + компаратор без пересчёта полинома, ≈1М импульсов.
     *  - **Только полином** ([Mode.POLYNOMIAL_ONLY][AutoCalibrationController.Mode.POLYNOMIAL_ONLY])
     *    — ВВ/компаратор не трогаем, ≈1.5М импульсов.
     *
     * Если прибор не подключён — Toast и выход: алгоритм требует двусторонней связи
     * (читать спектр + писать настройки), без онлайна не имеет смысла. После выбора
     * режима показывается универсальный инструктаж ([showAutoCalibrationInstructionAndStart]).
     */
    private fun showAutoCalibrationModeDialog() {
        if (!app.bluetoothInterface.connected) {
            Toast.makeText(requireContext(), getString(R.string.msg_device_not_connected), Toast.LENGTH_SHORT).show()
            return
        }
        val (dialog, view) = makeStyledBzDialog(R.layout.dialog_bz_autocalib_mode)
        val select = { mode: AutoCalibrationController.Mode ->
            dialog.dismiss()
            showAutoCalibrationInstructionAndStart(mode)
        }
        view.findViewById<Button>(R.id.bzCalibModeFull).setOnClickListener {
            select(AutoCalibrationController.Mode.PRIMARY)
        }
        view.findViewById<Button>(R.id.bzCalibModeHvComp).setOnClickListener {
            select(AutoCalibrationController.Mode.HV_AND_COMPARATOR)
        }
        view.findViewById<Button>(R.id.bzCalibModePolyOnly).setOnClickListener {
            select(AutoCalibrationController.Mode.POLYNOMIAL_ONLY)
        }
        view.findViewById<Button>(R.id.bzCalibModeCancel).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    /**
     * Универсальная инструкция перед запуском любого режима. Время накопления не
     * указываем — оно зависит от активности источника; информативнее количество
     * импульсов в названии режима. Действия с источником сопровождаются звуковым
     * сигналом прибора (`cmd_find_device`).
     */
    private fun showAutoCalibrationInstructionAndStart(mode: AutoCalibrationController.Mode) {
        showStyledMessage(
            title = getString(R.string.calib_prep_title),
            body = getString(R.string.calib_prep_body),
            positive = getString(R.string.action_start),
            onPositive = { launchAutoCalibration(mode) },
        )
    }

    /**
     * Показывает универсальный 2-кнопочный стилизованный диалог поверх `dialog_bz_message.xml`.
     *
     * Используется как для подтверждений («Начать?»), так и для финальных сообщений
     * («Прервано: …») — в последнем случае вызывающий код может скрыть кнопку
     * `bzMsgNegative` через `findViewById(...)?.visibility = View.GONE`.
     *
     * @param title заголовок диалога (`bzMsgTitle`).
     * @param body основной текст (`bzMsgBody`), может быть многострочным.
     * @param positive подпись правой кнопки (зелёная подсветка `bz_accent`).
     * @param onPositive колбэк по «положительной» кнопке. Диалог закрывается ДО вызова.
     * @param negative подпись левой кнопки, по умолчанию «Отмена».
     * @param onNegative колбэк по «отрицательной» кнопке, опциональный.
     * @return `AlertDialog` — на случай если внешний код хочет программно отменить
     *   через `dismiss()` или модифицировать `findViewById(...)` уже показанного диалога.
     */
    private fun showStyledMessage(
        title: String,
        body: String,
        positive: String,
        onPositive: () -> Unit,
        negative: String = getString(R.string.action_cancel),
        onNegative: (() -> Unit)? = null,
    ): AlertDialog {
        val (dialog, view) = makeStyledBzDialog(R.layout.dialog_bz_message)
        view.findViewById<TextView>(R.id.bzMsgTitle).text = title
        view.findViewById<TextView>(R.id.bzMsgBody).text = body
        val posBtn = view.findViewById<Button>(R.id.bzMsgPositive)
        posBtn.text = positive
        posBtn.setOnClickListener { dialog.dismiss(); onPositive() }
        val negBtn = view.findViewById<Button>(R.id.bzMsgNegative)
        negBtn.text = negative
        negBtn.setOnClickListener { dialog.dismiss(); onNegative?.invoke() }
        dialog.show()
        return dialog
    }

    /**
     * Запускает процедуру и подписывается на [AutoCalibrationController.state] —
     * обновляет прогресс-диалог, ловит финальный AWAITING_APPLY и переключается
     * на диалог результата. При failure показывает диалог ошибки.
     */
    private fun launchAutoCalibration(mode: AutoCalibrationController.Mode) {
        launchControllerProcedure(dialogTitle = getString(R.string.calib_progress_title)) { ctrl -> ctrl.start(mode) }
    }

    /** Standalone подбор только компаратора при текущих ВВ и полиноме. */
    private fun showStandaloneComparatorTuningDialog() {
        if (!app.bluetoothInterface.connected) {
            Toast.makeText(requireContext(), getString(R.string.msg_device_not_connected), Toast.LENGTH_SHORT).show()
            return
        }
        showStyledMessage(
            title = getString(R.string.calib_comp_title),
            body = getString(R.string.calib_comp_body),
            positive = getString(R.string.action_start),
            onPositive = {
                launchControllerProcedure(dialogTitle = getString(R.string.calib_comp_title)) { ctrl ->
                    ctrl.startComparatorOnly()
                }
            },
        )
    }

    /**
     * Универсальная UI-обёртка для запуска любой процедуры [AutoCalibrationController].
     *
     * Объединяет общую механику двух точек входа — полной автокалибровки
     * ([launchAutoCalibration]) и standalone-подбора компаратора ([showStandaloneComparatorTuningDialog]):
     *
     *  1. Создаёт свежий [AutoCalibrationController] на `viewLifecycleOwner.lifecycleScope`
     *     (живёт ровно столько же, сколько фрагмент в фоновом состоянии).
     *  2. Включает `FLAG_KEEP_SCREEN_ON` — за длительную процедуру (5–15 мин) экран бы успел
     *     потухнуть, корутины бы не остановились но сценарий с UserPrompt'ом сломался бы.
     *  3. Показывает стилизованный прогресс-диалог `dialog_bz_autocalib_progress.xml`
     *     с заголовком [dialogTitle], кнопкой «Отмена» (вызывает `controller.cancel()`).
     *  4. Подписывается на `controller.state` — на каждый эмит обновляет заголовок фазы,
     *     текущее сообщение, прогресс-бар, строку параметров, и реагирует на:
     *      - `userPrompt != null` — показывает дочерний диалог-prompt с кнопкой «Готово».
     *        Каждый из 4 типов `UserPrompt` имеет свои заголовок и текст, заданные
     *        здесь жёстко (не в контроллере) — позволяет UI оставаться единственным
     *        источником правды для пользователя.
     *      - `Phase.AWAITING_APPLY` + `pendingResult != null` — закрывает прогресс и
     *        открывает [showAutoCalibrationResultDialog].
     *      - `Phase.DONE` — Toast «Завершена», перезагрузка значений в форме настроек.
     *      - `failure != null` — диалог ошибки.
     *  5. Запускает фактическое действие через [startAction] (typically `ctrl.start(mode)` или
     *     `ctrl.startComparatorOnly()`).
     *
     * @param dialogTitle отображается в шапке прогресс-диалога («Автокалибровка» / «Подбор компаратора»).
     * @param startAction вызывается ПОСЛЕ настройки UI и подписки на state. Получает свежий
     *   контроллер и решает что именно с ним делать.
     */
    private fun launchControllerProcedure(
        dialogTitle: String,
        startAction: (AutoCalibrationController) -> Unit,
    ) {
        val ctx = requireContext()
        val controller = AutoCalibrationController(
            scope = viewLifecycleOwner.lifecycleScope,
            host = object : AutoCalibrationHost {
                override fun activeConfig(): HardwareConfigValues =
                    appViewModel.activeHardwareConfigValues()

                override suspend fun writeConfig(config: HardwareConfigValues): Boolean =
                    appViewModel.writeHardwareConfigConfirmed(config)

                override fun sendCommand(command: UByte): Boolean =
                    appViewModel.sendDeviceCommand(command)

                override fun spectrumCopy(channels: Int): DoubleArray {
                    val live = appViewModel.state.value.measurements.liveSpectrum
                    return live?.counts?.toDoubleArray()?.copyOf(channels) ?: DoubleArray(channels)
                }

                override fun isSpectrometerRunning(): Boolean =
                    appViewModel.state.value.measurements.spectrometerRunning == true

                override fun getString(resId: Int, vararg formatArgs: Any): String =
                    if (formatArgs.isEmpty()) {
                        ctx.getString(resId)
                    } else {
                        ctx.getString(resId, *formatArgs)
                    }
            },
        )

        // Не даём экрану гаснуть на время процедуры.
        requireActivity().window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val releaseKeepScreenOn = {
            if (isAdded) requireActivity().window.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val (progressDialog, progView) = makeStyledBzDialog(
            R.layout.dialog_bz_autocalib_progress, cancelable = false)
        progView.findViewById<TextView>(R.id.bzCalibProgTitle).text = dialogTitle
        val phaseTv = progView.findViewById<TextView>(R.id.bzCalibProgPhase)
        val msgTv = progView.findViewById<TextView>(R.id.bzCalibProgMsg)
        val progressBar = progView.findViewById<android.widget.ProgressBar>(R.id.bzCalibProgBar)
        val paramsTv = progView.findViewById<TextView>(R.id.bzCalibProgParams)
        progView.findViewById<Button>(R.id.bzCalibProgCancel).setOnClickListener {
            controller.cancel()
            appViewModel.clearCalibration()
            progressDialog.dismiss()
            releaseKeepScreenOn()
        }
        progressDialog.show()

        var promptDialog: AlertDialog? = null

        // Подписка на StateFlow. Корутина живёт вместе с view-lifecycle.
        viewLifecycleOwner.lifecycleScope.launch {
            controller.state.collect { st ->
                if (!isAdded) return@collect
                appViewModel.publishCalibration(st)

                phaseTv.text = phaseTitle(st.phase)
                msgTv.text = st.message
                progressBar.isIndeterminate = (st.progressPercent == null && st.phase != AutoCalibrationController.Phase.IDLE)
                if (st.progressPercent != null) progressBar.progress = st.progressPercent
                paramsTv.text = paramsLine(st)

                // Запросы пользователю — отдельный стилизованный диалог поверх прогресса.
                val prompt = st.userPrompt
                if (prompt != null && promptDialog == null) {
                    val (title, msg) = when (prompt) {
                        AutoCalibrationController.UserPrompt.RemoveSourceForCompTuning ->
                            getString(R.string.calib_prompt_remove_title) to getString(R.string.calib_prompt_remove_comp_body)
                        AutoCalibrationController.UserPrompt.PlaceSourceForCalibration ->
                            getString(R.string.calib_prompt_return_title) to getString(R.string.calib_prompt_return_body)
                        AutoCalibrationController.UserPrompt.RemoveSourceForBackgroundCheck ->
                            getString(R.string.calib_prompt_remove_title) to getString(R.string.calib_prompt_remove_bg_body)
                        AutoCalibrationController.UserPrompt.PlaceSourceForPolynomOnly ->
                            getString(R.string.calib_prompt_place_title) to getString(R.string.calib_prompt_place_poly_body)
                    }
                    val (pd, pView) = makeStyledBzDialog(R.layout.dialog_bz_message, cancelable = false)
                    pView.findViewById<TextView>(R.id.bzMsgTitle).text = title
                    pView.findViewById<TextView>(R.id.bzMsgBody).text = msg
                    pView.findViewById<Button>(R.id.bzMsgNegative).visibility = View.GONE
                    val posBtn = pView.findViewById<Button>(R.id.bzMsgPositive)
                    posBtn.text = getString(R.string.action_done)
                    posBtn.setOnClickListener {
                        controller.resolveUserPrompt()
                        pd.dismiss()
                        promptDialog = null
                    }
                    promptDialog = pd
                    pd.show()
                }

                // Готов финальный пакет — закрываем прогресс, открываем результат.
                if (st.phase == AutoCalibrationController.Phase.AWAITING_APPLY && st.pendingResult != null) {
                    progressDialog.dismiss()
                    showAutoCalibrationResultDialog(controller, st.pendingResult, releaseKeepScreenOn)
                    return@collect
                }
                if (st.phase == AutoCalibrationController.Phase.DONE) {
                    progressDialog.dismiss()
                    releaseKeepScreenOn()
                    Toast.makeText(ctx, getString(R.string.calib_toast_done), Toast.LENGTH_LONG).show()
                    reloadConfigParameters()
                    return@collect
                }
                if (st.failure != null) {
                    progressDialog.dismiss()
                    releaseKeepScreenOn()
                    showStyledMessage(
                        title = getString(R.string.calib_aborted_title),
                        body = st.failure,
                        positive = getString(R.string.action_ok),
                        onPositive = {},
                    ).also { d ->
                        // У этого диалога не нужна Отмена — скрываем.
                        d.findViewById<Button>(R.id.bzMsgNegative)?.visibility = View.GONE
                    }
                    return@collect
                }
            }
        }

        startAction(controller)
    }

    /** Локализованный заголовок текущей фазы. */
    private fun phaseTitle(phase: AutoCalibrationController.Phase): String = when (phase) {
        AutoCalibrationController.Phase.IDLE -> getString(R.string.calib_phase_idle)
        AutoCalibrationController.Phase.HV_TUNING -> getString(R.string.calib_phase_hv)
        AutoCalibrationController.Phase.COMPARATOR_TUNING -> getString(R.string.calib_phase_comp)
        AutoCalibrationController.Phase.ACCUMULATING -> getString(R.string.calib_phase_accumulating)
        AutoCalibrationController.Phase.ANALYZING -> getString(R.string.calib_phase_analyzing)
        AutoCalibrationController.Phase.BACKGROUND_CHECK -> getString(R.string.calib_phase_background)
        AutoCalibrationController.Phase.AWAITING_APPLY -> getString(R.string.calib_phase_done)
        AutoCalibrationController.Phase.APPLYING -> getString(R.string.calib_phase_applying)
        AutoCalibrationController.Phase.DONE -> getString(R.string.calib_phase_done)
    }

    /** Однострочная сводка текущих параметров для нижней строки прогресс-диалога. */
    private fun paramsLine(st: AutoCalibrationController.State): String {
        val parts = mutableListOf<String>()
        if (st.currentHv > 0) parts += getString(R.string.calib_param_hv, st.currentHv)
        if (st.currentComparator > 0) parts += getString(R.string.calib_param_comp, st.currentComparator)
        if (st.iteration > 0) parts += getString(R.string.calib_param_iter, st.iteration)
        return parts.joinToString(" · ")
    }

    /**
     * Финальный диалог результата с найденными пиками, невязкой и сравнением «было → стало».
     * По «Применить» — отправляет все параметры в прибор через [AutoCalibrationController.applyPending].
     */
    private fun showAutoCalibrationResultDialog(
        controller: AutoCalibrationController,
        result: AutoCalibrationController.PendingResult,
        releaseKeepScreenOn: () -> Unit,
    ) {
        val sb = StringBuilder()
        sb.append(getString(R.string.calib_res_hv, result.oldHv, result.newHv)).append("\n")
        sb.append(getString(R.string.calib_res_comp, result.oldComparator, result.newComparator)).append("\n\n")
        sb.append(getString(R.string.calib_res_poly)).append("\n")
        sb.append("  A = %.7f\n".format(result.cA))
        sb.append("  B = %.5f\n".format(result.cB))
        sb.append("  C = %.2f\n".format(result.cC))
        sb.append(getString(R.string.calib_res_top, result.eAtLastChannel)).append("\n")
        if (result.peaks.isNotEmpty()) {
            sb.append("\n").append(getString(R.string.calib_res_peaks, result.residualKev)).append("\n")
            for (p in result.peaks) {
                val predicted = result.cA * p.channel * p.channel + result.cB * p.channel + result.cC
                val diff = predicted - p.expectedEnergyKev
                sb.append(getString(R.string.calib_res_peak_line, p.expectedEnergyKev, p.channel, diff, p.countsInWindow)).append("\n")
            }
        }

        val (dialog, view) = makeStyledBzDialog(R.layout.dialog_bz_autocalib_result, cancelable = false)
        view.findViewById<TextView>(R.id.bzCalibResultBody).text = sb.toString()
        view.findViewById<Button>(R.id.bzCalibResultApply).setOnClickListener {
            dialog.dismiss()
            controller.applyPending()
        }
        view.findViewById<Button>(R.id.bzCalibResultCancel).setOnClickListener {
            appViewModel.clearCalibration()
            dialog.dismiss()
            releaseKeepScreenOn()
        }
        dialog.show()
    }

    /**
     * Обработчик переключения стиля графика спектра (линия / гистограмма) в SeekBar-ах
     * настройки цветов. Обновляет выбранный цвет в settings state и перерисовывает
     * превью через [drawExmple.exampRedraw].
     *
     * @param checkedId ID выбранного RadioButton (rbLine / rbHistogram).
     */
    private fun changeSpectrType(checkedId: Int) {
        noChange = false
        selectedGraphColor()?.let { color ->
            selA.setProgress(Color.alpha(color), false)
            selR.setProgress(Color.red(color), false)
            selG.setProgress(Color.green(color), false)
            selB.setProgress(Color.blue(color), false)
        }
        redrawGraphPreview()
        noChange = true
    }

    /**
     * Обновляет app-настройки и аппаратные контролы значениями из ViewModel state.
     *
     * Вызывается:
     *  - В [onViewCreated] для начального заполнения
     */
    fun reloadConfigParameters() {
        val settings = appViewModel.state.value.appSettings
        val graph = settings.graph
        if (settings.selectedDeviceAddress.isNotEmpty()) {
            settingsViews.textMACADR.setText(settings.selectedDeviceAddress)
        }
        when (settings.trackExportFormat) {
            TrackExportFormat.KML -> settingsViews.rbKMLType.isChecked = true
            TrackExportFormat.GPX -> settingsViews.rbGPXType.isChecked = true
        }
        when (settings.spectrumExportFormat) {
            SpectrumExportFormat.BQMON -> settingsViews.rbSpctTypeBq.isChecked = true
            SpectrumExportFormat.SPE -> settingsViews.rbSpctTypeSPE.isChecked = true
        }
        when (graph.spectrumType) {
            SpectrumGraphType.LINE -> settingsViews.rbLineSpectr.isChecked = true
            SpectrumGraphType.HISTOGRAM -> settingsViews.rbGistogramSpectr.isChecked = true
        }
        reloadDeviceConfigParameters()
        settingsViews.editRejectChann.setText(graph.rejectedChannels.toString())
        settingsViews.editSMA.setText(graph.smoothingWindow.toString())
        settingsViews.cbFullScrn.isChecked = settings.fullScreen
        settingsViews.textAppLogLevel.setText(settings.applicationLogLevel.toString())
        paddingTextLeft.setText(graph.paddingLeft.toString())
        paddingTextRight.setText(graph.paddingRight.toString())
        settingsViews.textXZoom.setText(graph.spectrumZoom.toString())
        rgUnit.check(if (settings.doseUnitMode == DoseUnitMode.MICRO_SIEVERT) rbuSvh.id else rbuRh.id)
        textDetectName.text = appViewModel.state.value.detector.available
            .firstOrNull { it.id == settings.selectedDetectorId }
            ?.name.orEmpty()
    }

    private fun reloadDeviceConfigParameters() {
        val config = appViewModel.state.value.hardwareConfig.activeConfig?.values ?: return
        val isSievert = appViewModel.state.value.appSettings.doseUnitMode == DoseUnitMode.MICRO_SIEVERT
        when {
            !config.soundFeedbackEnabled -> settingsViews.rbClickNone.isChecked = true
            config.soundFeedbackEveryTenth -> settingsViews.rbClick10.isChecked = true
            else -> settingsViews.rbClick1.isChecked = true
        }
        when {
            !config.ledFeedbackEnabled -> settingsViews.rbLedNone.isChecked = true
            config.ledFeedbackEveryTenth -> settingsViews.rbLed10.isChecked = true
            else -> settingsViews.rbLed1.isChecked = true
        }
        settingsViews.cbSpectrometr.isChecked = config.autoStartSpectrometer
        when (config.resolution) {
            SpectrumResolution.CHANNELS_1024 -> settingsViews.rbResolution1024.isChecked = true
            SpectrumResolution.CHANNELS_2048 -> settingsViews.rbResolution2048.isChecked = true
            SpectrumResolution.CHANNELS_4096 -> settingsViews.rbResolution4096.isChecked = true
        }

        settingsViews.editLevel1.setText(levelToText(config.level1, isSievert))
        settingsViews.editLevel2.setText(levelToText(config.level2, isSievert))
        settingsViews.editLevel3.setText(levelToText(config.level3, isSievert))
        updateLevelUnitLabels()
        settingsViews.cbSoundLevel1.isChecked = config.soundLevel1
        settingsViews.cbSoundLevel2.isChecked = config.soundLevel2
        settingsViews.cbSoundLevel3.isChecked = config.soundLevel3
        settingsViews.cbVibroLevel1.isChecked = config.vibrationLevel1
        settingsViews.cbVibroLevel2.isChecked = config.vibrationLevel2
        settingsViews.cbVibroLevel3.isChecked = config.vibrationLevel3
        val df = DecimalFormat("###0.##################", DecimalFormatSymbols(Locale.US))
        settingsViews.editPolinomA.setText(df.format(config.calCoefficientA))
        settingsViews.editPolinomB.setText(df.format(config.calCoefficientB))
        settingsViews.editPolinomC.setText(df.format(config.calCoefficientC))
        settingsViews.editPolinomD.setText(df.format(config.calCoefficientD))
        settingsViews.editPolinomE.setText(df.format(config.calCoefficientE))
        settingsViews.editCPS2Rh.setText(config.cpsToMicroRoentgenPerHour.toString())
        settingsViews.editHVoltage.setText(config.highVoltage.toString())
        settingsViews.editHVTempCoef.setText(config.highVoltageTemperatureCoefficient.toString())
        settingsViews.editComparator.setText(config.comparator.toString())
        settingsViews.aqureEdit.setText(config.acquireValue.toString())
        settingsViews.sampleTimeEdit.setText(config.sampleTime.toString())
    }

    /** Порог из прибора (целые мкР/ч) → текст поля: мкР/ч целым или мкЗв/ч с двумя знаками (1 мкЗв/ч = 100 мкР/ч). */
    private fun levelToText(uR: Int, sv: Boolean): String =
        if (sv) String.format(Locale.US, "%.2f", uR / 100.0) else uR.toString()

    /** Текст поля → порог в целых мкР/ч (как хранит прибор, uint16). Пустой/неверный ввод → 0. */
    private fun textToLevel(text: String, sv: Boolean): Int {
        val v = text.trim().replace(',', '.').toDoubleOrNull() ?: return 0
        return Math.round(if (sv) v * 100.0 else v).toInt().coerceIn(0, 65535)
    }

    private fun updateLevelUnitLabels() {
        val isSievert = appViewModel.state.value.appSettings.doseUnitMode == DoseUnitMode.MICRO_SIEVERT
        val label = getString(if (isSievert) R.string.setup_unit_usvh else R.string.setup_unit_urh)
        tvLevelUnits.forEach { it.text = label }
        // Прибор хранит целые мкР/ч: десятичная точка нужна только в мкЗв/ч
        val inputType = if (isSievert) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        else InputType.TYPE_CLASS_NUMBER
        view?.let { root ->
            listOf(R.id.editLevel1, R.id.editLevel2, R.id.editLevel3)
                .map { root.findViewById<EditText>(it) }
                .forEach { it.inputType = inputType }
        }
    }

    /** Смена единиц: введённый текст порогов разбирается в старых единицах (до записи в unitsMess) и показывается в новых. */
    private fun switchLevelUnits(newUnits: Int) {
        val currentSettings = appViewModel.state.value.appSettings
        val oldMode = currentSettings.doseUnitMode
        val newMode = if (newUnits == 1) DoseUnitMode.MICRO_SIEVERT else DoseUnitMode.MICRO_ROENTGEN
        if (newMode == oldMode) return
        val edits = view?.let { root ->
            listOf(R.id.editLevel1, R.id.editLevel2, R.id.editLevel3)
                .map { root.findViewById<EditText>(it) }
        } ?: return
        val wasSievert = oldMode == DoseUnitMode.MICRO_SIEVERT
        val isSievert = newMode == DoseUnitMode.MICRO_SIEVERT
        val levels = edits.map { textToLevel(it.text.toString(), wasSievert) }
        appViewModel.updateAppSettings(
            currentSettings.copy(doseUnitMode = newMode),
            persist = false,
        )
        edits.forEachIndexed { index, edit -> edit.setText(levelToText(levels[index], isSievert)) }
        updateLevelUnitLabels()
    }

    /**
     * Конвертирует массив байт (little-endian double, 8 байт на элемент) в [DoubleArray].
     * Используется в [loadChiFile] для парсинга бинарного формата χ-вектора.
     */
    private fun bytesToDoubleArray(bytes: ByteArray): DoubleArray {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return DoubleArray(bytes.size / 8) { buffer.getDouble() }
    }

    /**
     * Загружает χ-вектор (1024 значения Double, little-endian, 8192 байта) из файла по
     * [Uri], создаёт новую запись [data.entity.DetectorType] в БД и помечает её активной.
     *
     * Используется в импорте детектора из файла. После успешной загрузки [DoseCalculator.chiVectorOrg]
     * обновляется и MLEM-расчёт начнёт использовать новый χ.
     */
    private fun loadChiFile(uri: Uri) {
        lifecycleScope.launch {
            try {
                val chiVector = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    requireContext().contentResolver.openInputStream(uri)?.use { inputStream ->
                        val bytes = inputStream.readBytes()
                        if (bytes.size % 8 != 0) {
                            throw IllegalArgumentException("Illegal file size: size not multiple 8")
                        }
                        bytesToDoubleArray(bytes)
                    } ?: throw IOException("File read error")
                }
                if (chiVector.size != 1024) {
                    Toast.makeText(requireContext(), getString(R.string.setup_toast_chi_illegal, chiVector.size), Toast.LENGTH_LONG).show()
                } else {
                    val detectorId = appViewModel.state.value.appSettings.selectedDetectorId
                    if (detectorId == null) {
                        Toast.makeText(requireContext(), getString(R.string.setup_toast_chi_update_error), Toast.LENGTH_LONG).show()
                    } else {
                        appViewModel.updateDetectorChi(detectorId, chiVector) { saved ->
                            if (!isAdded) return@updateDetectorChi
                            val message = if (saved) {
                                getString(R.string.setup_toast_chi_saved)
                            } else {
                                getString(R.string.setup_toast_chi_update_error)
                            }
                            Toast.makeText(requireContext(), message, if (saved) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("BluZ-BT", "Error: ${e.message}", e)
                Toast.makeText(requireContext(), getString(R.string.msg_error_fmt, e.localizedMessage), Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Пишет настройки приложения и последнюю известную конфигурацию прибора в JSON-файл ([SettingsFile]). */
    private fun exportSettings(uri: Uri) {
        persistAppSettingsFromView()
        val device = appViewModel.activeHardwareConfigValues().takeIf { appViewModel.state.value.connection.deviceReady }
        val text = SettingsFile.encode(appViewModel.state.value.appSettings, device)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireContext().contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
                        ?: throw IOException("File write error")
                }
                Toast.makeText(requireContext(), R.string.settings_toast_export_done, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Log.e("BluZ-BT", "Settings export error: ${e.message}", e)
                Toast.makeText(requireContext(), getString(R.string.msg_error_fmt, e.localizedMessage), Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * Читает и разбирает файл настроек, затем просит подтверждение: при подключённом приборе настройки
     * будут записаны и в него, иначе меняются только настройки приложения.
     */
    private fun importSettings(uri: Uri) {
        lifecycleScope.launch {
            val imported = try {
                val text = withContext(Dispatchers.IO) {
                    requireContext().contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                        ?: throw IOException("File read error")
                }
                SettingsFile.decode(text, appViewModel.state.value.appSettings, appViewModel.activeHardwareConfigValues())
            } catch (e: IllegalArgumentException) {
                Toast.makeText(requireContext(), R.string.settings_toast_import_bad_file, Toast.LENGTH_LONG).show()
                return@launch
            } catch (e: Exception) {
                Log.e("BluZ-BT", "Settings import error: ${e.message}", e)
                Toast.makeText(requireContext(), getString(R.string.msg_error_fmt, e.localizedMessage), Toast.LENGTH_LONG).show()
                return@launch
            }
            val deviceReady = appViewModel.state.value.connection.deviceReady
            val writeToDevice = imported.device != null && deviceReady
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.settings_import_title)
                .setMessage(
                    when {
                        writeToDevice -> R.string.settings_import_device_msg
                        !deviceReady -> R.string.settings_import_no_device_msg
                        else -> R.string.settings_import_no_device_section_msg
                    }
                )
                .setPositiveButton(R.string.action_yes) { _, _ -> applyImportedSettings(imported, writeToDevice) }
                .setNegativeButton(R.string.action_no, null)
                .show()
        }
    }

    private fun applyImportedSettings(imported: ImportedSettings, writeToDevice: Boolean) {
        appViewModel.updateAppSettings(imported.app)
        // Поля экрана перечитываются из состояния, иначе onPause перезапишет импортированное старыми значениями.
        reloadConfigParameters()
        view?.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.bzSwitchBatteryPercent)
            ?.isChecked = imported.app.showBatteryPercent
        view?.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.bzSwitchDayTheme)
            ?.isChecked = imported.app.themeMode == ThemeMode.DAY
        changeSpectrType(rgTypeSpec.checkedRadioButtonId)
        if (!writeToDevice) {
            Toast.makeText(requireContext(), R.string.settings_toast_import_done, Toast.LENGTH_SHORT).show()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val confirmed = appViewModel.writeHardwareConfigConfirmed(imported.device!!)
            val message = if (confirmed) R.string.settings_toast_write_response else R.string.settings_toast_write_timeout
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
        }
    }

    /** Возвращает отображаемое имя файла из [Uri] через ContentResolver / OpenableColumns. */
    private fun getFileNameFromUri(uri: Uri): String? {
        var name: String? = null
        val cursor = requireContext().contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (it.moveToFirst() && nameIndex != -1) {
                name = it.getString(nameIndex)
            }
        }
        return name ?: uri.lastPathSegment
    }

    /** Обработчик результата выбора файла через `ActivityResultContracts.OpenDocument`.
     *  Проверяет, что имя файла соответствует ожидаемому формату, и запускает [loadChiFile]. */
    private fun handleChiFileSelection(uri: Uri) {
        val fileName = getFileNameFromUri(uri) ?: "unknown"
        if (!fileName.endsWith(".chi", ignoreCase = true)) {
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.setup_chi_bad_format)
                .setMessage(getString(R.string.setup_chi_bad_format_msg, fileName))
                .setPositiveButton(R.string.action_yes) { _, _ -> loadChiFile(uri) }
                .setNegativeButton(R.string.action_no, null)
                .show()
        } else {
            loadChiFile(uri)
        }
    }
}
