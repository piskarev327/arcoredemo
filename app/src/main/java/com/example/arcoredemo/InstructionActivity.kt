package com.example.arcoredemo

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class InstructionActivity : AppCompatActivity() {

    private lateinit var btnClose: ImageButton
    private lateinit var btnPrev: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var ivInstruction: ImageView
    private lateinit var tvDescription: TextView
    private lateinit var indicatorLayout: LinearLayout

    private val instructions = listOf(
        InstructionSlide(
            "При хорошем освещении положите книгу " +
                    "на стол и откройте любую страницу с " +
                    "гербом ",
            R.drawable.foto1
        ),
        InstructionSlide(
            "Наведите свой телефон на QR-код " +
                    "рядом с выбранным гербом и " +
                    "отсканируйте этот код ",
            R.drawable.foto2
        ),
        InstructionSlide(
            "Наведите свой телефон на страницу с " +
                    "гербом и дождитесь надписи «Плоскость " +
                    "загружена»",
            R.drawable.foto3
        ),
        InstructionSlide(
            "Увидев надпись «Плоскость загружена», " +
                    "коснитесь экрана своего телефона " +
                    "пальцем ",
            R.drawable.foto4
        ),
        InstructionSlide(
            "После того, как вы коснулись экрана, на " +
                    "нем появятся 3D-элементы выбранного " +
                    "герба ",
            R.drawable.foto5
        ),
        InstructionSlide(
            "3D-элементы каждого герба смотрим по очереди, переключая их между собой " +
                    "стрелками ",
            R.drawable.foto6
        ),
        InstructionSlide(
            "Каждый 3D-элемент можно повернуть, " +
                    " увеличить или передвинуть с помощью " +
                    " двух пальцев",
            R.drawable.foto7
        ),
        InstructionSlide(
            "Также можно посмотреть каждый 3D-элемент в другом режиме – в плеере, " +
                    "без плоскости ",
            R.drawable.foto8
        ),
        InstructionSlide(
            "Для перехода в режим плеера нажмите " +
                    "переключатель AR/3D в нижней части " +
                    "экрана",
            R.drawable.foto9
        ),
        InstructionSlide(
            "Здесь каждый 3D-элемент тоже можно вращать (одним пальцем) и увеличивать",
            R.drawable.foto10
        ),
        InstructionSlide(
            "А эта кнопка позволит вам вернуть 3D-элемент в его исходное положение ",
            R.drawable.foto11
        ),
        InstructionSlide(
            "Изучив элементы одного герба, можно " +
                    "выбрать другой – просто пересканируйте " + "код ",
            R.drawable.foto12
        )
    )

    private var currentSlide = 0
    private val totalSlides = instructions.size

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_instruction)

        initializeViews()
        setupClickListeners()
        updateSlide()
        createIndicators()
    }

    private fun initializeViews() {
        btnClose = findViewById(R.id.btnClose)
        btnPrev = findViewById(R.id.btnPrev)
        btnNext = findViewById(R.id.btnNext)
        ivInstruction = findViewById(R.id.ivInstruction)
        tvDescription = findViewById(R.id.tvDescription)
        indicatorLayout = findViewById(R.id.indicatorLayout)
    }

    private fun setupClickListeners() {
        btnClose.setOnClickListener {
            finish()
        }

        btnPrev.setOnClickListener {
            if (currentSlide > 0) {
                currentSlide--
                updateSlide()
            }
        }

        btnNext.setOnClickListener {
            if (currentSlide < totalSlides - 1) {
                currentSlide++
                updateSlide()
            } else {
                finish()
            }
        }
    }

    private fun updateSlide() {
        val instruction = instructions[currentSlide]

        tvDescription.text = instruction.description
        ivInstruction.setImageResource(instruction.imageRes)

        btnPrev.visibility = if (currentSlide == 0) View.INVISIBLE else View.VISIBLE
        btnClose.visibility = View.VISIBLE

        if (currentSlide == totalSlides - 1) {
            btnNext.setImageResource(R.drawable.ic_done)
        } else {
            btnNext.setImageResource(R.drawable.ic_next)
        }

        updateIndicators()
    }

    private fun createIndicators() {
        indicatorLayout.removeAllViews()

        for (i in 0 until totalSlides) {
            val indicator = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    resources.getDimensionPixelSize(R.dimen.indicator_size),
                    resources.getDimensionPixelSize(R.dimen.indicator_size)
                ).apply {
                    setMargins(
                        resources.getDimensionPixelSize(R.dimen.indicator_margin),
                        0,
                        resources.getDimensionPixelSize(R.dimen.indicator_margin),
                        0
                    )
                }
                setImageResource(R.drawable.indicator_default)
            }
            indicatorLayout.addView(indicator)
        }

        updateIndicators()
    }

    private fun updateIndicators() {
        for (i in 0 until indicatorLayout.childCount) {
            val indicator = indicatorLayout.getChildAt(i) as ImageView
            if (i == currentSlide) {
                indicator.setImageResource(R.drawable.indicator_active)
                indicator.setColorFilter(ContextCompat.getColor(this, android.R.color.black))
            } else {
                indicator.setImageResource(R.drawable.indicator_default)
                indicator.setColorFilter(ContextCompat.getColor(this, android.R.color.darker_gray))
            }
        }
    }

    data class InstructionSlide(
        val description: String,
        val imageRes: Int
    )
}