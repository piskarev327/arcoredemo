package com.example.arcoredemo

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.ar.core.*
import com.google.ar.core.exceptions.*
import com.google.ar.sceneform.AnchorNode
import com.google.ar.sceneform.assets.RenderableSource
import com.google.ar.sceneform.rendering.ModelRenderable
import com.google.ar.sceneform.ux.ArFragment
import com.google.ar.sceneform.ux.TransformableNode
import kotlin.math.*

class AutoARWithQRScanActivity : AppCompatActivity() {

    private lateinit var arFragment: ArFragment
    private var model: ModelRenderable? = null
    private var currentModelGroup: ModelGroup? = null
    private var currentModelIndex = 0
    private var anchorNode: AnchorNode? = null

    // UI элементы
    private lateinit var btnLeft: ImageView
    private lateinit var btnRight: ImageView
    private lateinit var btnAgain: ImageView

    // ARCore
    private var arSession: Session? = null
    private var qrDetected = false
    private var modelPlaced = false
    private var isScanning = false

    // Для автоматического размещения
    private val placementHandler = Handler(Looper.getMainLooper())
    private var placementRunnable: Runnable? = null
    private var planeDetectionHandler = Handler(Looper.getMainLooper())
    private var planeDetectionRunnable: Runnable? = null

    companion object {
        private const val TAG = "AutoARWithQRScan"
        private const val PLANE_DETECTION_TIMEOUT = 15000L
    }

    private val cameraPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            setupARScene()
        } else {
            Toast.makeText(this, "Требуется разрешение камеры", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    // Лаунчер для сканирования QR-кода
    private val qrScanLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        when (result.resultCode) {
            RESULT_OK -> {
                val data = result.data
                val scanResult = data?.getStringExtra("SCAN_RESULT") ?: ""
                if (scanResult.isNotEmpty()) {
                    Log.d(TAG, "QR-код отсканирован: $scanResult")
                    handleQRCodeDetected(scanResult)
                } else {
                    Toast.makeText(this, "QR-код не распознан", Toast.LENGTH_SHORT).show()
                    isScanning = true
                }
            }
            else -> {
                Toast.makeText(this, "Сканирование отменено", Toast.LENGTH_SHORT).show()
                isScanning = true
            }
        }
    }

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ar_over_qr)

        // Инициализируем UI элементы
        btnLeft = findViewById(R.id.btnLeft)
        btnRight = findViewById(R.id.btnRight)
        btnAgain = findViewById(R.id.btnAgain)

        setupNavigationButtons()

        // Запрашиваем разрешение камеры
        cameraPermissionRequest.launch(Manifest.permission.CAMERA)
    }

    private fun muteAppSound() {
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка отключения звука: ${e.message}")
        }
    }

    private fun setupNavigationButtons() {
        btnAgain.setOnClickListener {
            resetARView()
        }

        btnLeft.setOnClickListener {
            showPreviousModel()
        }

        btnRight.setOnClickListener {
            showNextModel()
        }

        updateNavigationButtons()
    }

    private fun setupARScene() {
        if (!checkARSupport()) {
            return
        }

        arFragment = supportFragmentManager.findFragmentById(R.id.arFragment) as? ArFragment
            ?: run {
                Toast.makeText(this, "ARFragment не найден", Toast.LENGTH_LONG).show()
                return
            }

        setupARSession()

        arFragment.planeDiscoveryController.show()
        arFragment.planeDiscoveryController.setInstructionView(null)

        // Запускаем сканирование QR-кода
        startQRCodeScanning()

        updateNavigationButtons()

        Toast.makeText(this, "Нажмите кнопку сканирования для чтения QR-кода", Toast.LENGTH_LONG).show()
    }

    private fun setupARSession() {
        try {
            arSession = Session(this)
            val config = Config(arSession)
            config.focusMode = Config.FocusMode.AUTO
            config.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
            config.lightEstimationMode = Config.LightEstimationMode.ENVIRONMENTAL_HDR
            arSession!!.configure(config)

            arFragment.arSceneView.setupSession(arSession!!)

            Log.d(TAG, "AR сессия успешно настроена")

        } catch (e: UnavailableArcoreNotInstalledException) {
            Log.e(TAG, "ARCore не установлен", e)
            Toast.makeText(this, "ARCore не установлен", Toast.LENGTH_LONG).show()
            finish()
        } catch (e: UnavailableUserDeclinedInstallationException) {
            Log.e(TAG, "Установка ARCore отклонена", e)
            Toast.makeText(this, "ARCore требуется для работы приложения", Toast.LENGTH_LONG).show()
            finish()
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка настройки AR сессии: ${e.message}", e)
            Toast.makeText(this, "Ошибка AR: ${e.message}", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun startQRCodeScanning() {
        isScanning = true
        // Показываем инструкцию для пользователя
        Toast.makeText(this, "Нажмите кнопку сканирования для чтения QR-кода", Toast.LENGTH_LONG).show()
    }

    private fun scanQRCode() {
        muteAppSound()
        try {
            val intent = Intent(this, VerticalCaptureActivity::class.java)
            qrScanLauncher.launch(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка запуска сканера QR: ${e.message}")
            Toast.makeText(this, "Ошибка запуска сканера", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleQRCodeDetected(qrContent: String) {
        Log.d(TAG, "QR-код обнаружен: $qrContent")

        runOnUiThread {
            currentModelGroup = getModelGroupByQRCode(qrContent)
            currentModelIndex = 0

            if (currentModelGroup != null) {
                qrDetected = true
                isScanning = false

                Toast.makeText(this, "QR-код обнаружен: ${currentModelGroup?.name}", Toast.LENGTH_SHORT).show()
                loadCurrentModel()
            } else {
                Toast.makeText(this, "Неизвестный QR-код: $qrContent", Toast.LENGTH_SHORT).show()
                // Продолжаем сканирование
                isScanning = true
            }
        }
    }

    private fun getModelGroupByQRCode(qrCodeName: String): ModelGroup? {
        return when (qrCodeName) {
            "fort_soletsky" -> ModelGroup("Солецкий форт", listOf(
                "fort_soletsky.glb",
                "sword_silver_soletsky.glb",
                "sabre_broken_silver_soletsky.glb"
            ))
            "valdai_group" -> ModelGroup("Валдай", listOf(
                "mantle_ermine_valdai.glb",
                "korona_valday.glb"
            ))
            "novgorod_group" -> ModelGroup("Великий Новгород", listOf(
                "throne_velicy_novgorod.glb",
                "ryba_novgorodska_region.glb"
            ))
            "animals_group" -> ModelGroup("Животные", listOf(
                "bear_gray.glb",
                "bear_black.glb",
                "bear_bronze.glb",
                "stork_batetsky.glb",
                "los_parfino.glb",
                "rys_soletskiy_district.glb"
            ))
            "nature_group" -> ModelGroup("Природа", listOf(
                "water_drop_gray.glb",
                "water_drop_blue.glb",
                "fir.glb",
                "pine_coniferous.glb"
            ))
            "architecture_group" -> ModelGroup("Архитектура", listOf(
                "temple_lyubytino.glb",
                "kupol_moshenskoe.glb",
                "fortress_marevsky.glb",
                "old_russa_stove.glb"
            ))
            else -> {
                val singleModel = when (qrCodeName) {
                    "ogon_poddorsky" -> "ogon_poddorsky.glb"
                    "yellow_the_road_shimsk" -> "yellow_the_road_shimsk.glb"
                    "parfino_diamond_belt" -> "parfino_diamond_belt.glb"
                    "rul_barky_borovichi" -> "rul_barky_borovichi.glb"
                    "lady_parfino" -> "lady_parfino.glb"
                    "war_volot" -> "war_volot.glb"
                    "kolos_demyansk_moshenskoye_batetsky" -> "kolos_demyansk_moshenskoye_batetsky.glb"
                    "len_volot" -> "len_volot.glb"
                    "zolotoy_bars_holmsky" -> "zolotoy_bars_holmsky.glb"
                    "lace_sacrum" -> "lace_sacrum.glb"
                    "kolokol_crestsy" -> "kolokol_crestsy.glb"
                    "horseshoe_golden_sacrum" -> "horseshoe_golden_sacrum.glb"
                    "malaya_vishera_railway" -> "malaya_vishera_railway.glb"
                    "sword" -> "sword.glb"
                    "solnise_batetsky" -> "solnise_batetsky.glb"
                    "map_star_small_vishera" -> "map_star_small_vishera.glb"
                    "match_chudovo" -> "match_chudovo.glb"
                    else -> null
                }
                singleModel?.let {
                    ModelGroup("Одиночная модель", listOf(it))
                }
            }
        }
    }

    private fun loadCurrentModel() {
        val currentModel = currentModelGroup?.models?.getOrNull(currentModelIndex)
        if (currentModel == null) {
            Toast.makeText(this, "Ошибка загрузки модели", Toast.LENGTH_SHORT).show()
            return
        }

        Log.d(TAG, "Загрузка модели: $currentModel")

        try {
            ModelRenderable.builder()
                .setSource(this, RenderableSource.builder()
                    .setSource(this, Uri.parse("file:///android_asset/$currentModel"), RenderableSource.SourceType.GLB)
                    .setScale(0.1f)
                    .setRecenterMode(RenderableSource.RecenterMode.ROOT)
                    .build())
                .setRegistryId(currentModel)
                .build()
                .thenAccept { renderable ->
                    model = renderable
                    Log.d(TAG, "Модель успешно загружена: $currentModel")

                    runOnUiThread {
                        Toast.makeText(this, "Модель загружена. Ищу плоскость для автоматического размещения...", Toast.LENGTH_LONG).show()
                    }

                    // Запускаем автоматическое размещение
                    startAutoPlacementOnPlane()
                }
                .exceptionally { throwable ->
                    Log.e(TAG, "Ошибка загрузки модели: ${throwable.message}", throwable)
                    runOnUiThread {
                        Toast.makeText(this, "Ошибка загрузки модели: ${throwable.message}", Toast.LENGTH_LONG).show()
                    }
                    null
                }
        } catch (e: Exception) {
            Log.e(TAG, "Исключение при загрузке модели: ${e.message}", e)
            runOnUiThread {
                Toast.makeText(this, "Исключение при загрузке: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startAutoPlacementOnPlane() {
        placementRunnable?.let { placementHandler.removeCallbacks(it) }
        planeDetectionRunnable?.let { planeDetectionHandler.removeCallbacks(it) }

        // Таймаут для поиска плоскости
        planeDetectionRunnable = Runnable {
            if (!modelPlaced) {
                Log.w(TAG, "Таймаут поиска плоскости. Пробуем альтернативное размещение.")
                placeModelInFrontOfCamera()
            }
        }
        planeDetectionHandler.postDelayed(planeDetectionRunnable!!, PLANE_DETECTION_TIMEOUT)

        // Запускаем поиск плоскости
        placementRunnable = object : Runnable {
            override fun run() {
                if (model != null && qrDetected && !modelPlaced) {
                    findAndPlaceOnBestPlane()
                    placementHandler.postDelayed(this, 500)
                }
            }
        }
        placementHandler.post(placementRunnable!!)
    }

    private fun findAndPlaceOnBestPlane() {
        if (model == null || modelPlaced) return

        try {
            val frame = arSession?.update() ?: return
            val camera = frame.camera

            if (camera.trackingState != TrackingState.TRACKING) return

            val planes = frame.getUpdatedTrackables(Plane::class.java)

            var bestPlane: Plane? = null
            var bestScore = -1f

            for (plane in planes) {
                if (plane.trackingState == TrackingState.TRACKING &&
                    plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING) {

                    val score = calculatePlaneScore(plane, camera)
                    if (score > bestScore) {
                        bestScore = score
                        bestPlane = plane
                    }
                }
            }

            bestPlane?.let { plane ->
                if (bestScore > 0.5f) {
                    Log.d(TAG, "Найдена подходящая плоскость с score: $bestScore")
                    placeOnPlane(plane, camera)
                    modelPlaced = true

                    placementRunnable?.let { placementHandler.removeCallbacks(it) }
                    planeDetectionRunnable?.let { planeDetectionHandler.removeCallbacks(it) }

                    runOnUiThread {
                        Toast.makeText(this, "3D модель автоматически размещена!", Toast.LENGTH_SHORT).show()
                        updateNavigationButtons()
                    }
                }
            }

        } catch (e: Exception) {
            Log.e(TAG, "Ошибка поиска плоскости: ${e.message}", e)
        }
    }

    private fun calculatePlaneScore(plane: Plane, camera: Camera): Float {
        var score = 0f

        // Размер плоскости
        val area = plane.extentX * plane.extentZ
        score += area * 2f

        // Расстояние до камеры
        val distance = calculateDistance(plane.centerPose, camera.pose)
        if (distance in 0.5f..3.0f) {
            score += 1.0f
        } else if (distance < 0.5f) {
            score -= 2.0f
        }

        // Угол между камерой и плоскостью
        val angle = calculateAngleToPlane(plane, camera)
        if (angle < 45.0) {
            score += 1.0f
        }

        return score
    }

    private fun calculateDistance(planePose: Pose, cameraPose: Pose): Float {
        val planePosition = planePose.translation
        val cameraPosition = cameraPose.translation

        val dx = planePosition[0] - cameraPosition[0]
        val dy = planePosition[1] - cameraPosition[1]
        val dz = planePosition[2] - cameraPosition[2]

        return sqrt((dx * dx + dy * dy + dz * dz).toDouble()).toFloat()
    }

    private fun calculateAngleToPlane(plane: Plane, camera: Camera): Double {
        val cameraForward = floatArrayOf(0f, 0f, -1f, 0f)
        val cameraPose = camera.pose
        val worldForward = cameraPose.rotateVector(cameraForward)

        val planeNormal = floatArrayOf(0f, 1f, 0f)

        val dot = worldForward[0] * planeNormal[0] + worldForward[1] * planeNormal[1] + worldForward[2] * planeNormal[2]
        val angle = Math.toDegrees(acos(dot.toDouble()))

        return abs(angle)
    }

    private fun placeOnPlane(plane: Plane, camera: Camera) {
        try {
            val planePose = plane.centerPose
            val cameraPose = camera.pose

            val placementPose = calculateOptimalPlacementPose(planePose, cameraPose)
            val anchor = arSession!!.createAnchor(placementPose)
            placeModelAtAnchor(anchor)

            Log.d(TAG, "Модель размещена на плоскости")

        } catch (e: Exception) {
            Log.e(TAG, "Ошибка размещения на плоскости: ${e.message}", e)
            placeModelInFrontOfCamera()
        }
    }

    private fun calculateOptimalPlacementPose(planePose: Pose, cameraPose: Pose): Pose {
        val planePosition = planePose.translation
        val cameraPosition = cameraPose.translation

        val directionX = cameraPosition[0] - planePosition[0]
        val directionZ = cameraPosition[2] - planePosition[2]
        val distance = sqrt((directionX * directionX + directionZ * directionZ).toDouble()).toFloat()

        val moveTowardsCamera = 0.3f
        val factor = min(moveTowardsCamera / distance, 0.8f)

        val newX = planePosition[0] + directionX * factor
        val newZ = planePosition[2] + directionZ * factor

        val newTranslation = floatArrayOf(newX, planePosition[1], newZ)
        val lookRotation = calculateLookAtRotation(newTranslation, cameraPosition)

        return Pose(newTranslation, lookRotation)
    }

    private fun calculateLookAtRotation(position: FloatArray, target: FloatArray): FloatArray {
        val direction = floatArrayOf(
            target[0] - position[0],
            target[1] - position[1],
            target[2] - position[2]
        )

        val length = sqrt((direction[0] * direction[0] + direction[1] * direction[1] + direction[2] * direction[2]).toDouble()).toFloat()
        direction[0] /= length
        direction[1] /= length
        direction[2] /= length

        val forward = floatArrayOf(0f, 0f, 1f)
        val dot = forward[0] * direction[0] + forward[2] * direction[2]
        var angle = acos(dot.toDouble()).toFloat()

        val cross = forward[0] * direction[2] - forward[2] * direction[0]
        if (cross < 0) angle = -angle

        return floatArrayOf(0f, sin(angle / 2), 0f, cos(angle / 2))
    }

    private fun placeModelInFrontOfCamera() {
        try {
            val frame = arSession?.update() ?: return
            val camera = frame.camera

            if (camera.trackingState != TrackingState.TRACKING) return

            val distance = 1.5f
            val translation = floatArrayOf(0f, -0.5f, -distance)
            val modelPose = Pose(translation, floatArrayOf(0f, 0f, 0f, 1f))
            val worldPose = camera.pose.compose(modelPose)

            val anchor = arSession!!.createAnchor(worldPose)
            placeModelAtAnchor(anchor)

            modelPlaced = true

            runOnUiThread {
                Toast.makeText(this, "Модель размещена перед камерой", Toast.LENGTH_SHORT).show()
                updateNavigationButtons()
            }

        } catch (e: Exception) {
            Log.e(TAG, "Ошибка альтернативного размещения: ${e.message}", e)
        }
    }

    private fun placeModelAtAnchor(anchor: Anchor) {
        model?.let { renderable ->
            anchorNode?.setParent(null)

            anchorNode = AnchorNode(anchor).apply {
                setParent(arFragment.arSceneView.scene)
            }

            TransformableNode(arFragment.transformationSystem).apply {
                this.renderable = renderable
                setParent(anchorNode)
                select()
            }
        }
    }

    private fun showPreviousModel() {
        currentModelGroup?.let { group ->
            if (group.models.size > 1) {
                currentModelIndex = (currentModelIndex - 1 + group.models.size) % group.models.size
                reloadModel()
            }
        }
    }

    private fun showNextModel() {
        currentModelGroup?.let { group ->
            if (group.models.size > 1) {
                currentModelIndex = (currentModelIndex + 1) % group.models.size
                reloadModel()
            }
        }
    }

    private fun reloadModel() {
        resetModel()
        modelPlaced = false
        loadCurrentModel()
        Toast.makeText(this, "Модель ${currentModelIndex + 1}/${currentModelGroup?.models?.size}", Toast.LENGTH_SHORT).show()
    }

    private fun updateNavigationButtons() {
        runOnUiThread {
            if (currentModelGroup != null && qrDetected && modelPlaced) {
                if (currentModelGroup!!.models.size > 1) {
                    btnLeft.visibility = ImageView.VISIBLE
                    btnRight.visibility = ImageView.VISIBLE
                    btnAgain.visibility = ImageView.VISIBLE
                } else {
                    btnLeft.visibility = ImageView.GONE
                    btnRight.visibility = ImageView.GONE
                    btnAgain.visibility = ImageView.VISIBLE
                }
            } else {
                // Показываем только кнопку сканирования, если модель еще не загружена
                btnLeft.visibility = ImageView.GONE
                btnRight.visibility = ImageView.GONE
                btnAgain.visibility = ImageView.VISIBLE

                // Меняем функционал кнопки btnAgain на сканирование QR
                btnAgain.setOnClickListener {
                    if (!qrDetected) {
                        scanQRCode()
                    } else {
                        resetARView()
                    }
                }

                // Меняем иконку кнопки на сканирование
                btnAgain.setImageResource(android.R.drawable.ic_menu_camera)
            }
        }
    }

    private fun resetARView() {
        resetModel()
        currentModelGroup = null
        currentModelIndex = 0
        model = null
        qrDetected = false
        modelPlaced = false
        isScanning = true

        placementRunnable?.let { placementHandler.removeCallbacks(it) }
        planeDetectionRunnable?.let { planeDetectionHandler.removeCallbacks(it) }

        // Перезапускаем сканирование
        startQRCodeScanning()

        updateNavigationButtons()
        Toast.makeText(this, "Готов к сканированию QR-кода", Toast.LENGTH_SHORT).show()
    }

    private fun resetModel() {
        anchorNode?.let {
            it.setParent(null)
            anchorNode = null
        }
    }

    private fun checkARSupport(): Boolean {
        return try {
            when (ArCoreApk.getInstance().checkAvailability(this)) {
                ArCoreApk.Availability.SUPPORTED_INSTALLED -> true
                ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD,
                ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> {
                    try {
                        when (ArCoreApk.getInstance().requestInstall(this, true)) {
                            ArCoreApk.InstallStatus.INSTALLED -> true
                            ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                                Toast.makeText(this, "Установка ARCore запрошена", Toast.LENGTH_LONG).show()
                                false
                            }
                            else -> {
                                Toast.makeText(this, "ARCore не установлен", Toast.LENGTH_LONG).show()
                                false
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Ошибка установки ARCore: ${e.message}", e)
                        Toast.makeText(this, "Ошибка установки ARCore", Toast.LENGTH_LONG).show()
                        false
                    }
                }
                else -> {
                    Toast.makeText(this, "AR не поддерживается на этом устройстве", Toast.LENGTH_LONG).show()
                    finish()
                    false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка проверки поддержки AR: ${e.message}", e)
            Toast.makeText(this, "Ошибка проверки AR", Toast.LENGTH_LONG).show()
            false
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            arSession?.resume()
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка возобновления AR сессии: ${e.message}", e)
        }
    }

    override fun onPause() {
        super.onPause()
        isScanning = false
        placementRunnable?.let { placementHandler.removeCallbacks(it) }
        planeDetectionRunnable?.let { planeDetectionHandler.removeCallbacks(it) }
        arSession?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        isScanning = false
        placementRunnable?.let { placementHandler.removeCallbacks(it) }
        planeDetectionRunnable?.let { planeDetectionHandler.removeCallbacks(it) }
        arSession?.close()
    }

    override fun onBackPressed() {
        finish()
    }
}