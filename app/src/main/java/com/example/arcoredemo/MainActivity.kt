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
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Plane
import com.google.ar.core.TrackingState
import com.google.ar.sceneform.AnchorNode
import com.google.ar.sceneform.assets.RenderableSource
import com.google.ar.sceneform.rendering.ModelRenderable
import com.google.ar.sceneform.ux.ArFragment
import com.google.ar.sceneform.ux.TransformableNode
import com.google.gson.Gson

class MainActivity : AppCompatActivity() {
    private lateinit var arFragment: ArFragment
    private var model: ModelRenderable? = null
    private var placeholderModel: ModelRenderable? = null
    private var modelPlaced = false
    private var currentModelGroup: ModelGroup? = null
    private var currentModelIndex = 0
    private var anchorNode: AnchorNode? = null
    private var placeholderAnchorNode: AnchorNode? = null
    private var currentAnchor: Anchor? = null
    private var modelNode: TransformableNode? = null
    private var placeholderModelNode: TransformableNode? = null

    // UI элементы для навигации
    private lateinit var btnLeft: ImageButton
    private lateinit var btnRight: ImageButton
    private lateinit var btnAgain: ImageButton
    private lateinit var btnViewer: ImageButton
    private lateinit var btnBackToMenu: ImageButton
    private lateinit var handInstructionLayout: LinearLayout
    private lateinit var tvInstructionText: TextView
    private lateinit var modelInfoText: TextView
    private lateinit var topBlackLayout: LinearLayout
    private lateinit var bottomBlackLayout: LinearLayout

    // Лаунчер для сканирования QR
    private lateinit var qrScanLauncher: ActivityResultLauncher<Intent>

    // Флаг для отслеживания инициализации AR
    private var arInitialized = false
    private var isInARMode = false

    // Флаг первого запуска приложения
    private var isFirstLaunch = true

    // Для отслеживания плоскости
    private var planeDetected = false
    private var handVisible = true

    // Обработчик для управления временем показа модели загрузки
    private val handler = Handler(Looper.getMainLooper())

    // Для анимации вращения
    private var rotationRunnable: Runnable? = null
    private var isRotating = false
    private val ROTATION_SPEED = 2.0f

    // Флаги загрузки модели
    private var isLoadingModel = false
    private var placeholderMinTimeElapsed = false
    private var mainModelLoaded = false
    private var placeholderStartTime: Long = 0
    private val PLACEHOLDER_MIN_TIME = 2000L // Минимум 2 секунды

    // Флаг для отслеживания размещения модели
    private var hasUserPlacedModel = false

    // Флаг для автоматического запуска сканера
    private var autoStartScanner = false

    // Таймер для поиска плоскости
    private var planeDetectionTimer: Runnable? = null
    private val PLANE_DETECTION_TIMEOUT = 20000L // 20 секунд
    private var planeDetectionStarted = false

    // Флаг для предотвращения множественного перезапуска
    private var isRestarting = false

    companion object {
        private const val TAG = "MainActivity"
        private const val PREFS_NAME = "app_prefs"
        private const val PREF_FIRST_LAUNCH = "first_launch"
        private const val PREF_INSTRUCTION_SHOWN = "instruction_shown"

        private const val MIN_SCALE = 0.5f
        private const val MAX_SCALE = 5.0f

        // Масштаб
        private const val MODEL_LOAD_SCALE = 0.015f
        private const val MODEL_DISPLAY_SCALE = 0.15f
        private const val PLACEHOLDER_SCALE = 0.6f

        const val REQUEST_CODE_SCAN_QR = 1001
        const val REQUEST_CODE_AR_VIEW = 1002
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "onCreate: Приложение создается. isRestarting: $isRestarting")

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        isFirstLaunch = prefs.getBoolean(PREF_FIRST_LAUNCH, true)

        isRestarting = false

        // Проверяем нужно ли автоматически запустить сканер
        autoStartScanner = intent.getBooleanExtra("AUTO_START_SCANNER", false)
        if (autoStartScanner) {
            Log.d(TAG, "Автоматический запуск сканера запрошен")
        }

        // Проверяем передан ли QR-код для автоматической обработки
        val qrCodeFromIntent = intent.getStringExtra("QR_CODE_RESULT")
        if (!qrCodeFromIntent.isNullOrEmpty()) {
            Log.d(TAG, "Получен QR-код из intent: $qrCodeFromIntent")
            handleQRCodeResult(qrCodeFromIntent)
            return
        }

        setContentView(R.layout.activity_main_menu)

        qrScanLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            when (result.resultCode) {
                RESULT_OK -> {
                    val data = result.data
                    val scanResult = data?.getStringExtra("SCAN_RESULT") ?: ""
                    if (scanResult.isNotEmpty()) {
                        Log.d(TAG, "Получен QR-код из сканера: $scanResult")
                        if (isInARMode) {
                            handleNewQRCodeInAR(scanResult)
                        } else {
                            handleQRCodeResult(scanResult)
                        }
                    } else {
                        // Пустой результат, возвращаемся в главное меню
                        if (!isInARMode) {
                            setContentView(R.layout.activity_main_menu)
                            initializeMainMenuButtons()
                        }
                    }
                }
                else -> {
                    // Сканирование отменено
                    Log.d(TAG, "Сканирование отменено пользователем")
                    if (!isInARMode) {
                        // Возвращаемся в главное меню
                        setContentView(R.layout.activity_main_menu)
                        initializeMainMenuButtons()
                    }
                }
            }
        }

        initializeMainMenuButtons()
        preloadPlaceholderModel()

        // Если запрошен автоматический запуск сканера
        if (autoStartScanner) {
            Handler(Looper.getMainLooper()).postDelayed({
                startQRScan()
            }, 500)
        }
    }

    private fun muteAppSound() {
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка отключения звука: ${e.message}")
        }
    }

    override fun onBackPressed() {
        if (isInARMode) {
            Log.d(TAG, "onBackPressed: Запуск полного перезапуска приложения")
            completeAppRestart()
        } else {
            super.onBackPressed()
        }
    }

    private fun completeAppRestart() {
        if (isRestarting) {
            Log.d(TAG, "completeAppRestart: Уже в процессе перезапуска, игнорируем")
            return
        }

        Log.d(TAG, "completeAppRestart: Начало полного перезапуска приложения")
        isRestarting = true

        runOnUiThread {
            try {
                completeCleanupAllResources()

                finish()

                // Полный перезапуск приложения
                val intent = Intent(this, MainActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION)

                startActivity(intent)

                overridePendingTransition(0, 0)

                Log.d(TAG, "completeAppRestart: Приложение полностью перезапущено")

            } catch (e: Exception) {
                Log.e(TAG, "Ошибка в completeAppRestart: ${e.message}", e)
                isRestarting = false
                finish()
            }
        }
    }

    private fun restartAppWithNewQR(qrCode: String) {
        if (isRestarting) {
            Log.d(TAG, "restartAppWithNewQR: Уже в процессе перезапуска, игнорируем")
            return
        }

        Log.d(TAG, "restartAppWithNewQR: Перезапуск приложения с новым QR-кодом: $qrCode")
        isRestarting = true

        runOnUiThread {
            try {
                completeCleanupAllResources()

                finish()

                // Запускаем новую активность с QR-кодом
                val intent = Intent(this, MainActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION)

                intent.putExtra("QR_CODE_RESULT", qrCode)
                startActivity(intent)

                overridePendingTransition(0, 0)

                Log.d(TAG, "restartAppWithNewQR: Приложение перезапущено с новым QR-кодом")

            } catch (e: Exception) {
                Log.e(TAG, "Ошибка в restartAppWithNewQR: ${e.message}", e)
                isRestarting = false

                try {
                    val recoveryIntent = Intent(this, MainActivity::class.java)
                    recoveryIntent.putExtra("QR_CODE_RESULT", qrCode)
                    startActivity(recoveryIntent)
                    finish()
                } catch (ex: Exception) {
                    Log.e(TAG, "Критическая ошибка восстановления: ${ex.message}")
                    finish()
                }
            }
        }
    }

    private fun initializeMainMenuButtons() {
        val scanQRButton: ImageView = findViewById(R.id.btnScanQR)
        val instructionButton: ImageView = findViewById(R.id.btnInstruction)

        scanQRButton.setOnClickListener {
            muteAppSound()

            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val instructionShown = prefs.getBoolean(PREF_INSTRUCTION_SHOWN, false)

            if (isFirstLaunch || !instructionShown) {
                openInstruction()
                prefs.edit().putBoolean(PREF_INSTRUCTION_SHOWN, true).apply()
                if (isFirstLaunch) {
                    prefs.edit().putBoolean(PREF_FIRST_LAUNCH, false).apply()
                    isFirstLaunch = false
                }
            } else {
                startQRScan()
            }
        }

        instructionButton.setOnClickListener {
            muteAppSound()
            openInstruction()
        }
    }

    private fun startQRScan() {
        try {
            muteAppSound()

            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    val intent = Intent(this, VerticalCaptureActivity::class.java)
                    qrScanLauncher.launch(intent)
                } catch (e: Exception) {
                    Log.e(TAG, "Ошибка запуска сканера: ${e.message}")
                }
            }, 300)

        } catch (e: Exception) {
            Log.e(TAG, "Ошибка подготовки сканирования: ${e.message}")
        }
    }

    private fun openInstruction() {
        try {
            Log.d(TAG, "Попытка открыть инструкцию")
            val intent = Intent(this, InstructionActivity::class.java)
            startActivity(intent)
            Log.d(TAG, "Инструкция успешно открыта")
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка открытия инструкции: ${e.message}", e)
        }
    }

    private fun handleQRCodeResult(result: String) {
        Log.d(TAG, "Обработка QR-кода из главного меню: $result")

        currentModelGroup = getModelGroupByQRCode(result)
        currentModelIndex = 0

        if (currentModelGroup == null) {
            Log.e(TAG, "Неизвестный QR-код: $result")
            // Возвращаемся в главное меню
            runOnUiThread {
                setContentView(R.layout.activity_main_menu)
                initializeMainMenuButtons()
            }
            return
        }

        if (!arInitialized) {
            cameraPermissionRequest.launch(Manifest.permission.CAMERA)
        } else {
            loadCurrentModelWithPlaceholder()
        }
    }

    private fun handleNewQRCodeInAR(result: String) {
        Log.d(TAG, "Обработка нового QR-кода в AR режиме: $result")

        restartAppWithNewQR(result)
    }

    private fun getModelGroupByQRCode(qrCodeName: String): ModelGroup? {
        return when (qrCodeName) {
            "2" -> ModelGroup("Батецкий герб", listOf(
                "sun.glb",
                "aust.glb",
                "kolos.glb"
            ))
            "1" -> ModelGroup("Боровичский герб", listOf(
                "rul.glb",
                "sun.glb"
            ))
            "3" -> ModelGroup("Валдайский герб", listOf(
                "korona.glb",
                "mantuy.glb"
            ))
            "4" -> ModelGroup("Герб Великого Новгорода", listOf(
                "tron.glb",
                "medvedbronza.glb",
                "ruba.glb"
            ))
            "5" -> ModelGroup("Волотовский герб", listOf(
                "voin.glb",
                "mech.glb",
                "len.glb"
            ))
            "6" -> ModelGroup("Демянский герб", listOf(
                "kolos.glb",
                "sun.glb"
            ))
            "7" -> ModelGroup("Крестецкий герб", listOf(
                "podkova.glb",
                "kruzevo.glb",
                "kolokol.glb"
            ))
            "8" -> ModelGroup("Любытинский герб", listOf(
                "xram.glb",
                "sosna.glb",
                "kaply.glb"
            ))
            "9" -> ModelGroup("Маловишерский герб", listOf(
                "zeldoroga.glb",
                "kartzvezda.glb"
            ))
            "10" -> ModelGroup("Маревский герб", listOf(
                "krepostmar.glb",
                "sun.glb",
                "kaply.glb"
            ))
            "11" -> ModelGroup("Герб Мошенского", listOf(
                "kupol.glb",
                "el.glb",
                "kaply.glb",
                "kolos.glb"
            ))
            "12" -> ModelGroup("Новгородский герб", listOf(
                "lady.glb",
                "medvedbronza.glb",
                "ruba.glb"
            ))
            "13" -> ModelGroup("Окуловский герб", listOf(
                "kaply.glb",
                "sun.glb"
            ))
            "14" -> ModelGroup("Парфинский герб", listOf(
                "los.glb",
                "lady.glb",
                "poys.glb"
            ))
            "15" -> ModelGroup("Пестовский герб", listOf(
                "el.glb",
                "medvedbronza.glb"
            ))
            "16" -> ModelGroup("Поддорский герб", listOf(
                "ogon.glb",
                "kaplyseray.glb"
            ))
            "17" -> ModelGroup("Солецкий герб", listOf(
                "krepostsol.glb",
                "medvedbronza.glb",
                "bars.glb",
                "slonansablay.glb"
            ))
            "18" -> ModelGroup("Старорусский герб", listOf(
                "pech.glb",
                "tron.glb",
                "medvedbronza.glb"
            ))
            "19" -> ModelGroup("Хвойнинский герб", listOf(
                "el.glb",
                "sosna.glb",
                "kaplyseray.glb"
            ))
            "20" -> ModelGroup("Холмский герб", listOf(
                "ruszoloto.glb",
                "kaplyseray.glb"
            ))
            "21" -> ModelGroup("Чудовский герб", listOf(
                "medvedbronza.glb",
                "spichka.glb",
                "ogon.glb"
            ))
            "22" -> ModelGroup("Шимский герб", listOf(
                "doroga.glb",
                "len.glb",
                "kaply.glb",
                "serebrmech.glb"
            ))
            else -> {
                val singleModel = when (qrCodeName) {
                    "lampa" -> "lampa.glb"
                    else -> null
                }
                singleModel?.let {
                    ModelGroup("Одиночная модель", listOf(it))
                }
            }
        }
    }

    private fun preloadPlaceholderModel() {
        try {
            ModelRenderable.builder()
                .setSource(this, RenderableSource.builder()
                    .setSource(this, Uri.parse("file:///android_asset/zag3.glb"), RenderableSource.SourceType.GLB)
                    .setScale(PLACEHOLDER_SCALE)
                    .setRecenterMode(RenderableSource.RecenterMode.ROOT)
                    .build())
                .setRegistryId("zag3.glb")
                .build()
                .thenAccept { renderable ->
                    placeholderModel = renderable
                    Log.d(TAG, "Модель заглушки zag3.glb успешно загружена")
                }
                .exceptionally { throwable ->
                    Log.e(TAG, "Ошибка загрузки модели заглушки zag3.glb: ${throwable.message}", throwable)
                    null
                }
        } catch (e: Exception) {
            Log.e(TAG, "Исключение при загрузке модели заглушки zag3.glb: ${e.message}", e)
        }
    }

    private fun showPlaceholderModel() {
        if (placeholderModel == null || currentAnchor == null) {
            Log.d(TAG, "Модель заглушки или anchor не готовы")
            return
        }

        try {
            placeholderAnchorNode = AnchorNode(currentAnchor).apply {
                setParent(arFragment.arSceneView.scene)
            }

            placeholderModelNode = TransformableNode(arFragment.transformationSystem).apply {
                this.renderable = placeholderModel
                setParent(placeholderAnchorNode)

                this.translationController.isEnabled = false
                this.rotationController.isEnabled = false
                this.scaleController.isEnabled = false

                localScale = com.google.ar.sceneform.math.Vector3(MODEL_DISPLAY_SCALE, MODEL_DISPLAY_SCALE, MODEL_DISPLAY_SCALE)
            }

            startPlaceholderAnimation()

            // Запускаем таймер минимального времени показа заглушки
            placeholderStartTime = System.currentTimeMillis()
            placeholderMinTimeElapsed = false

            handler.postDelayed({
                placeholderMinTimeElapsed = true
                checkAndSwitchToMainModel()
            }, PLACEHOLDER_MIN_TIME)

            Log.d(TAG, "Модель заглушки zag3.glb отображена с анимацией вращения")
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка отображения модели заглушки: ${e.message}")
        }
    }

    private fun checkAndSwitchToMainModel() {
        Log.d(TAG, "checkAndSwitchToMainModel: placeholderMinTimeElapsed=$placeholderMinTimeElapsed, mainModelLoaded=$mainModelLoaded")

        if (placeholderMinTimeElapsed && mainModelLoaded && model != null) {
            hidePlaceholderModel()

            handler.postDelayed({
                if (currentAnchor != null) {
                    placeModelOnExistingAnchor()
                    isLoadingModel = false
                    updateNavigationButtons()
                    Log.d(TAG, "Основная модель показана после 2 секунд ожидания")
                }
            }, 100) // Небольшая задержка для плавного перехода
        } else if (placeholderMinTimeElapsed && !mainModelLoaded) {
            // Если прошло 2 секунды, но основная модель еще не загружена, продолжаем ждать
            Log.d(TAG, "Прошло 2 секунды, но основная модель еще не загружена. Ожидаем...")
        }
    }

    private fun startPlaceholderAnimation() {
        try {
            isRotating = true
            rotationRunnable = object : Runnable {
                override fun run() {
                    if (isRotating && placeholderModelNode != null) {
                        placeholderModelNode?.localRotation =
                            com.google.ar.sceneform.math.Quaternion.multiply(
                                placeholderModelNode?.localRotation,
                                com.google.ar.sceneform.math.Quaternion.axisAngle(
                                    com.google.ar.sceneform.math.Vector3(0.0f, 1.0f, 0.0f),
                                    -ROTATION_SPEED
                                )
                            )

                        handler.postDelayed(this, 16)
                    }
                }
            }

            rotationRunnable?.run()
            Log.d(TAG, "Анимация вращения по часовой стрелке запущена")
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка запуска анимации: ${e.message}")
        }
    }

    private fun stopPlaceholderAnimation() {
        try {
            isRotating = false
            rotationRunnable?.let {
                handler.removeCallbacks(it)
            }
            rotationRunnable = null
            Log.d(TAG, "Анимация вращения остановлена")
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка остановки анимации: ${e.message}")
        }
    }

    private fun hidePlaceholderModel() {
        try {
            stopPlaceholderAnimation()

            placeholderModelNode?.let {
                it.setParent(null)
                placeholderModelNode = null
            }
            placeholderAnchorNode?.let {
                it.setParent(null)
                placeholderAnchorNode = null
            }

            mainModelLoaded = false
            placeholderMinTimeElapsed = false

            Log.d(TAG, "Модель заглушки zag3.glb скрыта")
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка скрытия модели заглушки: ${e.message}")
        }
    }

    private fun loadCurrentModelWithPlaceholder() {
        val currentModel = currentModelGroup?.models?.getOrNull(currentModelIndex)
        if (currentModel == null) {
            return
        }

        Log.d(TAG, "Загрузка модели с заглушкой: $currentModel")

        // Сбрасываем флаги загрузки
        mainModelLoaded = false
        placeholderMinTimeElapsed = false
        isLoadingModel = true

        hideNavigationButtonsDuringLoading()

        showPlaceholderModel()

        try {
            ModelRenderable.builder()
                .setSource(this, RenderableSource.builder()
                    .setSource(this, Uri.parse("file:///android_asset/$currentModel"), RenderableSource.SourceType.GLB)
                    .setScale(MODEL_LOAD_SCALE)
                    .setRecenterMode(RenderableSource.RecenterMode.ROOT)
                    .build())
                .setRegistryId(currentModel)
                .build()
                .thenAccept { renderable ->
                    model = renderable
                    mainModelLoaded = true
                    Log.d(TAG, "Основная модель загружена: $currentModel")

                    checkAndSwitchToMainModel()
                }
                .exceptionally { throwable ->
                    Log.e(TAG, "Ошибка загрузки модели: ${throwable.message}", throwable)
                    runOnUiThread {
                        // Даже при ошибке, ждем минимум 2 секунды
                        handler.postDelayed({
                            hidePlaceholderModel()
                            isLoadingModel = false
                            updateNavigationButtons()
                        }, PLACEHOLDER_MIN_TIME)
                    }
                    null
                }
        } catch (e: Exception) {
            Log.e(TAG, "Исключение при загрузке модели: ${e.message}", e)
            handler.postDelayed({
                hidePlaceholderModel()
                isLoadingModel = false
                updateNavigationButtons()
            }, PLACEHOLDER_MIN_TIME)
        }
    }

    private fun hideNavigationButtonsDuringLoading() {
        runOnUiThread {
            btnLeft.visibility = View.GONE
            btnRight.visibility = View.GONE
            Log.d(TAG, "Стрелочки скрыты во время загрузки модели")
        }
    }

    private fun placeModelOnExistingAnchor() {
        currentAnchor?.let { anchor ->
            Log.d(TAG, "Размещение модели на существующем anchor")
            placeModel(anchor)
        } ?: run {
            Log.e(TAG, "Попытка разместить модель, но anchor равен null")
        }
    }

    private fun placeModel(anchor: Anchor) {
        model?.let { renderable ->
            // Очищаем предыдущие узлы
            modelNode?.let {
                it.setParent(null)
                modelNode = null
            }
            anchorNode?.let {
                it.setParent(null)
                anchorNode = null
            }

            anchorNode = AnchorNode(anchor).apply {
                setParent(arFragment.arSceneView.scene)
            }

            modelNode = TransformableNode(arFragment.transformationSystem).apply {
                this.renderable = renderable
                setParent(anchorNode)

                // Разрешаем перемещение только при первом размещении
                this.translationController.isEnabled = !hasUserPlacedModel
                this.rotationController.isEnabled = true
                this.scaleController.isEnabled = true
                this.scaleController.minScale = MIN_SCALE
                this.scaleController.maxScale = MAX_SCALE

                select()
                localScale = com.google.ar.sceneform.math.Vector3(MODEL_DISPLAY_SCALE, MODEL_DISPLAY_SCALE, MODEL_DISPLAY_SCALE)

                Log.d(TAG, "Модель успешно размещена на anchor")
                Log.d(TAG, "Перемещение разрешено: ${this.translationController.isEnabled}")
            }

            modelPlaced = true
            updateModelInfo()

            hasUserPlacedModel = true

            arFragment.arSceneView.planeRenderer.isVisible = true

        } ?: run {
            Log.e(TAG, "Попытка разместить модель, но model равен null")
        }
    }

    @SuppressLint("MissingInflatedId")
    private fun initializeARScene() {
        Log.d(TAG, "Инициализация AR сцены")

        if (!checkARSupport()) {
            Log.e(TAG, "AR не поддерживается")
            resetToMainMenu()
            return
        }

        setContentView(R.layout.activity_main)
        arInitialized = true
        isInARMode = true

        // Сбрасываем флаг размещения модели
        hasUserPlacedModel = false

        try {
            arFragment = supportFragmentManager.findFragmentById(R.id.arFragment) as? ArFragment
                ?: run {
                    Log.e(TAG, "ARFragment не найден")
                    resetToMainMenu()
                    return
                }

            btnLeft = findViewById(R.id.btnLeft)
            btnRight = findViewById(R.id.btnRight)
            btnAgain = findViewById(R.id.btnAgain)
            btnViewer = findViewById(R.id.btnViewer)
            btnBackToMenu = findViewById(R.id.btnBackToMenu)
            handInstructionLayout = findViewById(R.id.handInstructionLayout)
            tvInstructionText = findViewById(R.id.tvInstructionText)
            modelInfoText = findViewById(R.id.modelInfoText)
            topBlackLayout = findViewById(R.id.topBlackLayout)
            bottomBlackLayout = findViewById(R.id.bottomBlackLayout)

            // Настраиваем визуализацию плоскостей
            setupPlaneRendering()

            setupNavigationButtons()
            setupTapListener()
            updateNavigationButtons()
            updateModelInfo()

            startPlaneDetection()

            Log.d(TAG, "AR сцена успешно инициализирована")

        } catch (e: Exception) {
            Log.e(TAG, "Ошибка инициализации AR сцены: ${e.message}", e)
            resetToMainMenu()
        }
    }

    private fun startPlaneDetection() {
        // Сбрасываем флаги
        planeDetected = false
        planeDetectionStarted = true
        handVisible = true

        showHandWithText("Ищем плоскость\nПожалуйста, подождите")

        // Запускаем таймер поиска плоскости
        planeDetectionTimer?.let { handler.removeCallbacks(it) }
        planeDetectionTimer = Runnable {
            if (!planeDetected) {
                runOnUiThread {
                    showHandWithText("Плоскость не найдена\nПожалуйста, наведите на ровную горизонтальную поверхность")
                    Log.d(TAG, "Плоскость не найдена в течение 20 секунд")
                }
            }
        }
        handler.postDelayed(planeDetectionTimer!!, PLANE_DETECTION_TIMEOUT)

        setupPlaneDetectionListener()
    }

    private fun setupPlaneDetectionListener() {
        arFragment.arSceneView.scene.addOnUpdateListener { frameTime ->
            if (!planeDetected) {
                val session = arFragment.arSceneView.session ?: return@addOnUpdateListener
                try {
                    val frame = session.update() ?: return@addOnUpdateListener

                    val planes = frame.getUpdatedTrackables(Plane::class.java)
                    for (plane in planes) {
                        if (plane.trackingState == TrackingState.TRACKING &&
                            plane.type == Plane.Type.HORIZONTAL_UPWARD_FACING) {

                            planeDetected = true
                            runOnUiThread {
                                // Останавливаем таймер
                                planeDetectionTimer?.let { handler.removeCallbacks(it) }

                                showHandWithText("Плоскость найдена\nКоснитесь экрана для размещения модели")
                                Log.d(TAG, "Плоскость обнаружена")
                            }
                            break
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Ошибка при обнаружении плоскости: ${e.message}")
                }
            }
        }
    }

    private fun showHandWithText(text: String) {
        runOnUiThread {
            tvInstructionText.text = text
            handInstructionLayout.visibility = View.VISIBLE
            Log.d(TAG, "Показываем инструкцию: $text")
        }
        handVisible = true
    }

    private fun hideHand() {
        handVisible = false
        runOnUiThread {
            handInstructionLayout.visibility = View.GONE
            Log.d(TAG, "Скрываем инструкцию с рукой")
        }
    }

    private fun setupTapListener() {
        arFragment.setOnTapArPlaneListener { hitResult, plane, _ ->
            if (!isLoadingModel && !hasUserPlacedModel && planeDetected) {
                hideHand()

                // Сохраняем anchor для последующих моделей
                currentAnchor = hitResult.createAnchor()
                Log.d(TAG, "Создан новый anchor")

                // Запускаем загрузку модели с заглушкой
                if (currentModelGroup != null) {
                    loadCurrentModelWithPlaceholder()
                }

                modelPlaced = true
                updateNavigationButtons()
            } else if (hasUserPlacedModel) {
                Log.d(TAG, "Модель уже размещена, повторное размещение запрещено")
            } else if (!planeDetected) {
                Log.d(TAG, "Плоскость еще не обнаружена, размещение невозможно")
            }
        }
    }

    private fun setupPlaneRendering() {
        try {
            arFragment.arSceneView.planeRenderer.isVisible = true

            // Устанавливаем цвет точек плоскости
            arFragment.arSceneView.planeRenderer.material.thenAccept { material ->
                try {
                    // Цвет для точек плоскости (синий с прозрачностью)
                    material.setFloat3("color", com.google.ar.sceneform.math.Vector3(0.0f, 0.5f, 1.0f))
                    material.setFloat("alpha", 0.3f)
                } catch (e: Exception) {
                    Log.e(TAG, "Ошибка настройки материала плоскости: ${e.message}")
                }
            }

            Log.d(TAG, "Визуализация плоскостей настроена и включена")
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка настройки рендерера плоскостей: ${e.message}")
            arFragment.arSceneView.planeRenderer.isVisible = true
        }
    }

    private fun setupNavigationButtons() {
        btnAgain.setOnClickListener {
            completeAppRestart()
        }

        btnLeft.setOnClickListener {
            if (!isLoadingModel) {
                showPreviousModel()
            }
        }

        btnRight.setOnClickListener {
            if (!isLoadingModel) {
                showNextModel()
            }
        }

        btnViewer.setOnClickListener {
            openModelViewer()
        }

        btnBackToMenu.setOnClickListener {
            completeAppRestart()
        }
    }

    private fun showPreviousModel() {
        currentModelGroup?.let { group ->
            if (group.models.size > 1 && !isLoadingModel) {
                currentModelIndex = (currentModelIndex - 1 + group.models.size) % group.models.size
                reloadModelWithPlaceholder()
            }
        }
    }

    private fun showNextModel() {
        currentModelGroup?.let { group ->
            if (group.models.size > 1 && !isLoadingModel) {
                currentModelIndex = (currentModelIndex + 1) % group.models.size
                reloadModelWithPlaceholder()
            }
        }
    }

    private fun reloadModelWithPlaceholder() {
        Log.d(TAG, "Переключение на модель с заглушкой: ${currentModelIndex + 1}")

        // Устанавливаем флаг загрузки и скрываем стрелочки
        isLoadingModel = true
        hideNavigationButtonsDuringLoading()

        val savedAnchor = currentAnchor

        // Очищаем текущую модель
        modelNode?.let {
            it.setParent(null)
            modelNode = null
        }
        anchorNode?.let {
            it.setParent(null)
            anchorNode = null
        }
        model = null

        currentAnchor = savedAnchor

        loadCurrentModelWithPlaceholder()
        updateModelInfo()
    }

    private fun openModelViewer() {
        if (isLoadingModel || currentModelGroup == null) {
            return
        }

        val currentModel = currentModelGroup?.models?.getOrNull(currentModelIndex)
        if (currentModel != null) {
            try {
                val intent = Intent(this, ModelViewerActivity::class.java)
                intent.putExtra("MODEL_NAME", currentModel)

                currentModelGroup?.let { group ->
                    val gson = Gson()
                    val groupJson = gson.toJson(group)
                    intent.putExtra("MODEL_GROUP", groupJson)
                }

                intent.putExtra("CURRENT_INDEX", currentModelIndex)
                startActivityForResult(intent, REQUEST_CODE_AR_VIEW)
            } catch (e: Exception) {
                Log.e(TAG, "Ошибка открытия ModelViewer: ${e.message}")
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == REQUEST_CODE_AR_VIEW) {
            // Возврат из ModelViewerActivity
            if (resultCode == RESULT_OK && data != null) {
                // Получаем обновленный индекс из 3D плеера
                val updatedIndex = data.getIntExtra("CURRENT_INDEX", currentModelIndex)
                if (updatedIndex != currentModelIndex) {
                    currentModelIndex = updatedIndex

                    reloadModelWithPlaceholder()
                }
            }
        }
    }

    private fun updateNavigationButtons() {
        runOnUiThread {
            if (isInARMode) {
                btnViewer.visibility = if (currentModelGroup != null && !isLoadingModel) View.VISIBLE else View.GONE

                currentModelGroup?.let { group ->
                    if (group.models.size > 1 && modelPlaced && !isLoadingModel) {
                        btnLeft.visibility = View.VISIBLE
                        btnRight.visibility = View.VISIBLE
                    } else {
                        btnLeft.visibility = View.GONE
                        btnRight.visibility = View.GONE
                    }
                } ?: run {
                    btnLeft.visibility = View.GONE
                    btnRight.visibility = View.GONE
                }
            }
        }
    }

    private fun updateModelInfo() {
        runOnUiThread {
            currentModelGroup?.let { group ->
                modelInfoText.text = "${currentModelIndex + 1}/${group.models.size}"
            } ?: run {
                modelInfoText.text = ""
            }
        }
    }

    private fun resetCurrentModelState() {
        try {
            Log.d(TAG, "Сброс состояния текущей модели")

            modelNode?.let {
                it.setParent(null)
                modelNode = null
            }
            anchorNode?.let {
                it.setParent(null)
                anchorNode = null
            }
            hidePlaceholderModel()

            currentAnchor = null
            modelPlaced = false
            model = null
            isLoadingModel = false
            hasUserPlacedModel = false
            mainModelLoaded = false
            placeholderMinTimeElapsed = false
            planeDetected = false
            planeDetectionStarted = false

            // Останавливаем таймер поиска плоскости
            planeDetectionTimer?.let { handler.removeCallbacks(it) }

            handler.removeCallbacksAndMessages(null)

            currentModelGroup = null
            currentModelIndex = 0

            Log.d(TAG, "Состояние текущей модели полностью сброшено")
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка сброса состояния модели: ${e.message}")
        }
    }

    private fun resetToMainMenu() {
        if (isRestarting) return

        Log.d(TAG, "Начало сброса в главное меню")

        runOnUiThread {
            try {
                Handler(Looper.getMainLooper()).removeCallbacksAndMessages(null)
                completeCleanupARResources()
                resetAllStateVariables()
                setContentView(R.layout.activity_main_menu)
                initializeMainMenuButtons()

                Log.d(TAG, "Успешный возврат в главное меню")

            } catch (e: Exception) {
                Log.e(TAG, "Критическая ошибка в resetToMainMenu: ${e.message}", e)
                try {
                    finish()
                } catch (finishEx: Exception) {
                    Log.e(TAG, "Ошибка при завершении активности: ${finishEx.message}")
                }
            }
        }
    }

    private fun completeCleanupARResources() {
        try {
            Log.d(TAG, "Полная очистка AR ресурсов")

            modelNode?.let {
                it.setParent(null)
                modelNode = null
            }
            anchorNode?.let {
                it.setParent(null)
                anchorNode = null
            }
            hidePlaceholderModel()

            currentAnchor = null
            model = null
            isLoadingModel = false
            hasUserPlacedModel = false
            mainModelLoaded = false
            placeholderMinTimeElapsed = false
            planeDetected = false
            planeDetectionStarted = false

            planeDetectionTimer?.let { handler.removeCallbacks(it) }

            handler.removeCallbacksAndMessages(null)

            try {
                if (::arFragment.isInitialized) {
                    arFragment.arSceneView.pause()
                    arFragment.arSceneView.destroy()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Ошибка остановки AR сессии: ${e.message}")
            }

            Log.d(TAG, "AR ресурсы полностью очищены")
        } catch (e: Exception) {
            Log.e(TAG, "Общая ошибка очистки AR ресурсов: ${e.message}")
        }
    }

    private fun completeCleanupAllResources() {
        try {
            Log.d(TAG, "Полная очистка всех ресурсов приложения")

            completeCleanupARResources()
            Handler(Looper.getMainLooper()).removeCallbacksAndMessages(null)
            resetAllStateVariables()
            System.gc()

            Log.d(TAG, "Все ресурсы приложения полностью очищены")
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка полной очистки ресурсов: ${e.message}")
        }
    }

    private fun resetAllStateVariables() {
        currentModelGroup = null
        currentModelIndex = 0
        arInitialized = false
        isInARMode = false
        planeDetected = false
        planeDetectionStarted = false
        handVisible = false
        modelPlaced = false
        isLoadingModel = false
        hasUserPlacedModel = false
        mainModelLoaded = false
        placeholderMinTimeElapsed = false
        autoStartScanner = false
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
                                false
                            }
                            else -> {
                                false
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Ошибка установки ARCore: ${e.message}", e)
                        false
                    }
                }
                else -> {
                    false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка проверки поддержки AR: ${e.message}", e)
            false
        }
    }

    private val cameraPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            initializeARScene()
        } else {
            resetToMainMenu()
        }
    }

    override fun onPause() {
        super.onPause()
        if (isInARMode && arInitialized) {
            try {
                if (::arFragment.isInitialized) {
                    arFragment.arSceneView.pause()
                }
                stopPlaceholderAnimation()
                isLoadingModel = false

                // Останавливаем таймер поиска плоскости
                planeDetectionTimer?.let { handler.removeCallbacks(it) }
            } catch (e: Exception) {
                Log.e(TAG, "Ошибка приостановки AR в onPause: ${e.message}")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isInARMode && arInitialized) {
            try {
                if (::arFragment.isInitialized) {
                    arFragment.arSceneView.resume()

                    // Перезапускаем поиск плоскости, если еще не обнаружена и модель не размещена
                    if (!planeDetected && !hasUserPlacedModel) {
                        startPlaneDetection()
                    }
                }
                if (placeholderModelNode != null && !isRotating) {
                    startPlaceholderAnimation()
                }

                updateNavigationButtons()
            } catch (e: Exception) {
                Log.e(TAG, "Ошибка возобновления AR в onResume: ${e.message}")
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "onDestroy вызван")
        isRestarting = false
        completeCleanupAllResources()
    }
}
//