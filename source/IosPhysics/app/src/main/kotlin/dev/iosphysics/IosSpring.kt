package dev.iosphysics

import android.view.animation.Interpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Пружина в терминах SwiftUI: response (период, сек) + dampingFraction. Масса = 1.
 *   stiffness = (2π / response)²          — то же, что SpringForce.setStiffness()
 *   dampingRatio = dampingFraction        — то же, что SpringForce.setDampingRatio()
 * Это точное соответствие, поэтому значения легко переносятся между iOS и Android.
 *
 * velocity — начальная скорость в долях пути в секунду (1.0 = «весь путь за секунду»).
 */
data class SpringSpec(val response: Float, val dampingRatio: Float, val velocity: Float = 0f) {
    val omega: Double get() = 2.0 * PI / response
    val stiffness: Float get() = (omega * omega).toFloat()
    val dampingCoefficient: Float get() = (2.0 * dampingRatio * omega).toFloat()
}

/** Готовые профили. Это МОИ подобранные приближения к «ощущению» iOS, а не официальные значения Apple. */
object Ios {
    val OPEN = SpringSpec(0.44f, 0.88f)          // иконка -> окно, стандартный переход
    val CLOSE = SpringSpec(0.40f, 0.92f)         // окно -> иконка
    val RELEASE = SpringSpec(0.46f, 0.80f)       // отпускание жеста свайпа вверх (лёгкий «живой» перелёт)
    val FOLDER_OPEN = SpringSpec(0.42f, 0.80f)
    val FOLDER_CLOSE = SpringSpec(0.36f, 0.90f)
    val RECENTS = SpringSpec(0.50f, 0.86f)

    // Единый прогресс 0..1 (scale / blur / скругления). Чуть быстрее оконной пружины, чтобы эффекты «догоняли» окно.
    val PROGRESS_IOS = SpringSpec(0.22f, 0.86f)     // почти без перелёта
    val PROGRESS_HYPER = SpringSpec(0.28f, 0.60f)   // заметный перелёт ~9 % + 1 затухающее колебание
    // Эталон HyperSpring, Genie.IOS26_*: открытие response 0.25 / damping 1.0; закрытие 0.24 / 1.0, «посадка» на иконку 0.72
    val PROGRESS_IOS26_OPEN = SpringSpec(0.25f, 1.0f)
    val PROGRESS_IOS26_CLOSE = SpringSpec(0.24f, 1.0f)
    val PROGRESS_IOS26_LAND = SpringSpec(0.24f, 0.72f)

    fun progressSpec(hyper: Boolean) = if (hyper) PROGRESS_HYPER else PROGRESS_IOS

    /** CSS-подобные cubic-bezier (x1, y1, x2, y2) для мест, где пружину поставить нельзя. */
    val BEZIER_OPEN = floatArrayOf(0.22f, 1.00f, 0.36f, 1.00f)   // ≈ критически демпфированная пружина
    val BEZIER_CLOSE = floatArrayOf(0.32f, 0.72f, 0.00f, 1.00f)
    val BEZIER_EASE_IN_OUT = floatArrayOf(0.42f, 0.00f, 0.58f, 1.00f)  // UIView.AnimationCurve.easeInOut

    /** UIScrollView.DecelerationRate.normal. */
    const val DECELERATION_RATE = 0.998f

    /**
     * Проекция инерции по формуле Apple (WWDC 2018 «Designing Fluid Interfaces»):
     * куда «долетит» палец при скорости [velocityPxPerSec] с учётом iOS-замедления.
     * Результат в px. Используйте как целевую точку для snap-решения (домой / недавние).
     */
    fun project(velocityPxPerSec: Float): Float =
        (velocityPxPerSec / 1000f) * DECELERATION_RATE / (1f - DECELERATION_RATE)
}

/**
 * Настоящее аналитическое решение затухающего осциллятора как TimeInterpolator.
 * input 0..1  ->  позиция 0 -> 1 (с перелётом при dampingRatio < 1).
 * Длительность подбирается автоматически: [durationMs] — момент, когда пружина «успокоилась».
 */
class SpringInterpolator(val spec: SpringSpec) : Interpolator {

    private val w = spec.omega
    private val z = spec.dampingRatio.toDouble()
    private val v0 = spec.velocity.toDouble()

    val settleSeconds: Float
    val durationMs: Long get() = (settleSeconds * 1000f).toLong()

    init {
        var last = 0.0
        var t = 0.0
        while (t < 4.0) {
            if (abs(displacement(t)) > EPS) last = t
            t += 1.0 / 240.0
        }
        settleSeconds = (last + 1.0 / 60.0).toFloat().coerceIn(0.20f, 2.5f)
    }

    /** Остаточное расстояние до цели: 1 в t=0, -> 0 при t -> ∞. */
    private fun displacement(t: Double): Double = when {
        z < 1.0 - 1e-4 -> {
            val wd = w * sqrt(1.0 - z * z)
            exp(-z * w * t) * (cos(wd * t) + ((z * w - v0) / wd) * sin(wd * t))
        }
        z <= 1.0 + 1e-4 -> exp(-w * t) * (1.0 + (w - v0) * t)
        else -> {
            val s = sqrt(z * z - 1.0)
            val r1 = -w * (z - s)
            val r2 = -w * (z + s)
            val c2 = (-v0 - r1) / (r2 - r1)
            val c1 = 1.0 - c2
            c1 * exp(r1 * t) + c2 * exp(r2 * t)
        }
    }

    override fun getInterpolation(input: Float): Float {
        if (input <= 0f) return 0f
        if (input >= 1f) return 1f
        return (1.0 - displacement(input * settleSeconds.toDouble())).toFloat()
    }

    private companion object {
        const val EPS = 0.002
    }
}
