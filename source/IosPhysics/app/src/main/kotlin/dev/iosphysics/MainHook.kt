package dev.iosphysics

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage

class MainHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lp: XC_LoadPackage.LoadPackageParam) {
        if (lp.packageName != Config.LAUNCHER && lp.packageName != Config.SYSTEMUI) return
        if (lp.processName != lp.packageName) return   // только главный процесс
        if (killSwitchOn()) {                          // аварийный выключатель из KSU-модуля
            log("kill-switch sys.iosphysics.disable=1 -> hooks skipped in ${lp.packageName}")
            return
        }

        log("loaded into ${lp.packageName}")

        when (lp.packageName) {
            Config.LAUNCHER -> {
                safe("curves") { CurveHooks.install(lp) }
                safe("springforce") { SpringForceHooks.install(lp) }
                safe("blur") { BlurHooks.install(lp) }
                safe("folder-glass") { FolderHooks.install(lp) }
            }
            Config.SYSTEMUI -> {
                safe("blur") { BlurHooks.install(lp) }
            }
        }
    }

    private inline fun safe(what: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            log("$what failed: ${t.stackTraceToString()}")
        }
    }

    /** Ставится rollback.sh / post-fs-data.sh модуля KernelSU. Best-effort: SELinux может скрыть свойство. */
    private fun killSwitchOn(): Boolean = try {
        Class.forName("android.os.SystemProperties")
            .getMethod("get", String::class.java, String::class.java)
            .invoke(null, "sys.iosphysics.disable", "0") == "1"
    } catch (_: Throwable) { false }
}
