package com.example.arcoredemo

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.BarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory

class VerticalCaptureActivity : AppCompatActivity() {

    private lateinit var barcodeView: BarcodeView
    private lateinit var btnClose: ImageButton
    private lateinit var scanHintImage: ImageView
    private lateinit var scannerFrame: ImageView

    private var isScanning = true
    private var lastResult: String? = null
    private val handler = Handler(Looper.getMainLooper())

    companion object {
        private const val TAG = "VerticalCaptureActivity"
        private const val CAMERA_PERMISSION_REQUEST = 100
        private const val SCAN_TIMEOUT = 30000L // 30 секунд таймаут
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setContentView(R.layout.activity_vertical_capture)

        initViews()
        setupCloseButton()

        if (checkCameraPermission()) {
            startCamera()
        } else {
            requestCameraPermission()
        }
    }

    @SuppressLint("MissingInflatedId")
    private fun initViews() {
        barcodeView = findViewById(R.id.barcode_scanner)
        btnClose = findViewById(R.id.btn_close)
        scanHintImage = findViewById(R.id.scan_hint_image)
        scannerFrame = findViewById(R.id.scanner_frame)

        // Проверяем и устанавливаем изображение явно
        setupHintImage()
    }

    private fun setupHintImage() {
        try {
            // Попробуем разные варианты названий файлов
            val possibleNames = listOf(
                "info_scanner",        // основное имя
                "info_scanner.png",    // с расширением
                "info_scanner.jpg",    // jpg вариант
                "info_scanner.jpeg",   // jpeg вариант
                "info_scanner.webp"    // webp вариант
            )

            var imageFound = false

            for (name in possibleNames) {
                try {
                    val resourceId = resources.getIdentifier(name, "drawable", packageName)
                    if (resourceId != 0) {
                        scanHintImage.setImageResource(resourceId)
                        scanHintImage.visibility = View.VISIBLE
                        scanHintImage.alpha = 0.9f
                        Log.d(TAG, "Изображение найдено: $name")
                        imageFound = true
                        break
                    }
                } catch (e: Exception) {
                    // Продолжаем проверять другие варианты
                }
            }

            if (!imageFound) {
                Log.w(TAG, "Изображение info_scanner не найдено в ресурсах")
                // Создаем временную текстовую подсказку
                createTextHint()
            }

        } catch (e: Exception) {
            Log.e(TAG, "Ошибка установки изображения: ${e.message}")
            createTextHint()
        }
    }

    private fun createTextHint() {
        // Если изображения нет, создаем текстовую подсказку программно
        // или просто скрываем ImageView
        scanHintImage.visibility = View.GONE

        // Можно добавить TextView программно, если нужно
        /*
        val textHint = androidx.appcompat.widget.AppCompatTextView(this).apply {
            text = "Наведите камеру на QR-код"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = android.view.Gravity.CENTER
        }

        (scanHintImage.parent as? android.view.ViewGroup)?.addView(textHint)
        */
    }

    private fun setupCloseButton() {
        btnClose.setOnClickListener {
            finishWithResult(null)
        }
    }

    private fun checkCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestCameraPermission() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.CAMERA),
            CAMERA_PERMISSION_REQUEST
        )
    }

    @SuppressLint("MissingPermission")
    private fun startCamera() {
        if (!checkCameraPermission()) {
            return
        }

        try {
            Log.d(TAG, "Запуск камеры для сканирования QR-кода")

            // Настраиваем BarcodeView для сканирования только QR-кодов
            val formats = listOf(BarcodeFormat.QR_CODE)
            barcodeView.decoderFactory = DefaultDecoderFactory(formats)

            // Настраиваем callback для сканирования
            val callback = object : BarcodeCallback {
                override fun barcodeResult(result: BarcodeResult) {
                    if (isScanning) {
                        Log.d(TAG, "QR-код распознан: ${result.text}")
                        isScanning = false
                        handleScanResult(result.text)
                    }
                }

                override fun possibleResultPoints(resultPoints: MutableList<com.google.zxing.ResultPoint>?) {
                    // Пустая реализация
                }
            }

            barcodeView.decodeContinuous(callback)

            // Запускаем таймер для автоматического завершения
            handler.postDelayed({
                if (isScanning) {
                    Log.d(TAG, "Таймаут сканирования (30 секунд)")
                    handleScanTimeout()
                }
            }, SCAN_TIMEOUT)

            // Запускаем камеру
            barcodeView.resume()

            Log.d(TAG, "Сканер QR-кодов запущен")

        } catch (e: Exception) {
            Log.e(TAG, "Ошибка запуска камеры: ${e.message}", e)
            Toast.makeText(this, "Ошибка камеры", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun handleScanResult(resultText: String) {
        runOnUiThread {
            if (resultText.isNotEmpty() && resultText != lastResult) {
                lastResult = resultText

                Log.d(TAG, "Обработка результата сканирования: $resultText")

                // Визуальная обратная связь - меняем цвет рамки на зеленый
                scannerFrame.setColorFilter(Color.GREEN)

                // Скрываем подсказку с анимацией
                scanHintImage.animate()
                    .alpha(0f)
                    .setDuration(300)
                    .withEndAction {
                        scanHintImage.visibility = View.GONE
                    }
                    .start()

                // Задержка перед возвратом результата
                handler.postDelayed({
                    finishWithResult(resultText)
                }, 500)

            } else {
                Log.d(TAG, "Повторный или пустой результат, продолжаем сканирование")
                // Продолжаем сканирование
                isScanning = true
            }
        }
    }

    private fun handleScanTimeout() {
        if (isScanning) {
            runOnUiThread {
                Log.d(TAG, "QR-код не найден в течение 30 секунд")

                // Визуальная обратная связь - меняем цвет рамки на красный
                scannerFrame.setColorFilter(Color.RED)

                // Автоматическое закрытие через 1 секунду
                handler.postDelayed({
                    finishWithResult(null)
                }, 1000)
            }
        }
    }

    private fun finishWithResult(result: String?) {
        Log.d(TAG, "Завершение с результатом: ${result ?: "null"}")

        val returnIntent = intent.apply {
            putExtra("SCAN_RESULT", result ?: "")
        }
        setResult(RESULT_OK, returnIntent)
        finish()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            CAMERA_PERMISSION_REQUEST -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    Log.d(TAG, "Разрешение на камеру получено")
                    startCamera()
                } else {
                    Log.d(TAG, "Разрешение на камеру отклонено")
                    Toast.makeText(this, "Разрешение на камеру требуется", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Log.d(TAG, "onResume")

        if (checkCameraPermission()) {
            barcodeView.resume()
            isScanning = true
            // Сбрасываем цвет рамки при возобновлении
            scannerFrame.clearColorFilter()
            // Показываем подсказку
            scanHintImage.visibility = View.VISIBLE
            scanHintImage.alpha = 0.9f
        }
    }

    override fun onPause() {
        super.onPause()
        Log.d(TAG, "onPause")

        barcodeView.pause()
        isScanning = false
        handler.removeCallbacksAndMessages(null)
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "onDestroy")

        barcodeView.stopDecoding()
        handler.removeCallbacksAndMessages(null)
    }
}