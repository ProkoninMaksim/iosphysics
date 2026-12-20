package dev.iosphysics

import android.content.res.Resources
import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Лаунчер HyperOS 4 — Flutter + Rust: PathInterpolator / SpringForce там не используются, поэтому
 * физику окон Java-хуками не перехватить. Но ЛЮБОЙ переход в итоге пишется в SurfaceControl.Transaction
 * (setMatrix / setCornerRadius / setBackgroundBlurRadius). Это платформенный API — стабильные имена.
 * Здесь: единый прогресс из scale лиша -> blur + скругление + «хвост» с перелётом после последнего кадра.
 * Позиция/масштаб окна остаются родными (не трогаем -> нет разрыва геометрии и тормозов жеста).
 */
object TransactionHooks {

    private class Leash(val sc: WeakReference<Any>) {
        @Volatile var scale = 1f
        @Volatile var ms = 0L
    }

    private val leashes: MutableMap<Any, Leash> = Collections.synchronizedMap(WeakHashMap())
    @Volatile private var topLeash: WeakReference<Any>? = null
    @Volatile private var blurSc: WeakReference<Any>? = null
    @Volatile private var lastOrigBlur = 0
    @Volatile private var txnClass: Class<*>? = null
    private val reentry = object : ThreadLocal<Boolean>() { override fun initialValue() = false }
    private val density: Float get() = Resources.getSystem().displayMetrics.density

    private var nMatrix = 0
    private var lastStat = 0L

    fun install(lp: XC_LoadPackage.LoadPackageParam) {
        val cls = XposedHelpers.findClass("android.view.SurfaceControl\$Transaction", lp.classLoader)
        txnClass = cls
        Motion.applyHyper(Config.HYPER_DEFAULT && !propIs("sys.iosphysics.hyper", "0"))

        // --- scale лиша = источник единого прогресса ---
        XposedBridge.hookAllMethods(cls, "setMatrix", object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (!Motion.enabled) return
                try {
                    val a = p.args
                    if (a.size != 5 || a[0] == null) return
                    val dsdx = (a[1] as? Float) ?: return
                    val dtdx = (a[2] as? Float) ?: return
                    val s = hypot(dsdx, dtdx)
                    if (s < Config.SCALE_MIN * 0.5f || s > 0.999f) return
                    Motion.feed(s)
                    val sc = a[0]!!
                    val l = leashes.getOrPut(sc) { Leash(WeakReference(sc)) }
                    l.scale = s; l.ms = SystemClock.uptimeMillis()
                    topLeash = l.sc
                    stat()
                } catch (t: Throwable) { Motion.fail("matrix.before", t) }
            }

            override fun afterHookedMethod(p: MethodHookParam) {
                if (!Motion.enabled || !Config.OVERRIDE_CORNER || reentry.get() == true) return
                try {
                    val sc = p.args.getOrNull(0) ?: return
                    val l = leashes[sc] ?: return
                    if (!Motion.driving() || SystemClock.uptimeMillis() - l.ms > 60) return
                    setCorner(p.thisObject, sc, cornerLocalPx(l.scale))
                    Motion.startTail({ pr -> tail(pr) }, { restore() })
                } catch (t: Throwable) { Motion.fail("matrix.after", t) }
            }
        })

        // --- скругление: подменяем на «экранный» радиус, зависящий от прогресса ---
        if (Config.OVERRIDE_CORNER) {
            XposedBridge.hookAllMethods(cls, "setCornerRadius", object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!Motion.enabled || reentry.get() == true) return
                    try {
                        val sc = p.args.getOrNull(0) ?: return
                        val l = leashes[sc] ?: return
                        if (!Motion.driving()) return
                        if (p.args.size == 2 && p.args[1] is Float) p.args[1] = cornerLocalPx(l.scale)
                    } catch (t: Throwable) { Motion.fail("corner", t) }
                }
            })
        }

        // --- blur: от единого прогресса, а при его отсутствии — обычный gain-ремап ---
        XposedBridge.hookAllMethods(cls, "setBackgroundBlurRadius", object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (!Motion.enabled || !Config.ENABLE_BLUR_REMAP || reentry.get() == true) return
                try {
                    if (p.args.size != 2) return
                    val orig = p.args[1] as? Int ?: return
                    p.args[0]?.let { blurSc = WeakReference(it) }
                    lastOrigBlur = orig
                    p.args[1] = blurFor(orig)
                } catch (t: Throwable) { Motion.fail("blur", t) }
            }
        })
        log("TransactionHooks installed in ${lp.packageName} hyper=${Motion.hyper}")
    }

    // ---------- формулы эффектов (всё от Motion.progress) ----------

    private fun cornerLocalPx(scale: Float): Float {
        val u = easeOut(Motion.progress.coerceIn(0f, 1f))
        val screenDp = Config.CORNER_FULL_DP + (Config.CORNER_CARD_DP - Config.CORNER_FULL_DP) * u
        // радиус в setCornerRadius задаётся в локальных координатах лиша и масштабируется вместе с ним
        val local = screenDp * density / scale.coerceAtLeast(0.1f)
        return local.coerceAtMost(Config.CORNER_MAX_LOCAL_PX)
    }

    private fun blurFor(orig: Int): Int {
        // вне перехода (дом, шторка, статичные недавние) — только gain-ремап запрошенного лаунчером радиуса
        if (!Motion.driving()) return Config.remapBlur(orig)
        val pr = Motion.progress.coerceIn(0f, 1.12f)
        val k = if (Config.BLUR_AT_SMALL) pr else (1f - pr)
        return (Config.BLUR_MAX_PX * smooth(k)).roundToInt().coerceIn(0, (Config.BLUR_MAX_PX * 1.12f).toInt())
    }

    private fun easeOut(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
    private fun smooth(x: Float): Float { val t = x.coerceIn(0f, 1.12f); return if (t >= 1f) t else t * t * (3f - 2f * t) }

    // ---------- «хвост» после последнего кадра источника ----------

    private fun tail(pr: Float) {
        val cls = txnClass ?: return
        val sc = topLeash?.get()
        val l = sc?.let { leashes[it] }
        if (sc == null || l == null || !isValid(sc)) return
        val txn = XposedHelpers.newInstance(cls)
        reentry.set(true)
        try {
            if (Config.OVERRIDE_CORNER) setCorner(txn, sc, cornerLocalPx(l.scale))
            val b = blurSc?.get()
            if (b != null && isValid(b) && Config.ENABLE_BLUR_REMAP) {
                XposedHelpers.callMethod(txn, "setBackgroundBlurRadius", b, blurFor(lastOrigBlur))
            }
            XposedHelpers.callMethod(txn, "apply")
        } finally {
            reentry.set(false)
            try { XposedHelpers.callMethod(txn, "close") } catch (_: Throwable) {}
        }
    }

    /** Конец хвоста: вернуть blur к тому, что запросил сам лаунчер (иначе максимум «залипнет» на главном экране). */
    private fun restore() {
        val cls = txnClass ?: return
        val b = blurSc?.get() ?: return
        if (!isValid(b) || !Config.ENABLE_BLUR_REMAP) return
        val txn = XposedHelpers.newInstance(cls)
        reentry.set(true)
        try {
            XposedHelpers.callMethod(txn, "setBackgroundBlurRadius", b, Config.remapBlur(lastOrigBlur))
            XposedHelpers.callMethod(txn, "apply")
        } finally {
            reentry.set(false)
            try { XposedHelpers.callMethod(txn, "close") } catch (_: Throwable) {}
        }
    }

    private fun setCorner(txn: Any, sc: Any, px: Float) {
        reentry.set(true)
        try { XposedHelpers.callMethod(txn, "setCornerRadius", sc, px) } finally { reentry.set(false) }
    }

    private fun isValid(sc: Any): Boolean = try {
        XposedHelpers.callMethod(sc, "isValid") as? Boolean ?: false
    } catch (_: Throwable) { false }

    private fun propIs(key: String, v: String): Boolean = try {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java)
            .invoke(null, key, "") == v
    } catch (_: Throwable) { false }

    /** Раз в 5 с: сколько setMatrix прошло — чтобы по логу видеть, что Flutter-переходы реально идут через хук. */
    private fun stat() {
        nMatrix++
        if (!Config.LOG_LEASH) return
        val now = SystemClock.uptimeMillis()
        if (now - lastStat > 5000) {
            log("setMatrix calls=$nMatrix progress=${"%.2f".format(Motion.progress)} hyper=${Motion.hyper}")
            lastStat = now
        }
    }
}
