package dev.iosphysics

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import org.luckypray.dexkit.DexKitBridge

/**
 * Находит в (возможно обфусцированном) APK лаунчера методы androidx.dynamicanimation.SpringForce
 * по неизменяемым строкам исключений и подменяет stiffness / dampingRatio на «айосные».
 *
 * В AOSP Launcher3 по этой пружине летит RectFSpringAnim (иконка -> окно), поэтому это основной
 * рычаг для морфинга. Стартовая скорость (инерция жеста) остаётся родной — её задаёт лаунчер.
 */
object SpringForceHooks {

    private const val STR_STIFFNESS = "Spring stiffness constant must be positive."
    private const val STR_DAMPING = "Damping ratio must be non-negative"

    fun install(lp: XC_LoadPackage.LoadPackageParam, blend: Float = 1f) {
        try { System.loadLibrary("dexkit") } catch (t: Throwable) { log("libdexkit load failed: $t"); return }
        DexKitBridge.create(lp.appInfo.sourceDir).use { bridge ->

            val stiff = bridge.findMethod { matcher { usingStrings(STR_STIFFNESS) } }
            val damp = bridge.findMethod { matcher { usingStrings(STR_DAMPING) } }
            log("DexKit: setStiffness candidates=${stiff.size}, setDampingRatio candidates=${damp.size}")

            if (Config.ENABLE_SPRINGFORCE_REMAP) {
                stiff.forEach { m ->
                    val method = m.getMethodInstance(lp.classLoader)
                    if (method.parameterTypes.size == 1 && method.parameterTypes[0] == Float::class.javaPrimitiveType) {
                        XposedBridge.hookMethod(method, object : XC_MethodHook() {
                            override fun beforeHookedMethod(p: MethodHookParam) {
                                p.args[0] = remapSafe(p.args[0] as Float, blend, true)
                            }
                        })
                        log("hooked ${m.className}.${m.methodName} (stiffness)")
                    }
                }
                damp.forEach { m ->
                    val method = m.getMethodInstance(lp.classLoader)
                    if (method.parameterTypes.size == 1 && method.parameterTypes[0] == Float::class.javaPrimitiveType) {
                        XposedBridge.hookMethod(method, object : XC_MethodHook() {
                            override fun beforeHookedMethod(p: MethodHookParam) {
                                p.args[0] = remapSafe(p.args[0] as Float, blend, false)
                            }
                        })
                        log("hooked ${m.className}.${m.methodName} (damping)")
                    }
                }
            }

            if (lp.packageName == Config.LAUNCHER) probe(bridge)
        }
    }

    /** Фолбэк: подозрительные значения (NaN, <=0, «жёсткие» >5000 / пружины-пулемёты) возвращаем как есть. */
    private fun remapSafe(v: Float, blend: Float, stiffness: Boolean): Float = try {
        if (!Motion.enabled || v.isNaN() || v <= 0f && stiffness) v
        else if (stiffness) { if (v > 5000f) v else Config.remapStiffness(v, blend) }
        else if (v > 1.5f) v else Config.remapDamping(v, blend)
    } catch (_: Throwable) { v }

    /**
     * Диагностика: печатает в лог реальные (обфусцированные) имена по строкам.
     * Добавьте свои строки, найденные в JADX, чтобы получить точные имена из ВАШЕГО APK.
     */
    private fun probe(bridge: DexKitBridge) {
        val probes = mapOf(
            "folder" to listOf("Folder"),
            "recents" to listOf("RecentsView"),
        )
        for ((label, strings) in probes) {
            try {
                val found = bridge.findClass { matcher { usingStrings(*strings.toTypedArray()) } }
                log("probe[$label] -> " + found.take(8).joinToString { it.name })
            } catch (t: Throwable) {
                log("probe[$label] failed: $t")
            }
        }
    }
}
