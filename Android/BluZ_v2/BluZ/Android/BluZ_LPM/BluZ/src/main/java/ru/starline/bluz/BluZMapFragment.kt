package ru.starline.bluz

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.Environment
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.yandex.mapkit.Animation
import com.yandex.mapkit.MapKitFactory
import com.yandex.mapkit.geometry.Circle
import com.yandex.mapkit.geometry.Point
import com.yandex.mapkit.map.CameraPosition
import com.yandex.mapkit.map.CircleMapObject
import com.yandex.mapkit.map.InputListener
import com.yandex.mapkit.map.Map
import com.yandex.mapkit.map.PlacemarkMapObject
import com.yandex.mapkit.mapview.MapView
import com.yandex.runtime.image.ImageProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.lang.Math.toRadians
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.launch
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import ru.starline.bluz.TrackPoint
import java.text.DecimalFormatSymbols

/**
 * Вкладка карты с GPS-трекингом радиационного фона.
 *
 * **SDK:** Yandex MapKit `4.19.0-lite`. API-ключ из `BuildConfig.MAPKIT_API_KEY`.
 *
 * **Жизненный цикл MapView** — критично:
 *  - `onStart`: `MapKitFactory.getInstance().onStart()` + `mapViewPlan.onStart()`
 *  - `onStop`: то же в обратном порядке. Иначе утечки и/или краши.
 *
 * **Треки и точки:**
 *  - [data.entity.Track] — название, дата создания, флаги isActive/isHidden, `cps2urh`
 *  - [data.entity.TrackDetail] — точка трека (lat/lon/cps/magnitude/...), FK на Track
 *  - Управление через [AppViewModel] и `TrackState`; фрагмент не держит DAO или трек в глобальном объекте.
 *
 * **Отрисовка** ([redrawtMap]):
 *  1. Загрузка точек выбранного трека из БД
 *  2. Подготовка локальной палитры цветов — 32 [ImageProvider]
 *     с цветами от синего до красного (нормализация по min/max CPS трека)
 *  3. Для каждой точки `addPlacemark` с цветной иконкой
 *  4. Расчёт bounding box и применение camera position
 *
 * **Маркер «моё место»:**
 *  - [myLocationCross] — красный крест 40×40 px (Bitmap → ImageProvider)
 *  - [myLocationAccuracy] — серый полупрозрачный круг радиусом `location.accuracy`
 *  - Обновляются в [updateMyLocationOnMap] на каждый GPS callback
 *  - **Важно:** `mapObjects.clear()` (при create/delete/select track) уничтожает их →
 *    [resetMyLocationMarkers] обнуляет ссылки + проверка `isValid` в начале update-метода
 *
 * **GPS-трекинг:**
 *  - `ContinuousLocationManager` запускается в [onStart], останавливается в [onStop]
 *    (если нет активной записи — иначе нужен для записи)
 *  - При активной записи [MainActivity.recordTrackPoint] вставляет
 *    точку при каждом BLE-фрейме
 *  - При выходе из приложения [MainActivity.performExit] стартует [BleMonitoringService]
 *    для фоновой записи
 *
 * **Экспорт:** KML (с цветной палитрой) или CSV в `/Documents/BluZ/`.
 *
 * **Ночной режим карты** = тема приложения: `map.isNightModeEnabled = !ThemePrefs.isDayTheme(...)`.
 */
class BluZMapFragment : Fragment() {

    private val appViewModel: AppViewModel by lazy(LazyThreadSafetyMode.NONE) {
        androidx.lifecycle.ViewModelProvider(requireActivity())[AppViewModel::class.java]
    }

    private fun currentCpsToDoseCoefficient(): Float =
        appViewModel.state.value.hardwareConfig.draft?.cpsToMicroRoentgenPerHour
            ?: appViewModel.state.value.hardwareConfig.activeConfig?.values?.cpsToMicroRoentgenPerHour
            ?: 0f

    private var mapInputListener: InputListener? = null
    private var allTrackPoints: List<TrackPoint> = emptyList()
    private var currentLocation: Location? = null
    private var locationManager: ContinuousLocationManager? = null
    private var map: Map? = null
    private var hideHintRunnable: Runnable? = null
    private lateinit var mapViewPlan: MapView
    private var cps2urh: Float? = 0f
    private lateinit var hintView: TextView
    private val trackPointImages = arrayOfNulls<ImageProvider>(32)
    private var invalidTrackPointImage: ImageProvider? = null

    private val trackPointColors = intArrayOf(
        0x7F0117FF, 0x7F012FFF, 0x7F0147FF, 0x7F0060FF, 0x7F0076FE, 0x7F008EFE, 0x7F01A6FF, 0x7F01BEFF,
        0x7F01D6FF, 0x7F00EDFF, 0x7F06FFF9, 0x7F1EFFDF, 0x7F38FFC8, 0x7F4FFEAF, 0x7F67FF98, 0x7F7EFF80,
        0x7F97FF68, 0x7FAFFF4E, 0x7FC6FF36, 0x7FE0FF1E, 0x7FF9FF07, 0x7FFEED00, 0x7FFFD600, 0x7FFFBE00,
        0x7FFFA600, 0x7FFF8E01, 0x7FFF7701, 0x7FFF5F01, 0x7FFF4700, 0x7FFF2F00, 0x7FFF1700, 0x7FFE0000,
    )

    private val kmlTrackPointColors = trackPointColors.map { color ->
        String.format(
            Locale.US,
            "%02X%02X%02X%02X",
            Color.alpha(color),
            Color.blue(color),
            Color.green(color),
            Color.red(color),
        )
    }

    // Маркер текущего местоположения: красный крест + круг точности
    private var myLocationCross: PlacemarkMapObject? = null
    private var myLocationAccuracy: CircleMapObject? = null
    private val myLocationCrossImage: ImageProvider by lazy { createMyLocationCrossImage() }

    /**
     * Старт MapView. Обязательно дёргать `MapKitFactory.getInstance().onStart()` +
     * `mapViewPlan.onStart()` — иначе карта не отрисует тайлы.
     *
    * Также запускает GPS-обновления, пока вкладка видна.
     */
    override fun onStart() {
        super.onStart()
        if (::mapViewPlan.isInitialized) {
            MapKitFactory.getInstance().onStart()
            mapViewPlan.onStart()
        }
        // Включаем GPS-обновления пока вкладка карты видна
        locationManager?.startLocationUpdates()
    }

    /**
    * Стоп MapView, MapKit и map-only GPS обновлений. Фоновая запись имеет собственный location provider.
     */
    override fun onStop() {
        super.onStop()
        if (::mapViewPlan.isInitialized) {
            mapViewPlan.onStop()
            MapKitFactory.getInstance().onStop()
        }
        locationManager?.stopLocationUpdates()
    }

    /**
     * Сброс ссылок на MapObject ([myLocationCross], [myLocationAccuracy]). Они привязаны
     * к старому [com.yandex.mapkit.mapview.MapView], при пересоздании view (поворот) будут
     * созданы заново в [updateMyLocationOnMap].
     */
    override fun onDestroyView() {
        // Сброс ссылок на MapObject — они привязаны к старому MapView и будут пересозданы
        myLocationCross = null
        myLocationAccuracy = null
        super.onDestroyView()
    }

    /**
     * Снимает [mapInputListener] с карты и убирает pending Runnable для скрытия hint-popup.
     * Без этого после уничтожения фрагмента остались бы висящие callback-и → утечки.
     */
    override fun onDestroy() {
        mapInputListener?.let {
            map?.removeInputListener(it)
        }
        if (::hintView.isInitialized) {
            hideHintRunnable?.let { hintView.removeCallbacks(it) }
        }
        super.onDestroy()
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? = inflater.inflate(R.layout.map_layout, container, false)

    @SuppressLint("MissingPermission")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        hintView = TextView(requireContext()).apply {
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            setBackgroundResource(R.drawable.hint_background)
            textSize = 12f
            setTextColor(Color.BLACK)
            visibility = View.GONE
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }

        mapViewPlan = view.findViewById<MapView>(R.id.mapview)

        val rootLayout = view.findViewById<ViewGroup>(R.id.map_Layout)
        rootLayout.addView(
            hintView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        /*
        mapViewPlan.addView(
            hintView,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )*/

        val buttonSaveTrack = view.findViewById<Button>(R.id.buttonSaveTrack)
        buttonSaveTrack.setOnClickListener {
            val sdf = SimpleDateFormat("dd.MM.yy HH:mm:ss", Locale.getDefault())
            val symbols = DecimalFormatSymbols().apply {
                decimalSeparator = '.' // Жестко задаем точку
            }
            val df = DecimalFormat("#.##", symbols).apply { roundingMode = RoundingMode.HALF_UP }
            val documentsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).absolutePath
            val bluzDir = File("$documentsDir/BluZ")
            if (!bluzDir.exists()) {
                bluzDir.mkdirs()
            }
            val trackState = appViewModel.state.value.track
            val trackId = trackState.displayedTrackId
            val trackName = trackState.tracks.firstOrNull { it.id == trackId }?.name.orEmpty()
            if (trackId == null || trackName.isEmpty()) {
                Toast.makeText(context, getString(R.string.map_toast_track_not_selected), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            when (appViewModel.state.value.appSettings.trackExportFormat) {
                /* Сохранение трека в формате KML */
                TrackExportFormat.KML -> {
                    if (trackName.isNotEmpty()) {
                        val fileKML = File("$documentsDir/BluZ/$trackName.kml")
                        if (fileKML.exists()) {
                            fileKML.delete()
                        }
                        Log.i("BluZ-BT", "File: $fileKML")
                        try {
                            if (fileKML.createNewFile()) {
                                Log.d("BluZ-BT", "File create Ok.")
                                val outputStream = FileOutputStream(fileKML)
                                var kmlTmp = resources.openRawResource(R.raw.track_header)
                                    .bufferedReader().use { it.readText() }
                                val kmlHdr = kmlTmp.replace("____NAME____", trackName)
                                    .replace("____DECRIPTION____", "BluZ KML")
                                outputStream.write(kmlHdr.toByteArray())

                                kmlTmp = resources.openRawResource(R.raw.track_style)
                                    .bufferedReader().use { it.readText() }
                                var kmlStl = ""
                                for (iclr in 0..31) {
                                    kmlStl = kmlTmp.replace("____ID____", "Stl$iclr")
                                        .replace("____COLOR____", kmlTrackPointColors[iclr])
                                    outputStream.write(kmlStl.toByteArray())
                                }
                                kmlStl = kmlTmp.replace("____ID____", "blackStyle")
                                    .replace("____COLOR____", "7f000000")
                                outputStream.write(kmlStl.toByteArray())
                                kmlTmp = resources.openRawResource(R.raw.track_point)
                                    .bufferedReader().use { it.readText() }

                                lifecycleScope.launch {
                                    appViewModel.selectDisplayedTrack(trackId)
                                    val doseCoefficient = getTrackDoseCoefficient(trackId)
                                    val maxMin = appViewModel.trackCpsRange(trackId)
                                    val mn = maxMin?.min ?: 0L
                                    val mx = maxMin?.max ?: 0L
                                    val dlt = mx - mn
                                    var kfc = 1.0
                                    if (dlt > 0) {
                                        kfc = 31.0 / dlt
                                    }
                                    Log.d("BluZ-BT", "Max: $mx, Min: $mn, Koef: $kfc")
                                    val trcDet = appViewModel.state.value.track.displayedPoints
                                    if (trcDet.isNotEmpty()) {
                                        for (detLoc in trcDet) {
                                            if (detLoc.latitude != 0.0 && detLoc.longitude != 0.0) {
                                                val styleStr = if (detLoc.cps >= 0) {
                                                    "#Stl" + (kfc * (detLoc.cps - mn)).toInt()
                                                } else {
                                                    "#blackStyle"
                                                }
                                                val isSievert = appViewModel.state.value.appSettings.doseUnitMode == DoseUnitMode.MICRO_SIEVERT
                                                val uK = if (isSievert) 0.01f else 1.0f
                                                val kmlPnt = kmlTmp.replace(
                                                    "____POINT____",
                                                    "CPS:" + df.format(detLoc.cps) + " / " + df.format(
                                                        DoseRateCalculator.cpsToMicroRoentgenPerHour(detLoc.cps, doseCoefficient) * uK
                                                    ) + if (isSievert) "uSv/h" else "uR/h"
                                                )
                                                    .replace("____STR1____", "Time:" + sdf.format(Date(detLoc.timestampEpochSeconds * 1000)))
                                                    .replace("____STR2____", "Speed:" + df.format(detLoc.speedMetersPerSecond * 3.6f) + " km/h")
                                                    .replace("____STR3____", "Altit:" + df.format(detLoc.altitudeMeters))
                                                    .replace("____STR4____", "Accur:" + df.format(detLoc.accuracyMeters))
                                                    .replace("____STR5____", "Magn:" + df.format(detLoc.magneticFieldMicrotesla))
                                                    .replace(
                                                        "____LOC____",
                                                        rectPolyGen(detLoc.latitude, detLoc.longitude, detLoc.accuracyMeters.toDouble(), detLoc.altitudeMeters)
                                                    )
                                                    .replace("____STYLE____", styleStr)
                                                outputStream.write(kmlPnt.toByteArray())
                                            }
                                        }
                                        kmlTmp = resources.openRawResource(R.raw.track_footer)
                                            .bufferedReader().use { it.readText() }
                                        outputStream.write(kmlTmp.toByteArray())
                                        outputStream.close()
                                        Toast.makeText(context, getString(R.string.map_toast_saved, fileKML.toString()), Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        } catch (e: IOException) {
                            Toast.makeText(context, getString(R.string.map_toast_save_error, e.toString()), Toast.LENGTH_SHORT).show()
                            Log.e("BluZ-BT", "Error: ", e)
                        }
                    } else {
                        Toast.makeText(context, getString(R.string.map_toast_track_not_selected), Toast.LENGTH_SHORT).show()
                    }
                }
                /* Сохранение трека в формате CSV */
                TrackExportFormat.GPX -> {
                    if (trackName.isNotEmpty()) {
                        val fileCSV = File("$documentsDir/BluZ/$trackName.csv")
                        if (fileCSV.exists()) {
                            fileCSV.delete()
                        }
                        Log.i("BluZ-BT", "File: $fileCSV")
                        try {
                            if (fileCSV.createNewFile()) {
                                Log.d("BluZ-BT", "File create Ok.")
                                val outputStream = FileOutputStream(fileCSV)
                                var csvTmp = resources.openRawResource(R.raw.track_header_csv)
                                    .bufferedReader().use { it.readText() }
                                outputStream.write(csvTmp.toByteArray())
                                csvTmp = resources.openRawResource(R.raw.track_detale_csv)
                                    .bufferedReader().use { it.readText() }
                                lifecycleScope.launch {
                                    appViewModel.selectDisplayedTrack(trackId)
                                    val doseCoefficient = getTrackDoseCoefficient(trackId)
                                    val trcDet = appViewModel.state.value.track.displayedPoints
                                    if (trcDet.isNotEmpty()) {
                                        for (detLoc in trcDet) {
                                            if (detLoc.latitude != 0.0 && detLoc.longitude != 0.0) {
                                                val csvPnt = csvTmp
                                                    .replace("___TIME___", detLoc.timestampEpochSeconds.toString())
                                                    .replace(
                                                        "___DOSE___",
                                                        df.format(DoseRateCalculator.cpsToMicroRoentgenPerHour(detLoc.cps, doseCoefficient))
                                                    )
                                                    .replace("___LAT___", detLoc.latitude.toString())
                                                    .replace("___LNG___", detLoc.longitude.toString())
                                                    .replace("___ALT___", df.format(detLoc.altitudeMeters))
                                                    .replace("___SPEED___", df.format(detLoc.speedMetersPerSecond * 3.6f))
                                                    .replace("___CPS___", df.format(detLoc.cps))
                                                    .replace("___ACCUR___", df.format(detLoc.accuracyMeters))
                                                    .replace("___MAGN___", df.format(detLoc.magneticFieldMicrotesla))
                                                outputStream.write(csvPnt.toByteArray())
                                            }
                                        }
                                        outputStream.close()
                                        Toast.makeText(context, getString(R.string.map_toast_saved, fileCSV.toString()), Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, getString(R.string.map_toast_track_empty, trackName), Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        } catch (e: IOException) {
                            Toast.makeText(context, getString(R.string.map_toast_save_error, e.toString()), Toast.LENGTH_SHORT).show()
                            Log.e("BluZ-BT", "Error: ", e)
                        }
                    } else {
                        Toast.makeText(context, getString(R.string.map_toast_track_not_selected), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        when (appViewModel.state.value.appSettings.trackExportFormat) {
            TrackExportFormat.KML -> buttonSaveTrack.text = resources.getString(R.string.textKML)
            TrackExportFormat.GPX -> buttonSaveTrack.text = resources.getString(R.string.textGPX)
        }

        val recordTrackButton = view.findViewById<Button>(R.id.buttonRecord)
        val currentTrackNameView = view.findViewById<TextView>(R.id.textCurrentTrack)
        val initialTrackState = appViewModel.state.value.track
        var lastDisplayedTrackId: Long? = null
        var lastRecordedPoint = initialTrackState.latestRecordedPoint
        viewLifecycleOwner.lifecycleScope.launch {
            appViewModel.state.collect { state ->
                val trackState = state.track
                val displayedTrackId = trackState.displayedTrackId ?: trackState.activeTrackId
                val displayedTrackName = trackState.tracks
                    .firstOrNull { it.id == displayedTrackId }
                    ?.name
                    .orEmpty()
                currentTrackNameView.text = getString(R.string.current_track_label, displayedTrackName)

                if (displayedTrackId != lastDisplayedTrackId) {
                    lastDisplayedTrackId = displayedTrackId
                    if (displayedTrackId == null) {
                        map?.mapObjects?.clear()
                        resetMyLocationMarkers()
                    } else {
                        map?.mapObjects?.clear()
                        resetMyLocationMarkers()
                        redrawtMap(displayedTrackId)
                    }
                }

                if (trackState.recordingTrackId != null) {
                    recordTrackButton.text = getString(R.string.stopRec)
                    recordTrackButton.setTextColor(Color.RED)
                } else {
                    recordTrackButton.text = getString(R.string.startRec)
                    recordTrackButton.setTextColor(resources.getColor(R.color.buttonTextColor, requireContext().theme))
                }

                val latestPoint = trackState.latestRecordedPoint
                if (latestPoint != null && latestPoint != lastRecordedPoint) {
                    lastRecordedPoint = latestPoint
                    if (latestPoint.trackId == trackState.displayedTrackId) {
                        addLiveTrackPoint(latestPoint, state)
                    }
                }
            }
        }

        recordTrackButton.setOnClickListener {
            val recordingTrackId = appViewModel.state.value.track.recordingTrackId
            if (recordingTrackId != null) {
                recordTrackButton.text = getString(R.string.startRec)
                recordTrackButton.setTextColor(
                    resources.getColor(R.color.buttonTextColor, requireContext().theme)
                )
                locationManager?.stopLocationUpdates()
                lifecycleScope.launch { appViewModel.setTrackRecording(null) }
            } else {
                val trackId = appViewModel.state.value.track.displayedTrackId
                    ?: appViewModel.state.value.track.selectedTrackId
                if (trackId == null) {
                    Toast.makeText(context, getString(R.string.map_toast_track_not_selected), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                recordTrackButton.text = getString(R.string.stopRec)
                recordTrackButton.setTextColor(Color.RED)
                if (currentCpsToDoseCoefficient() <= 0f) {
                    Toast.makeText(context, getString(R.string.map_toast_no_coeff), Toast.LENGTH_LONG).show()
                }
                locationManager?.startLocationUpdates()
                lifecycleScope.launch { appViewModel.setTrackRecording(trackId) }
            }
        }

        currentTrackNameView.setOnClickListener {
            val trackState = appViewModel.state.value.track
            val trackId = trackState.displayedTrackId
            val trackName = trackState.tracks.firstOrNull { it.id == trackId }?.name.orEmpty()
            if (trackId != null && trackName.isNotEmpty()) {
                val context = requireContext()
                val input = EditText(context)
                input.setText(trackName)
                AlertDialog.Builder(context)
                    .setTitle(R.string.map_dialog_edit_track)
                    .setView(input)
                    .setPositiveButton(R.string.action_save) { dialog, _ ->
                        val name = input.text.toString().trim()
                        if (name.isEmpty()) {
                            Toast.makeText(context, getString(R.string.msg_name_empty), Toast.LENGTH_SHORT).show()
                            return@setPositiveButton
                        }
                        lifecycleScope.launch {
                            try {
                                appViewModel.renameTrack(trackId, name)
                                currentTrackNameView.text = getString(R.string.current_track_label, name)
                            } catch (e: Exception) {
                                Log.e("TrackDialog", "Error edit track", e)
                            }
                        }
                        dialog.dismiss()
                    }
                    .setNegativeButton(R.string.action_close) { dialog, _ -> dialog.cancel() }
                    .setNeutralButton(R.string.action_delete) { _, _ ->
                        if (trackId > 1) {
                            lifecycleScope.launch {
                                try {
                                    if (appViewModel.state.value.track.recordingTrackId != null) {
                                        appViewModel.setTrackRecording(null)
                                        locationManager?.stopLocationUpdates()
                                        recordTrackButton.text = getString(R.string.startRec)
                                        recordTrackButton.setTextColor(
                                            resources.getColor(R.color.buttonTextColor, requireContext().theme)
                                        )
                                    }
                                    appViewModel.deleteTrack(trackId)
                                    map?.mapObjects?.clear()
                                    resetMyLocationMarkers()
                                } catch (e: Exception) {
                                    Log.e("TrackDialog", "Error delete track", e)
                                }
                            }
                        }
                    }
                    .show()
            }
        }

        val btnNewTrack: Button = view.findViewById(R.id.buttonNewTrack)
        btnNewTrack.setOnClickListener {
            val context = requireContext()
            val input = EditText(context)
            input.setHint(R.string.map_hint_track_name)
            AlertDialog.Builder(context)
                .setTitle(R.string.map_dialog_new_track)
                .setView(input)
                .setPositiveButton(R.string.action_create) { dialog, _ ->
                    val name = input.text.toString().trim()
                    if (name.isEmpty()) {
                        Toast.makeText(context, getString(R.string.msg_name_empty), Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    map?.mapObjects?.clear()
                    resetMyLocationMarkers()
                    lifecycleScope.launch {
                        try {
                            appViewModel.createTrack(name, currentCpsToDoseCoefficient())
                            currentTrackNameView.text = getString(R.string.current_track_label, name)
                        } catch (e: Exception) {
                            Log.e("TrackDialog", "Error create track", e)
                        }
                    }
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.action_close) { dialog, _ -> dialog.cancel() }
                .show()
        }

        val btnTrackList: Button = view.findViewById(R.id.buttonTracks)
        btnTrackList.setOnClickListener {
            val tracks = appViewModel.state.value.track.tracks
            val sdf = SimpleDateFormat("[dd.MM.yy HH:mm:ss] ", Locale.getDefault())
            val names = tracks.map { sdf.format(Date(it.createdAtEpochSeconds * 1000)) + it.name }.toTypedArray()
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
                    .setTitle(R.string.map_dialog_select_track)
                    .setAdapter(adapter) { _, which ->
                        val selectedTrack = tracks[which]
                        currentTrackNameView.text = getString(R.string.current_track_label, selectedTrack.name)
                        lifecycleScope.launch {
                            if (appViewModel.state.value.track.recordingTrackId != null) {
                                appViewModel.setTrackRecording(null)
                                recordTrackButton.text = getString(R.string.startRec)
                                recordTrackButton.setTextColor(
                                    resources.getColor(R.color.buttonTextColor, requireContext().theme)
                                )
                                locationManager?.stopLocationUpdates()
                            }
                            appViewModel.selectDisplayedTrack(selectedTrack.id)
                        }
                    }
                    .setNegativeButton(R.string.action_close, null)
                    .show()
        }

        val btnAddPoint: ImageButton = view.findViewById(R.id.buttonAddPoint)
        btnAddPoint.setOnClickListener { }

        val btnMapLocate: ImageButton = view.findViewById(R.id.buttonMapLocate)
        btnMapLocate.setOnClickListener {
            try {
                val location = currentLocation
                if (location != null && location.latitude != 0.0 && location.longitude != 0.0) {
                    map?.move(
                        CameraPosition(
                            Point(location.latitude, location.longitude),
                            15.0f, 0.0f, 0.0f
                        )
                    )
                }
            } catch (e: Exception) {
                Toast.makeText(context, getString(R.string.map_toast_gps_write_error, e.message), Toast.LENGTH_SHORT).show()
            }
        }

        createTrackPointPalette()
        val lm = requireContext().getSystemService(Context.LOCATION_SERVICE) as LocationManager
        map = mapViewPlan.mapWindow.map
        map?.set2DMode(true)
        map?.isNightModeEnabled = !ThemePrefs.isDayTheme(requireContext())

        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            Log.d("BluZ-BT", "Provider is disabled.")
            return
        } else {
            Log.d("BluZ-BT", "Provider is enabled.")
        }

        // Создаём locationManager всегда — он нужен и для отображения текущей позиции,
        // и для записи трека. Запуск/остановка обновлений — в onStart/onStop.
        locationManager = ContinuousLocationManager(requireContext()) { location ->
            if (isAdded) {
                activity?.runOnUiThread {
                    currentLocation = location
                    updateMyLocationOnMap(location)
                    val cpsAverage = appViewModel.state.value.measurements.totalAvgCps ?: 0f
                    Log.i(
                        "BluZ-BT",
                        "Lat: ${location.latitude}, Lng: ${location.longitude}, Accuracy: ${location.accuracy}, cps:$cpsAverage, CT:${appViewModel.state.value.track.recordingTrackId}"
                    )
                }
            }
        }
        // Стартуем обновления сразу (onStart мог отработать до создания locationManager)
        locationManager?.startLocationUpdates()

        /* Без разрешения на геолокацию последнюю точку не запрашиваем: на первом запуске это SecurityException */
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) return

        val lstLoc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        if (lstLoc != null) {
            currentLocation = lstLoc
            updateMyLocationOnMap(lstLoc)
        } else {
            getLocationModern()
        }
    }

    /** Конвертирует dp в пиксели через текущую плотность экрана. */
    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun createTrackPointPalette() {
        trackPointColors.forEachIndexed { index, color ->
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawCircle(
                16f,
                16f,
                16f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    style = Paint.Style.FILL
                },
            )
            trackPointImages[index] = ImageProvider.fromBitmap(bitmap)
        }
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawCircle(
            16f,
            16f,
            16f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                style = Paint.Style.FILL
            },
        )
        invalidTrackPointImage = ImageProvider.fromBitmap(bitmap)
    }

    /**
     * Генерирует KML-полигон из 3 точек, описывающий круг точности GPS вокруг центра
     * (lat, lon) с заданным радиусом в метрах.
     *
     * Точки расставлены через 120° (треугольник). Используется при экспорте трека в KML —
     * для каждой точки рисуется такой треугольник, чтобы пользователь видел погрешность.
     *
     * Формула пересчёта метры → градусы: `latOffset = radius·cos(θ) / 111111`,
     * `lonOffset = radius·sin(θ) / (111111·cos(lat))` (поправка на широту).
     */
    private fun rectPolyGen(lat: Double, lon: Double, radius: Double, altit: Double): String {
        val coords = List(3) { i ->
            val angleDeg = 120.0 * i
            val angleRad = toRadians(angleDeg)
            val latOffset = (radius * cos(angleRad)) / 111111.0
            val lonOffset = (radius * sin(angleRad)) / (111111.0 * cos(toRadians(lat)))
            val newLat = lat + latOffset
            val newLon = lon + lonOffset
            String.format(Locale.US, "%.6f,%.6f,%.6f", newLon, newLat, altit)
        }
        return coords.joinToString("\n")
    }

    /**
     * Привязывает [com.yandex.mapkit.map.InputListener] к карте.
     *
     * **onMapTap:** ищет ближайшую точку трека к месту тапа через [ContinuousLocationManager.haversineDistance].
     * Если точка ближе 30 метров — показывает popup `map_hint.xml` с её данными
     * (CPS, скорость, высота, время, accuracy, magnetic).
     *
     * **onMapLongTap:** не используется в текущей версии.
     */
    private fun setupMapClickListener() {
        mapInputListener?.let { map?.removeInputListener(it) }
        mapInputListener = object : InputListener {
            override fun onMapTap(map: com.yandex.mapkit.map.Map, point: Point) {
                hintView.visibility = View.GONE
                hideHintRunnable?.let { hintView.removeCallbacks(it) }
                val clickLat = point.latitude
                val clickLon = point.longitude
                var closestPoint: TrackPoint? = null
                var minDistance = Double.MAX_VALUE

                for (trackPoint in allTrackPoints) {
                    val dLat = Math.toRadians(trackPoint.latitude - clickLat)
                    val dLon = Math.toRadians(trackPoint.longitude - clickLon)
                    val a = sin(dLat / 2) * sin(dLat / 2) +
                            cos(Math.toRadians(clickLat)) * cos(Math.toRadians(trackPoint.latitude)) *
                            sin(dLon / 2) * sin(dLon / 2)
                    val distance = 6371000.0 * 2 * atan2(sqrt(a), sqrt(1 - a))
                    if (distance < minDistance && distance <= 50.0) {
                        minDistance = distance
                        closestPoint = trackPoint
                    }
                }

                if (closestPoint != null) {
                    val timeStr = SimpleDateFormat("HH:mm:ss\ndd.MM.yyyy", Locale.getDefault())
                        .format(Date(closestPoint.timestampEpochSeconds * 1000))
                    val doseCoefficient = cps2urh?.takeIf { it > 0f } ?: currentCpsToDoseCoefficient()
                    val cpsStr: String = if (closestPoint.cps < 0) {
                        "CPS: N/A\n"
                    } else {
                        val dose = DoseRateCalculator.cpsToMicroRoentgenPerHour(closestPoint.cps, doseCoefficient)
                        if (appViewModel.state.value.appSettings.doseUnitMode == DoseUnitMode.MICRO_SIEVERT) {
                            "CPS: ${"%.2f / %.3f".format(closestPoint.cps, dose * 0.01f)}uSv/h\n"
                        } else {
                            "CPS: ${"%.2f / %.2f".format(closestPoint.cps, dose)}uR/h\n"
                        }
                    }
                    hintView.text = buildString {
                        append(cpsStr)
                        append("Speed: ${"%.1f".format(closestPoint.speedMetersPerSecond * 3.6)} km/h\n")
                        append("Altitude: ${"%.1f".format(closestPoint.altitudeMeters)} m\n")
                        append("Magnitude: ${"%.1f".format(closestPoint.magneticFieldMicrotesla)} uT\n")
                        append("Accuracy: ${"%.1f".format(closestPoint.accuracyMeters)} m\n")
                        append("Time: $timeStr")
                    }


                    hintView.post {
                        val params = hintView.layoutParams as ViewGroup.MarginLayoutParams
                        params.setMargins(10, 50, 0, 0)
                        hintView.layoutParams = params
                        hintView.visibility = View.VISIBLE
                        val newRunnable = Runnable {
                            if (hintView.isVisible) {
                                hintView.visibility = View.GONE
                            }
                        }
                        hideHintRunnable = newRunnable
                        hintView.postDelayed(newRunnable, 10_000)
                    }
                }
            }

            override fun onMapLongTap(map: com.yandex.mapkit.map.Map, point: Point) {
                hintView.visibility = View.GONE
            }
        }
        map?.addInputListener(mapInputListener!!)
    }

    /**
     * Перерисовывает все точки выбранного трека на карте.
     *
    *  1. Загрузка точек через [AppViewModel.selectDisplayedTrack]
    *  2. Расчёт диапазона CPS из точек для нормализации цветов
    *  3. Для каждой — выбор иконки из локальной палитры по CPS
     *  4. `map.mapObjects.addPlacemark` с этой иконкой
     *  5. Расчёт bounding box → `map.move(CameraPosition)` с зумом через [ContinuousLocationManager.calculateZoomLevel]
     *
     * @param trackIdPriv ID трека для отрисовки.
     */
    private fun redrawtMap(trackIdPriv: Long) {
        lifecycleScope.launch {
            cps2urh = getTrackDoseCoefficient(trackIdPriv)
            val trackPoints = appViewModel.state.value.track.displayedPoints
            allTrackPoints = trackPoints
            if (trackPoints.isEmpty()) return@launch
            val positiveCps = trackPoints.map { it.cps }.filter { it > 0f }
            val mn = positiveCps.minOrNull() ?: 0f
            val mx = positiveCps.maxOrNull() ?: 0f
            val dlt = mx - mn
            var kfc = 1.0
            if (dlt > 0) {
                kfc = 31.0 / dlt.toDouble()
            }
            var minLat = Double.MAX_VALUE
            var maxLat = -Double.MAX_VALUE
            var minLon = Double.MAX_VALUE
            var maxLon = -Double.MAX_VALUE

            for (detLoc in trackPoints) {
                if (detLoc.latitude != 0.0 && detLoc.longitude != 0.0) {
                    val colorIndex = (kfc * (detLoc.cps - mn)).toInt().coerceIn(0, 31)
                    val icon = if (detLoc.cps > 0) trackPointImages[colorIndex] else invalidTrackPointImage
                    map?.mapObjects?.addPlacemark()?.apply {
                        geometry = Point(detLoc.latitude, detLoc.longitude)
                        icon?.let(::setIcon)
                    }
                    minLat = minOf(minLat, detLoc.latitude)
                    maxLat = maxOf(maxLat, detLoc.latitude)
                    minLon = minOf(minLon, detLoc.longitude)
                    maxLon = maxOf(maxLon, detLoc.longitude)
                }
            }

            if (minLat == Double.MAX_VALUE) return@launch

            if (minLat == maxLat && minLon == maxLon) {
                map?.move(
                    CameraPosition(Point(minLat, minLon), 15f, 0f, 0f),
                    Animation(Animation.Type.SMOOTH, 1f),
                    null
                )
            } else {
                val southWest = Point(minLat, minLon)
                val northEast = Point(maxLat, maxLon)
                val latDiff = abs(northEast.latitude - southWest.latitude)
                val lonDiff = abs(northEast.longitude - southWest.longitude)
                val centerLat = (southWest.latitude + northEast.latitude) / 2
                val zoom = locationManager?.calculateZoomLevel(mapViewPlan, latDiff, lonDiff, centerLat) ?: 10f
                val center = Point(centerLat, (southWest.longitude + northEast.longitude) / 2)
                map?.move(
                    CameraPosition(center, zoom, 0f, 0f),
                    Animation(Animation.Type.SMOOTH, 0f),
                    null
                )
            }
            setupMapClickListener()
        }
    }

    private fun getTrackDoseCoefficient(trackId: Long): Float =
        appViewModel.state.value.track.tracks
            .firstOrNull { it.id == trackId }
            ?.cpsToMicroRoentgenPerHour
            ?.takeIf { it > 0f }
            ?: currentCpsToDoseCoefficient()

    private fun addLiveTrackPoint(point: TrackPoint, state: AppUiState) {
        if (point.latitude == 0.0 || point.longitude == 0.0) return
        val config = state.hardwareConfig.draft ?: state.hardwareConfig.activeConfig?.values
        val dose = DoseRateCalculator.cpsToMicroRoentgenPerHour(
            point.cps,
            config?.cpsToMicroRoentgenPerHour ?: currentCpsToDoseCoefficient(),
        )
        val colorIndex = when {
            config == null || dose < config.level1 -> 0
            dose < config.level2 -> 15
            dose < config.level3 -> 20
            else -> 31
        }
        trackPointImages[colorIndex]?.let { icon ->
            map?.mapObjects?.addPlacemark(Point(point.latitude, point.longitude), icon)
        }
    }

    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION])
    /**
     * Получает локацию через `FusedLocationProviderClient.lastLocation`. Если результат
     * старше 5 минут — fallback на [requestFreshLocationModern] (свежий fix с таймаутом 10 сек).
     *
     * Используется при первой инициализации карты.
     */
    private fun getLocationModern() {
        val fusedClient = LocationServices.getFusedLocationProviderClient(requireActivity())
        fusedClient.lastLocation.addOnSuccessListener { location ->
            if (location != null && location.time > System.currentTimeMillis() - 5 * 60 * 1000) {
                currentLocation = location
                updateMyLocationOnMap(location)
            } else {
                requestFreshLocationModern(fusedClient)
            }
        }
    }

    /** Рисует bitmap красного креста для маркера текущего местоположения. */
    /**
     * Рисует Bitmap 40×40 px с красным крестом (вертикальная + горизонтальная линии,
     * толщина 2 px, antialiased) и оборачивает в [com.yandex.runtime.image.ImageProvider]
     * через `ImageProvider.fromBitmap`.
     *
     * Lazy-initialized — создаётся при первом обращении к [myLocationCrossImage].
     */
    private fun createMyLocationCrossImage(): ImageProvider {
        val size = 40
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply {
            color = Color.RED
            strokeWidth = 2f
            isAntiAlias = true
        }
        val c = size / 2f
        canvas.drawLine(c, 0f, c, size.toFloat(), paint)
        canvas.drawLine(0f, c, size.toFloat(), c, paint)
        return ImageProvider.fromBitmap(bmp)
    }

    /** Обновляет маркер текущего местоположения на карте. Безопасно вызывать многократно. */
    /**
     * Создаёт или обновляет маркер «моё место» (красный крест + круг точности) на карте.
     *
     * **Защита от уничтоженных объектов** — если `myLocationCross.isValid == false`
     * (после `mapObjects.clear()`), обнуляет ссылку и пересоздаёт. Без этой проверки
     * `cross.geometry = point` падал бы с native crash `weak_ptr expired`.
     *
     * Круг точности рисуется только если `location.hasAccuracy() && accuracy > 0f` —
     * `CircleMapObject` с `fillColor = 0x40808080` (серый 25% alpha), без обводки.
     */
    private fun updateMyLocationOnMap(location: Location) {
        val map = this.map ?: return
        val point = Point(location.latitude, location.longitude)

        // Если предыдущий маркер был уничтожен через mapObjects.clear() — нативный
        // weak_ptr истёк, isValid вернёт false. Обнуляем ссылку и пересоздадим заново.
        if (myLocationCross?.isValid == false) myLocationCross = null
        if (myLocationAccuracy?.isValid == false) myLocationAccuracy = null

        val cross = myLocationCross
        if (cross == null) {
            myLocationCross = map.mapObjects.addPlacemark(point, myLocationCrossImage)
        } else {
            cross.geometry = point
        }

        if (location.hasAccuracy() && location.accuracy > 0f) {
            val circle = Circle(point, location.accuracy)
            val acc = myLocationAccuracy
            if (acc == null) {
                myLocationAccuracy = map.mapObjects.addCircle(circle).apply {
                    strokeColor = Color.TRANSPARENT
                    strokeWidth = 0f
                    fillColor = 0x40808080.toInt()  // серый 25% alpha
                }
            } else {
                acc.geometry = circle
            }
        }
    }

    /** Сбрасывает ссылки на маркер местоположения. Вызывать после mapObjects.clear(). */
    /**
     * Обнуляет ссылки на [myLocationCross] и [myLocationAccuracy]. Вызывать ОБЯЗАТЕЛЬНО
     * после `mapObjects.clear()` (которое уничтожает все MapObject) — иначе
     * следующий [updateMyLocationOnMap] упадёт с native crash.
     *
     * Вызывается в трёх местах: при создании, удалении и выборе трека.
     */
    private fun resetMyLocationMarkers() {
        myLocationCross = null
        myLocationAccuracy = null
    }

    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION])
    /**
     * Запрашивает свежий fix через `requestLocationUpdates` с `PRIORITY_HIGH_ACCURACY`
     * и `maxUpdates=1`. Получив первое значение — снимает listener и обновляет
    * `currentLocation` + маркер на карте.
     */
    private fun requestFreshLocationModern(client: FusedLocationProviderClient) {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 0)
            .setMinUpdateIntervalMillis(0)
            .setMaxUpdateDelayMillis(0)
            .setMaxUpdates(1)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation
                if (loc != null) {
                    currentLocation = loc
                    updateMyLocationOnMap(loc)
                }
                client.removeLocationUpdates(this)
            }
        }
        client.requestLocationUpdates(request, callback, null)
    }
}
