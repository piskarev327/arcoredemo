package com.example.arcoredemo

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.ar.sceneform.SceneView
import com.google.ar.sceneform.Node
import com.google.ar.sceneform.math.Quaternion
import com.google.ar.sceneform.math.Vector3
import com.google.ar.sceneform.rendering.ModelRenderable
import com.google.ar.sceneform.assets.RenderableSource
import com.google.gson.Gson
import java.io.File

class ModelViewerActivity : AppCompatActivity() {

    private lateinit var sceneView: SceneView
    private var modelRenderable: ModelRenderable? = null
    private var modelNode: Node? = null
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isRotatingManual = false
    private var isZooming = false
    private var lastTouchDistance = 0f

    // UI элементы
    private lateinit var btnLeft: ImageButton
    private lateinit var btnRight: ImageButton
    private lateinit var modelInfoText: TextView
    private lateinit var btnBackToMenu: ImageButton
    private lateinit var btnReset: ImageButton
    private lateinit var btnAgain: ImageButton
    private lateinit var btnClose: ImageButton
    private lateinit var scaleSeekBar: SeekBar
    private lateinit var loadingTextView: TextView
    private lateinit var btnViewer: ImageButton

    private var currentModelGroup: ModelGroup? = null
    private var currentModelIndex = 0
    private var modelNames: List<String> = emptyList()

    // Обработчики для автоповорота модели
    private val autoRotationHandler = Handler(Looper.getMainLooper())
    private var autoRotationRunnable: Runnable? = null

    // Таймер бездействия для автоповорота
    private val inactivityHandler = Handler(Looper.getMainLooper())
    private var inactivityRunnable: Runnable? = null

    // Хранение исходного размера модели
    private var originalScale: Vector3? = null

    // Таймер для минимального времени показа сообщения загрузки
    private val loadingHandler = Handler(Looper.getMainLooper())
    private var loadingStartTime: Long = 0

    // Флаги для отслеживания загрузки
    private var isLoading = false
    private var loadingMinTimeElapsed = false

    companion object {
        private const val TAG = "ModelViewerActivity"

        private const val FIXED_BASE_SCALE = 0.3f // Базовый размер для всех моделей
        private const val MIN_SCALE = 0.2f
        private const val MAX_SCALE = 2.5f

        private const val DEFAULT_CAMERA_DISTANCE = 4.0f
        private const val MIN_CAMERA_DISTANCE = 0.5f  // Ближе для лучшего приближения
        private const val MAX_CAMERA_DISTANCE = 15.0f // Дальше для лучшего отдаления
        private const val ROTATION_SENSITIVITY = 0.01f
        private const val ZOOM_SENSITIVITY = 0.005f   // Уменьшена чувствительность для плавности
        private const val AUTO_ROTATION_SPEED = 0.02f // Уменьшена скорость для плавности
        private const val INACTIVITY_TIMEOUT = 5000L // 5 секунд бездействия
        private const val MIN_LOADING_TIME = 2000L // Минимум 2 секунды показа сообщения загрузки

        // Лимиты вращения камеры для предотвращения выхода за пределы
        private const val MIN_CAMERA_X = -1.2f
        private const val MAX_CAMERA_X = 1.2f

        // Максимальное значение угла Y (2 * PI)
        private const val TWO_PI = 6.283185307f

        // УДВОЕННАЯ ФИКСИРОВАННАЯ КОРРЕКЦИЯ ВЫСОТЫ ДЛЯ ВСЕХ МОДЕЛЕЙ
        private const val UNIVERSAL_HEIGHT_CORRECTION = 2.0f
    }

    // Текущий пользовательский масштаб
    private var currentUserScale = 1.0f
    private var cameraDistance = DEFAULT_CAMERA_DISTANCE

    // Переменные для управления камерой
    private var cameraRotationX = 0.2f
    private var cameraRotationY = 0.0f

    // Центр модели (рассчитывается эмпирически)
    private var lookTarget = Vector3.zero()

    // Позиция модели (будет обновляться при размещении)
    private var modelPosition = Vector3.zero()

    // Флаги для инверсии вращения
    private var invertHorizontalRotation = true
    private var invertVerticalRotation = true

    // Флаг отслеживания бездействия
    private var isUserInteracting = false

    // Флаг для автоповорота
    private var isAutoRotating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "onCreate started")

        try {
            setContentView(R.layout.activity_model_viewer)
            Log.d(TAG, "ContentView set successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Error setting content view: ${e.message}", e)
            finish()
            return
        }

        try {
            btnLeft = findViewById(R.id.btnLeft)
            btnRight = findViewById(R.id.btnRight)
            modelInfoText = findViewById(R.id.modelInfoText)
            sceneView = findViewById(R.id.arSceneView)
            btnBackToMenu = findViewById(R.id.btnBackToMenu)
            btnReset = findViewById(R.id.btnReset)
            btnAgain = findViewById(R.id.btnAgain)
            btnClose = findViewById(R.id.btnClose)
            scaleSeekBar = findViewById(R.id.scaleSeekBar)
            loadingTextView = findViewById(R.id.loadingTextView)
            btnViewer = findViewById(R.id.btnViewer)
            Log.d(TAG, "UI elements initialized")
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing UI elements: ${e.message}", e)
            finish()
            return
        }

        setupSceneView()

        val modelName = intent.getStringExtra("MODEL_NAME")
        val modelGroupJson = intent.getStringExtra("MODEL_GROUP")
        currentModelIndex = intent.getIntExtra("CURRENT_INDEX", 0)

        Log.d(TAG, "Received intent data - modelName: $modelName, currentIndex: $currentModelIndex")

        if (modelName == null) {
            Log.e(TAG, "No model name provided in intent")
            finish()
            return
        }

        try {
            if (modelGroupJson != null) {
                currentModelGroup = Gson().fromJson(modelGroupJson, ModelGroup::class.java)
                modelNames = currentModelGroup?.models ?: listOf(modelName)
                Log.d(TAG, "Model group parsed successfully: ${currentModelGroup?.name}, models: ${modelNames.size}")
            } else {
                modelNames = listOf(modelName)
                Log.d(TAG, "Single model mode: $modelName")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing model group: ${e.message}", e)
            modelNames = listOf(modelName)
        }

        setupButtons()
        setupSeekBar()
        updateModelInfo()
        setupTouchListener()

        // Загружаем модель с сообщением о загрузке (включая первую модель)
        loadModelWithLoadingMessage(modelName)
        startInactivityTimer()
    }

    private fun setupSceneView() {
        try {
            // Простая настройка SceneView без дополнительных оптимизаций
            sceneView.setBackgroundColor(0xFFFDF2DD.toInt())
            Log.d(TAG, "SceneView setup completed")
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up SceneView: ${e.message}", e)
        }
    }

    private fun setupSeekBar() {
        scaleSeekBar.max = 100

        val initialProgress = ((1.0f - MIN_SCALE) / (MAX_SCALE - MIN_SCALE) * 100).toInt()
        scaleSeekBar.progress = initialProgress

        scaleSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    handleUserInteraction()

                    val scaleRange = MAX_SCALE - MIN_SCALE
                    currentUserScale = MIN_SCALE + (scaleRange * progress / 100f)

                    updateModelScale()

                    Log.d(TAG, "User scale updated to: $currentUserScale (progress: $progress)")
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                handleUserInteraction()
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                handleUserInteraction()
            }
        })
    }

    private fun loadModelWithLoadingMessage(modelName: String) {
        Log.d(TAG, "Loading model with loading message: $modelName")

        // Скрываем кнопки навигации до загрузки модели
        hideNavigationButtons()

        // Сбрасываем флаги загрузки
        isLoading = true
        loadingMinTimeElapsed = false

        // Запускаем отсчет времени загрузки
        loadingStartTime = System.currentTimeMillis()

        // Показываем сообщение "Модель загружается" сразу
        showLoadingMessage()

        // Запускаем таймер минимального времени показа сообщения
        loadingHandler.postDelayed({
            loadingMinTimeElapsed = true
            checkAndHideLoadingMessage()
        }, MIN_LOADING_TIME)

        // Очищаем предыдущую модель
        cleanupPreviousModel()

        // Загружаем основную модель
        try {
            val modelUri = Uri.parse("file:///android_asset/$modelName")
            Log.d(TAG, "Loading model from URI: $modelUri")

            val renderableSource = RenderableSource.builder()
                .setSource(this, modelUri, RenderableSource.SourceType.GLB)
                .setScale(1.0f) // Единичный масштаб, будем масштабировать сами
                .setRecenterMode(RenderableSource.RecenterMode.ROOT)
                .build()

            ModelRenderable.builder()
                .setSource(this, renderableSource)
                .setRegistryId("${modelName}_${System.currentTimeMillis()}")
                .build()
                .thenAccept { renderable ->
                    Log.d(TAG, "Model loaded: $modelName")
                    modelRenderable = renderable

                    runOnUiThread {
                        resetAllSettings()
                        placeModel()

                        // Отмечаем, что модель загружена
                        isLoading = false
                        checkAndHideLoadingMessage()

                        // Показываем кнопки навигации только если в группе больше 1 модели
                        updateNavigationButtons()

                        Log.d(TAG, "3D Viewer: модель '$modelName' загружена")
                    }
                }
                .exceptionally { throwable ->
                    Log.e(TAG, "Error loading model: ${throwable.message}", throwable)
                    runOnUiThread {
                        // В случае ошибки скрываем сообщение через 2 секунды
                        isLoading = false
                        checkAndHideLoadingMessage()

                        updateNavigationButtons()
                    }
                    null
                }
        } catch (e: Exception) {
            Log.e(TAG, "Exception during model loading: ${e.message}", e)
            runOnUiThread {
                isLoading = false
                checkAndHideLoadingMessage()

                updateNavigationButtons()
            }
        }
    }

    private fun checkAndHideLoadingMessage() {
        if (loadingMinTimeElapsed && !isLoading) {
            hideLoadingMessage()
        }
    }

    private fun showLoadingMessage() {
        runOnUiThread {
            loadingTextView.visibility = View.VISIBLE
            loadingTextView.text = "Модель загружается"
            Log.d(TAG, "Показываем сообщение о загрузке")
        }
    }

    private fun hideLoadingMessage() {
        runOnUiThread {
            loadingTextView.visibility = View.GONE
            Log.d(TAG, "Скрываем сообщение о загрузке")
        }
    }

    private fun hideNavigationButtons() {
        runOnUiThread {
            btnLeft.visibility = View.GONE
            btnRight.visibility = View.GONE
            Log.d(TAG, "Скрываем кнопки навигации до загрузки модели")
        }
    }

    private fun cleanupPreviousModel() {
        Log.d(TAG, "Cleaning up previous model")

        try {
            // Останавливаем автоповорот перед очисткой
            stopAutoRotation()

            modelNode?.setParent(null)
            modelNode = null
            modelRenderable = null
            originalScale = null

            System.gc()

            Log.d(TAG, "Previous model cleaned up successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Error during cleanup: ${e.message}")
        }
    }

    private fun clearAppCache() {
        try {
            Log.d(TAG, "Начало очистки кэша ModelViewer")

            // Очищаем кэш приложения
            val cacheDir = cacheDir
            if (cacheDir != null && cacheDir.exists()) {
                deleteDir(cacheDir)
                Log.d(TAG, "Кэш ModelViewer очищен")
            }

            // Очищаем внешний кэш
            val externalCacheDir = externalCacheDir
            if (externalCacheDir != null && externalCacheDir.exists()) {
                deleteDir(externalCacheDir)
                Log.d(TAG, "Внешний кэш ModelViewer очищен")
            }

            Log.d(TAG, "Очистка кэша ModelViewer завершена")

        } catch (e: Exception) {
            Log.e(TAG, "Ошибка при очистке кэша ModelViewer: ${e.message}")
        }
    }

    private fun deleteDir(dir: File): Boolean {
        if (dir.isDirectory) {
            val children = dir.list()
            if (children != null) {
                for (i in children.indices) {
                    val success = deleteDir(File(dir, children[i]))
                    if (!success) {
                        return false
                    }
                }
            }
        }
        return dir.delete()
    }

    private fun resetAllSettings() {
        Log.d(TAG, "Resetting ALL settings to defaults")

        // Сбрасываем пользовательский масштаб к исходному
        currentUserScale = 1.0f

        // Сбрасываем SeekBar к начальной позиции
        val resetProgress = ((1.0f - MIN_SCALE) / (MAX_SCALE - MIN_SCALE) * 100).toInt()
        scaleSeekBar.progress = resetProgress

        // Сбрасываем камеру
        cameraDistance = DEFAULT_CAMERA_DISTANCE
        cameraRotationX = 0.2f
        cameraRotationY = 0.0f
        isAutoRotating = false

        Log.d(TAG, "All settings reset - userScale: $currentUserScale, camera reset")
    }

    private fun placeModel() {
        Log.d(TAG, "Placing model in 3D viewer")

        try {
            modelNode = Node().apply {
                this.renderable = modelRenderable
                setParent(sceneView.scene)

                val totalScale = FIXED_BASE_SCALE * currentUserScale
                localScale = Vector3(totalScale, totalScale, totalScale)

                // Сохраняем исходный масштаб
                originalScale = Vector3(FIXED_BASE_SCALE, FIXED_BASE_SCALE, FIXED_BASE_SCALE)

                // Размещаем модель точно в центре сцены
                localPosition = Vector3(0.0f, 0.0f, 0.0f)
                localRotation = Quaternion.axisAngle(Vector3(0f, 1f, 0f), 0f)

                // Сохраняем позицию модели
                modelPosition = localPosition
            }

            // УСТАНОВКА ТОЧКИ ФОКУСИРОВКИ КАМЕРЫ В ДВА РАЗА ВЫШЕ МОДЕЛИ
            lookTarget = Vector3(
                modelPosition.x,
                modelPosition.y + UNIVERSAL_HEIGHT_CORRECTION, // УДВОЕННАЯ КОРРЕКЦИЯ ВЫСОТЫ
                modelPosition.z
            )

            updateCameraPosition()

            Log.d(TAG, "Model placed. Position: $modelPosition, Camera target: $lookTarget, Height correction: $UNIVERSAL_HEIGHT_CORRECTION")

        } catch (e: Exception) {
            Log.e(TAG, "Error placing model: ${e.message}", e)
        }
    }

    private fun resetModelToOriginalState() {
        Log.d(TAG, "Resetting model to original state")

        // Останавливаем автоповорот перед сбросом
        stopAutoRotation()

        // Сбрасываем камеру
        resetAllSettings()
        updateCameraPosition()

        // Сбрасываем модель к исходному размеру
        originalScale?.let {
            modelNode?.localScale = it
        }

        // Сбрасываем текущий масштаб пользователя
        currentUserScale = 1.0f

        // Сбрасываем SeekBar
        val resetProgress = ((1.0f - MIN_SCALE) / (MAX_SCALE - MIN_SCALE) * 100).toInt()
        scaleSeekBar.progress = resetProgress

        // Запускаем таймер бездействия заново
        handleUserInteraction()

        Log.d(TAG, "Model reset to original state - scale: $currentUserScale")
    }

    private fun updateCameraPosition() {
        try {
            val camera = sceneView.scene.camera

            // Ограничиваем угол X для предотвращения резких переходов
            cameraRotationX = cameraRotationX.coerceIn(MIN_CAMERA_X, MAX_CAMERA_X)

            // Ограничиваем расстояние камеры
            cameraDistance = cameraDistance.coerceIn(MIN_CAMERA_DISTANCE, MAX_CAMERA_DISTANCE)

            // Вычисляем позицию камеры на сфере вокруг ЦЕНТРА МОДЕЛИ
            val x = cameraDistance * kotlin.math.sin(cameraRotationY) * kotlin.math.cos(cameraRotationX)
            val z = cameraDistance * kotlin.math.cos(cameraRotationY) * kotlin.math.cos(cameraRotationX)
            val y = cameraDistance * kotlin.math.sin(cameraRotationX)

            // Позиция камеры относительно центра модели
            val cameraOffset = Vector3(x.toFloat(), y.toFloat(), z.toFloat())
            camera.worldPosition = Vector3.add(lookTarget, cameraOffset)

            // Вычисляем направление взгляда на центр модели
            val direction = Vector3.subtract(lookTarget, camera.worldPosition).normalized()

            // Определяем вектор "вверх" для камеры
            val up = if (cameraRotationX > 1.5f || cameraRotationX < -1.5f) {
                Vector3(0f, 0f, -1f)
            } else {
                Vector3.up()
            }

            val right = Vector3.cross(up, direction).normalized()
            val cameraUp = Vector3.cross(direction, right).normalized()

            camera.worldRotation = Quaternion.lookRotation(direction, cameraUp)

            Log.d(TAG, "Camera updated: distance=$cameraDistance, target=$lookTarget, position=${camera.worldPosition}")

        } catch (e: Exception) {
            Log.e(TAG, "Error updating camera: ${e.message}", e)
        }
    }

    private fun updateModelScale() {
        modelNode?.let { node ->
            val totalScale = FIXED_BASE_SCALE * currentUserScale
            node.localScale = Vector3(totalScale, totalScale, totalScale)

            Log.d(TAG, "3D Viewer scale updated - base: $FIXED_BASE_SCALE, user: $currentUserScale, total: $totalScale")
        }
    }

    private fun calculateDistance(event: MotionEvent): Float {
        val x = event.getX(0) - event.getX(1)
        val y = event.getY(0) - event.getY(1)
        return kotlin.math.sqrt((x * x + y * y).toDouble()).toFloat()
    }

    private fun handleTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                isRotatingManual = true
                handleUserInteraction()
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount == 2) {
                    isZooming = true
                    isRotatingManual = false
                    lastTouchDistance = calculateDistance(event)
                    handleUserInteraction()
                    Log.d(TAG, "Zoom gesture started, initial distance: $lastTouchDistance")
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (isRotatingManual && event.pointerCount == 1) {
                    // Вращение камеры вокруг ЦЕНТРА МОДЕЛИ одним пальцем
                    val deltaX = (event.x - lastTouchX) * ROTATION_SENSITIVITY
                    val deltaY = (event.y - lastTouchY) * ROTATION_SENSITIVITY

                    val horizontalDelta = if (invertHorizontalRotation) -deltaX else deltaX
                    val verticalDelta = if (invertVerticalRotation) deltaY else -deltaY

                    cameraRotationY += horizontalDelta
                    cameraRotationX += verticalDelta

                    // Ограничиваем вертикальное вращение
                    cameraRotationX = cameraRotationX.coerceIn(MIN_CAMERA_X, MAX_CAMERA_X)

                    updateCameraPosition()

                    lastTouchX = event.x
                    lastTouchY = event.y

                } else if (isZooming && event.pointerCount == 2) {
                    // Масштабирование (приближение/отдаление) двумя пальцами
                    val newDistance = calculateDistance(event)

                    if (lastTouchDistance > 0) {
                        val delta = newDistance - lastTouchDistance
                        val zoomDelta = -delta * ZOOM_SENSITIVITY

                        cameraDistance += zoomDelta
                        cameraDistance = cameraDistance.coerceIn(MIN_CAMERA_DISTANCE, MAX_CAMERA_DISTANCE)

                        updateCameraPosition()

                        Log.d(TAG, "Zoom: distance=$cameraDistance, touchDelta=$delta, zoomDelta=$zoomDelta")
                    }

                    lastTouchDistance = newDistance
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount == 2) {
                    isZooming = false
                    isRotatingManual = true
                    lastTouchX = event.getX(0)
                    lastTouchY = event.getY(0)
                    lastTouchDistance = 0f
                    Log.d(TAG, "Zoom gesture ended")
                }
            }

            MotionEvent.ACTION_UP -> {
                isRotatingManual = false
                isZooming = false
                lastTouchDistance = 0f
                handleUserInteraction()
            }
        }
    }

    private fun setupTouchListener() {
        Log.d(TAG, "Setting up touch listener for 3D viewer")

        sceneView.setOnTouchListener { _, motionEvent ->
            handleTouchEvent(motionEvent)
            true
        }
    }

    private fun setupButtons() {
        Log.d(TAG, "Setting up buttons for 3D viewer")

        try {
            btnBackToMenu.setOnClickListener {
                clearAppCache()
                finish()
            }

            btnReset.setOnClickListener {
                resetModelToOriginalState()
                handleUserInteraction()
            }

            btnAgain.setOnClickListener {
                restartAppWithQRScanner()
            }

            btnClose.setOnClickListener {
                clearAppCache()
                finish()
            }

            btnViewer.setOnClickListener {
                clearAppCache()
                finish()
            }

            btnLeft.setOnClickListener {
                if (!isLoading) {
                    showPreviousModel()
                    handleUserInteraction()
                }
            }

            btnRight.setOnClickListener {
                if (!isLoading) {
                    showNextModel()
                    handleUserInteraction()
                }
            }

            updateNavigationButtons()
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up buttons: ${e.message}", e)
        }
    }

    private fun restartAppWithQRScanner() {
        Log.d(TAG, "Restarting app with QR scanner")

        clearAppCache()

        finish()

        // Создаем интент для перехода на MainActivity с флагами для очистки стека
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra("AUTO_START_SCANNER", true) // Передаем флаг через интент
        }

        // Запускаем MainActivity
        startActivity(intent)
    }

    private fun showPreviousModel() {
        if (modelNames.size > 1) {
            currentModelIndex = (currentModelIndex - 1 + modelNames.size) % modelNames.size
            reloadModelWithLoadingMessage()
        }
    }

    private fun showNextModel() {
        if (modelNames.size > 1) {
            currentModelIndex = (currentModelIndex + 1) % modelNames.size
            reloadModelWithLoadingMessage()
        }
    }

    private fun reloadModelWithLoadingMessage() {
        Log.d(TAG, "Reloading model with loading message: index=$currentModelIndex")

        val newModelName = modelNames.getOrNull(currentModelIndex)
        if (newModelName != null) {
            // Загружаем новую модель с сообщением о загрузке
            loadModelWithLoadingMessage(newModelName)
            updateModelInfo()
        } else {
            Log.e(TAG, "Model name is null at index: $currentModelIndex")
        }
    }

    private fun updateModelInfo() {
        runOnUiThread {
            try {
                currentModelGroup?.let { group ->
                    modelInfoText.text = "${currentModelIndex + 1}/${group.models.size}"
                } ?: run {
                    modelInfoText.text = "1/1"
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error updating model info: ${e.message}")
            }
        }
    }

    private fun updateNavigationButtons() {
        runOnUiThread {
            try {
                if (modelNames.size > 1 && !isLoading) {
                    btnLeft.visibility = ImageButton.VISIBLE
                    btnRight.visibility = ImageButton.VISIBLE
                } else {
                    btnLeft.visibility = ImageButton.GONE
                    btnRight.visibility = ImageButton.GONE
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error updating navigation buttons: ${e.message}")
            }
        }
    }

    private fun handleUserInteraction() {
        isUserInteracting = true
        stopAutoRotation()
        startInactivityTimer()
    }

    private fun startInactivityTimer() {
        inactivityRunnable?.let { inactivityHandler.removeCallbacks(it) }

        inactivityRunnable = Runnable {
            // Пользователь не взаимодействовал 5 секунд - запускаем автоповорот
            isUserInteracting = false
            startAutoRotation()
        }

        inactivityHandler.postDelayed(inactivityRunnable!!, INACTIVITY_TIMEOUT)
    }

    private fun startAutoRotation() {
        stopAutoRotation()
        isAutoRotating = true

        autoRotationRunnable = object : Runnable {
            override fun run() {
                if (isAutoRotating && modelNode != null && !isLoading) {
                    try {
                        cameraRotationY += AUTO_ROTATION_SPEED

                        // Нормализуем угол, чтобы он оставался в диапазоне [0, 2π)
                        if (cameraRotationY >= TWO_PI) {
                            cameraRotationY -= TWO_PI
                        } else if (cameraRotationY <= -TWO_PI) {
                            cameraRotationY += TWO_PI
                        }

                        updateCameraPosition()

                        autoRotationHandler.postDelayed(this, 16)

                    } catch (e: Exception) {
                        Log.e(TAG, "Error in auto rotation: ${e.message}")
                        stopAutoRotation()
                    }
                }
            }
        }
        autoRotationHandler.post(autoRotationRunnable!!)

        Log.d(TAG, "Auto rotation started due to inactivity (5 seconds)")
    }

    private fun stopAutoRotation() {
        isAutoRotating = false
        autoRotationRunnable?.let {
            autoRotationHandler.removeCallbacks(it)
            autoRotationRunnable = null
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            sceneView.resume()

            cameraRotationY = cameraRotationY % TWO_PI
            updateCameraPosition()

            // Если автоповорот был активен, продолжаем его
            if (isAutoRotating && !isUserInteracting) {
                startAutoRotation()
            } else {
                startInactivityTimer()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resuming scene: ${e.message}")
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            stopAutoRotation()
            inactivityRunnable?.let { inactivityHandler.removeCallbacks(it) }
            sceneView.pause()
        } catch (e: Exception) {
            Log.e(TAG, "Error pausing scene: ${e.message}")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            stopAutoRotation()
            inactivityRunnable?.let { inactivityHandler.removeCallbacks(it) }
            autoRotationHandler.removeCallbacksAndMessages(null)
            inactivityHandler.removeCallbacksAndMessages(null)
            loadingHandler.removeCallbacksAndMessages(null)

            clearAppCache()
            cleanupPreviousModel()

            try {
                sceneView.destroy()
            } catch (e: Exception) {
                Log.e(TAG, "Error destroying SceneView: ${e.message}")
            }

            System.gc()

        } catch (e: Exception) {
            Log.e(TAG, "Error destroying scene: ${e.message}")
        }
    }
}