package dev.iosphysics

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.view.ViewConfiguration
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Хуки только на классы фреймворка (PathInterpolator, ValueAnimator...) — их имена НЕ обфусцируются,
 * поэтому работает без знания внутренностей com.mi.android.globallauncher.
 *
 * Идея: лаунчер всё равно создаёт Material-кривые (EMPHASIZED, STANDARD, FAST_OUT_SLOW_IN...).
 * Мы запоминаем их контрольные точки, а в ValueAnimator.setInterpolator подменяем «замедляющие»
 * кривые на SpringInterpolator и подгоняем длительность под время успокоения пружины.
 */
object CurveHooks {

    private val curves: MutableMap<PathInterpolator, FloatArray> =
        Collections.synchronizedMap(WeakHashMap())
    private val springs = HashMap<SpringSpec, SpringInterpolator>()
    private val busy = object : ThreadLocal<Boolean>() {
        override fun initialValue() = false
    }

    private fun spring(spec: SpringSpec): SpringInterpolator =
        synchronized(springs) { springs.getOrPut(spec) { SpringInterpolator(spec) } }

    fun install(lp: XC_LoadPackage.LoadPackageParam) {
        // 1) запоминаем контрольные точки каждого PathInterpolator(x1,y1,x2,y2)
        XposedBridge.hookAllConstructors(PathInterpolator::class.java, object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                val a = p.args
                if (a.size == 4 && a.all { it is Float }) {
                    val c = floatArrayOf(a[0] as Float, a[1] as Float, a[2] as Float, a[3] as Float)
                    curves[p.thisObject as PathInterpolator] = c
                    if (Config.LOG_CURVES) {
                        log("PathInterpolator(${c.joinToString(", ")}) <- ${caller()}")
                    }
                }
            }
        })

        if (Config.ENABLE_CURVE_REPLACE) {
            val setInterp = object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val src = p.args[0] as? TimeInterpolator ?: return
                    val spec = specFor(src) ?: return
                    val self = p.thisObject
                    if (self is ObjectAnimator && self.propertyName in Config.SKIP_PROPERTIES) return
                    if (self is ValueAnimator) {
                        val d = self.duration
                        if (d !in Config.MIN_DURATION_MS..Config.MAX_DURATION_MS) return
                        val si = spring(spec)
                        p.args[0] = si
                        guarded { self.duration = si.durationMs }
                        if (Config.LOG_CURVES) log("  -> spring ${spec} dur=${si.durationMs}ms")
                    } else {
                        p.args[0] = spring(spec) // AnimatorSet: длительность подгонят дочерние
                    }
                }
            }
            XposedHelpers.findAndHookMethod(
                ValueAnimator::class.java, "setInterpolator", TimeInterpolator::class.java, setInterp
            )
            XposedHelpers.findAndHookMethod(
                AnimatorSet::class.java, "setInterpolator", TimeInterpolator::class.java, setInterp
            )

            // если лаунчер задаёт длительность ПОСЛЕ интерполятора — подменяем и её
            XposedHelpers.findAndHookMethod(
                ValueAnimator::class.java, "setDuration", Long::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (busy.get() == true) return
                        val a = p.thisObject as ValueAnimator
                        val ip = a.interpolator as? SpringInterpolator ?: return
                        val d = p.args[0] as Long
                        if (d in Config.MIN_DURATION_MS..Config.MAX_DURATION_MS) p.args[0] = ip.durationMs
                    }
                }
            )
        }

        // 2) iOS-подобная инерция скролла (длиннее глиссада)
        try {
            XposedHelpers.findAndHookMethod(
                ViewConfiguration::class.java, "getScrollFriction",
                XC_MethodReplacement.returnConstant(Config.SCROLL_FRICTION)
            )
        } catch (t: Throwable) {
            log("getScrollFriction hook failed: $t")
        }
    }

    private fun specFor(src: TimeInterpolator): SpringSpec? = when {
        src is PathInterpolator -> curves[src]?.let(::classify)
        src is DecelerateInterpolator || src is AccelerateDecelerateInterpolator -> Ios.OPEN
        src.javaClass.name.let {
            it.endsWith("FastOutSlowInInterpolator") || it.endsWith("LinearOutSlowInInterpolator")
        } -> Ios.OPEN
        else -> null
    }

    /** y2 ≈ 1  =>  кривая «приезжает» к цели (decelerate / standard / emphasized) -> пружина. */
    private fun classify(c: FloatArray): SpringSpec? {
        val linear = abs(c[0] - c[1]) < 0.01f && abs(c[2] - c[3]) < 0.01f
        if (linear) return null
        return if (c[3] >= 0.95f) Ios.OPEN else null   // accelerate-кривые (y2 < 0.5) не трогаем
    }

    private inline fun guarded(block: () -> Unit) {
        busy.set(true)
        try { block() } finally { busy.set(false) }
    }

    private fun caller(): String {
        val skip = listOf("android.", "java.", "javax.", "de.robv.", "dev.iosphysics", "LSPHooker", "com.android.internal", "libcore.", "dalvik.", "kotlin.")
        return Throwable().stackTrace.firstOrNull { f -> skip.none { f.className.startsWith(it) } }
            ?.let { "${it.className}.${it.methodName}:${it.lineNumber}" } ?: "?"
    }
}

fun log(msg: String) = XposedBridge.log("[${Config.TAG}] $msg")
