package dev.iosphysics

import android.view.SurfaceControl
import android.view.Window
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * Усиление/нормализация blur-behind. Launcher3 (BaseDepthController) и SystemUI гонят радиус
 * через SurfaceControl.Transaction.setBackgroundBlurRadius и Window.setBackgroundBlurRadius —
 * это платформенные методы, их имена не обфусцируются.
 */
object BlurHooks {
    fun install(lp: XC_LoadPackage.LoadPackageParam, skipTransaction: Boolean = false) {
        if (!Config.ENABLE_BLUR_REMAP) return

        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                val i = p.args.lastIndex
                val r = p.args[i] as? Int ?: return
                p.args[i] = Config.remapBlur(r)
            }
        }

        if (!skipTransaction) try {
            XposedHelpers.findAndHookMethod(
                "android.view.SurfaceControl\$Transaction", lp.classLoader,
                "setBackgroundBlurRadius", SurfaceControl::class.java, Int::class.javaPrimitiveType, hook
            )
            log("hooked Transaction.setBackgroundBlurRadius in ${lp.packageName}")
        } catch (t: Throwable) {
            log("Transaction.setBackgroundBlurRadius not found: $t")
        }
        try {
            XposedHelpers.findAndHookMethod(
                Window::class.java, "setBackgroundBlurRadius", Int::class.javaPrimitiveType, hook
            )
            log("hooked Window.setBackgroundBlurRadius in ${lp.packageName}")
        } catch (t: Throwable) {
            log("Window.setBackgroundBlurRadius not found: $t")
        }
    }
}
