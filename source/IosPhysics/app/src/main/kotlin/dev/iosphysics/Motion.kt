package dev.iosphysics

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import kotlin.math.abs

/**
 * Скалярная пружина с НЕПРЕРЫВНОЙ скоростью. Смена [target] на лету не сбрасывает x и v —
 * это и есть прерываемость: развернул жест посреди анимации -> пружина плавно «переезжает».
 * Интегратор: полунеявный Эйлер, подшаг 1/480 с (устойчив при ω до ~100 рад/с).
 */
class Spring1D(var spec: SpringSpec, start: Double = 0.0) {
    var x = start; private set
    var v = 0.0; private set
    var target = start

    fun snap(value: Double) { x = value; v = 0.0; target = value }
    fun kick(velocity: Double) { v += velocity }

    fun step(dtSec: Double) {
        val w = spec.omega
        val k = w * w
        val c = 2.0 * spec.dampingRatio * w
        var left = dtSec.coerceIn(0.0, MAX_DT)
        while (left > 1e-9) {
            val h = if (left < SUB) left else SUB
            v += (-k * (x - target) - c * v) * h
            x += v * h
            left -= h
        }
    }

    val settled: Boolean get() = abs(x - target) < 1e-3 && abs(v) < 2e-2

    private companion object {
        const val SUB = 1.0 / 480.0
        const val MAX_DT = 0.05
    }
}

/**
 * Единый прогресс перехода (0 = окно на весь экран, 1 = карточка/иконка).
 * Источник — масштаб лиша окна из SurfaceControl.Transaction.setMatrix (его пишет Flutter/Rust-бэкенд лаунчера),
 * поэтому не зависит от обфускации и от того, кто именно анимирует.
 * Из него же выводятся blur, скругление, dim — все эффекты синхронны и считаются от одного числа.
 */
object Motion {
    @Volatile var enabled = true
    @Volatile var hyper = Config.HYPER_DEFAULT; private set

    private val spring = Spring1D(Ios.progressSpec(Config.HYPER_DEFAULT))
    private var lastNs = 0L
    private var raw = 0f
    @Volatile private var lastSampleMs = 0L
    private var errors = 0
    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile var tailRunning = false; private set

    /** Сглаженный прогресс с перелётом (для blur/скруглений). */
    val progress: Float get() = synchronized(this) { spring.x.toFloat() }.coerceIn(-0.02f, 1.12f)
    /** Скорость прогресса, ед./с (+ = к карточке/иконке, т.е. закрытие). */
    val rate: Float get() = synchronized(this) { spring.v.toFloat() }
    /** Он же, зажатый в 0..1. */
    val unit: Float get() = progress.coerceIn(0f, 1f)

    fun active(): Boolean = enabled && SystemClock.uptimeMillis() - lastSampleMs < ACTIVE_MS
    /** Идёт переход: либо источник рисует кадры, либо доигрывает наш «хвост». Вне этого эффекты НЕ трогаем. */
    fun driving(): Boolean = active() || tailRunning

    fun applyHyper(on: Boolean) {
        hyper = on
        synchronized(this) { spring.spec = Ios.progressSpec(on) }
    }

    /** Вызывается из хука setMatrix. [scale] — масштаб лиша (1 = на весь экран). */
    fun feed(scale: Float) {
        if (!enabled) return
        val r = ((1f - scale) / (1f - Config.SCALE_MIN)).coerceIn(0f, 1f)
        val now = System.nanoTime()
        synchronized(this) {
            val sinceMs = (now - lastNs) / 1_000_000.0
            // в одном кадре приходит несколько лишов (окно, лаунчер, обои): доминирует тот, что «дальше» ушёл
            if (lastNs != 0L && sinceMs < SAME_FRAME_MS && r < raw) return
            val dt = (now - lastNs) / 1e9
            if (Config.DIRECTIONAL_PROGRESS && !hyper) pickDirectional(r)
            if (lastNs == 0L || dt > SNAP_GAP_S) {
                spring.snap(r.toDouble())
            } else {
                spring.target = r.toDouble()
                spring.step(dt)
            }
            lastNs = now
            raw = r
            lastSampleMs = SystemClock.uptimeMillis()
        }
    }

    /** r растёт -> закрытие (к иконке), падает -> открытие. Порог 0.002 гасит шум; у иконки (r>0.6) включаем «посадку» 0.72. Вызывать под lock. */
    private fun pickDirectional(r: Float) {
        val d = r - raw
        if (kotlin.math.abs(d) < 0.002f) return
        spring.spec = when {
            d < 0f -> Ios.PROGRESS_IOS26_OPEN
            r > 0.6f -> Ios.PROGRESS_IOS26_LAND
            else -> Ios.PROGRESS_IOS26_CLOSE
        }
    }

    /**
     * «Хвост»: после последнего setMatrix пружина ещё не успокоилась (перелёт). Раз в кадр
     * досчитываем её и отдаём значение [apply]. Выполняется на main looper, самоостанавливается.
     */
    fun startTail(apply: (Float) -> Unit, end: () -> Unit = {}) {
        if (!enabled || !Config.TAIL_TICK) return
        main.post {
            if (tailRunning) return@post
            tailRunning = true
            val t0 = SystemClock.uptimeMillis()
            val cb = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    var again = false
                    try {
                        val idle = SystemClock.uptimeMillis() - lastSampleMs
                        if (idle >= TAIL_START_IDLE_MS) {
                            synchronized(this@Motion) {
                                val dt = (System.nanoTime() - lastNs) / 1e9
                                spring.step(dt.coerceAtMost(1.0 / 30))
                                lastNs = System.nanoTime()
                                again = !spring.settled
                            }
                            apply(progress)
                        } else {
                            again = true // источник ещё рисует — ждём
                        }
                        if (SystemClock.uptimeMillis() - t0 > TAIL_MAX_MS) again = false
                    } catch (t: Throwable) {
                        fail("tail", t); again = false
                    }
                    if (again && enabled) Choreographer.getInstance().postFrameCallback(this)
                    else {
                        tailRunning = false
                        try { end() } catch (t: Throwable) { fail("tail.end", t) }
                    }
                }
            }
            Choreographer.getInstance().postFrameCallback(cb)
        }
    }

    /** Любое исключение в наших хуках не должно ломать лаунчер: 5 ошибок -> всё выключаем до перезапуска процесса. */
    fun fail(where: String, t: Throwable) {
        log("ERR[$where] ${t.javaClass.simpleName}: ${t.message}")
        if (++errors >= MAX_ERRORS) {
            enabled = false
            log("Motion disabled after $errors errors (fallback: stock animations)")
        }
    }

    private const val ACTIVE_MS = 140L
    private const val SAME_FRAME_MS = 4.0
    private const val SNAP_GAP_S = 0.25
    private const val TAIL_START_IDLE_MS = 24L
    private const val TAIL_MAX_MS = 900L
    private const val MAX_ERRORS = 5
}

/** Пружинный «драйвер» для view-анимаций (liquid glass и т.п.): прерываемый, без ValueAnimator. */
class SpringDriver(private val onValue: (Float) -> Unit, private val onEnd: ((Float) -> Unit)? = null) {
    private val s = Spring1D(Ios.FOLDER_OPEN)
    private var last = 0L
    private var running = false
    val value: Float get() = s.x.toFloat()

    fun animateTo(target: Float, spec: SpringSpec) {
        s.spec = spec
        s.target = target.toDouble()
        if (running) return
        running = true
        last = 0L
        Choreographer.getInstance().postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(t: Long) {
                val dt = if (last == 0L) 1.0 / 120 else (t - last) / 1e9
                last = t
                s.step(dt)
                onValue(value)
                if (s.settled) {
                    s.snap(s.target)
                    running = false
                    onValue(value)
                    onEnd?.invoke(value)
                } else Choreographer.getInstance().postFrameCallback(this)
            }
        })
    }

    fun snap(v: Float) { s.snap(v.toDouble()); onValue(v) }
}
