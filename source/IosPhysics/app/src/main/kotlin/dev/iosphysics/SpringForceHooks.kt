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

    fun install(lp: XC_LoadPackage.LoadPackageParam) {
        System.loadLibrary("dexkit")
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
                                p.args[0] = Config.remapStiffness(p.args[0] as Float)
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
                                p.args[0] = Config.remapDamping(p.args[0] as Float)
                            }
                        })
                        log("hooked ${m.className}.${m.methodName} (damping)")
                    }
                }
            }

            probe(bridge)
        }
    }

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
