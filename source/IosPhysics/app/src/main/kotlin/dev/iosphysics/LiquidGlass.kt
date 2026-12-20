package dev.iosphysics

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.Collections
import java.util.WeakHashMap

/**
 * «Жидкое стекло» для открытой папки.
 *
 * ВАЖНО про ограничение платформы: RenderEffect применяется к СОДЕРЖИМОМУ самого view и не может
 * читать то, что нарисовано под ним. Поэтому эффект вешается на «фон» (Workspace/Hotseat — соседей папки
 * в DragLayer): они размываются, затемняются, а внутри прямоугольника папки получают линзу —
 * рефракцию у края, хроматическую аберрацию, блик и подсветку. Сама панель папки остаётся прозрачной
 * и «показывает» уже искажённый фон.
 */
object LiquidGlassShader {
    const val AGSL = """
uniform shader content;
uniform float4 rect;       // left, top, right, bottom панели в координатах view-фона (px)
uniform float radius;      // радиус скругления (px)
uniform float progress;    // 0..1(+перелёт)
uniform float refraction;  // макс. смещение сэмпла у края (px)
uniform float rim;         // ширина зоны края (px)

float sdf(float2 p, float2 hs, float r) {
    float2 q = abs(p) - hs + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

half4 main(float2 fc) {
    half4 base = content.eval(fc);
    float2 c = (rect.xy + rect.zw) * 0.5;
    float2 hs = (rect.zw - rect.xy) * 0.5;
    float2 p = fc - c;
    float d = sdf(p, hs, radius);
    if (d > 0.0 || progress <= 0.001) {
        return base;
    }
    float depth = clamp(-d / rim, 0.0, 1.0);
    float2 n = normalize(float2(
        sdf(p + float2(1.0, 0.0), hs, radius) - sdf(p - float2(1.0, 0.0), hs, radius),
        sdf(p + float2(0.0, 1.0), hs, radius) - sdf(p - float2(0.0, 1.0), hs, radius)
    ) + float2(1e-5));

    float k = pow(1.0 - depth, 3.0);
    float bend = k * refraction * progress;
    float2 sp = fc + n * bend;
    float ca = bend * 0.18;

    half4 col;
    col.r = content.eval(sp + n * ca).r;
    col.g = content.eval(sp).g;
    col.b = content.eval(sp - n * ca).b;
    col.a = 1.0;

    float luma = dot(col.rgb, half3(0.299, 0.587, 0.114));
    col.rgb = mix(half3(luma), col.rgb, half(1.0 + 0.18 * progress));

    float2 ldir = normalize(float2(-0.6, -0.8));
    float edge = pow(1.0 - depth, 4.0);
    float spec = pow(max(dot(n, ldir), 0.0), 2.5) * edge
               + pow(max(dot(n, -ldir), 0.0), 2.5) * edge * 0.4;
    col.rgb += half3(half(spec * 0.55 * progress));
    col.rgb = mix(col.rgb, half3(1.0), half(0.10 * progress));
    return col;
}
"""
}

class GlassLens(private val panel: View, private val backdrops: List<View>) {

    private val shader = RuntimeShader(LiquidGlassShader.AGSL)
    private val rect = RectF()
    private val a = IntArray(2)
    private val b = IntArray(2)
    private var progress = 0f
    private var anim: ValueAnimator? = null
    private val density = panel.resources.displayMetrics.density

    fun open() = run(1f, Ios.FOLDER_OPEN, null)
    fun close() = run(0f, Ios.FOLDER_CLOSE) { clear() }

    fun clear() {
        anim?.cancel()
        progress = 0f
        backdrops.forEach { it.setRenderEffect(null) }
    }

    private fun run(to: Float, spec: SpringSpec, end: (() -> Unit)?) {
        anim?.cancel()
        val from = progress
        val si = SpringInterpolator(spec)
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = si.durationMs
            interpolator = si
            addUpdateListener {
                progress = from + (to - from) * (it.animatedValue as Float)
                apply()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { end?.invoke() }
            })
            start()
        }
    }

    private fun apply() {
        val pr = progress.coerceIn(0f, 1.15f)
        val unit = pr.coerceIn(0f, 1f)
        panel.getLocationOnScreen(a)
        val pw = panel.width * panel.scaleX
        val ph = panel.height * panel.scaleY

        for (v in backdrops) {
            v.getLocationOnScreen(b)
            rect.set(
                (a[0] - b[0]).toFloat(), (a[1] - b[1]).toFloat(),
                (a[0] - b[0]) + pw, (a[1] - b[1]) + ph
            )
            shader.setFloatUniform("rect", rect.left, rect.top, rect.right, rect.bottom)
            shader.setFloatUniform("radius", Config.GLASS_CORNER_DP * density * panel.scaleX)
            shader.setFloatUniform("progress", pr)
            shader.setFloatUniform("refraction", Config.GLASS_REFRACTION_PX)
            shader.setFloatUniform("rim", Config.GLASS_RIM_PX)

            val sigma = (Config.GLASS_BLUR_SIGMA_PX * unit).coerceAtLeast(0.01f)
            val blur = RenderEffect.createBlurEffect(sigma, sigma, Shader.TileMode.CLAMP)
            val lens = RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader, "content"), blur
            )
            val dim = RenderEffect.createColorFilterEffect(
                PorterDuffColorFilter(Color.argb((255 * Config.GLASS_DIM * unit).toInt(), 0, 0, 0), PorterDuff.Mode.SRC_OVER)
            )
            v.setRenderEffect(RenderEffect.createChainEffect(dim, lens))
        }
    }
}

object FolderHooks {
    private val lenses: MutableMap<View, GlassLens> = Collections.synchronizedMap(WeakHashMap())

    fun install(lp: XC_LoadPackage.LoadPackageParam) {
        if (!Config.ENABLE_FOLDER_GLASS) return

        XposedHelpers.findAndHookMethod(
            LayoutInflater::class.java, "inflate",
            Int::class.javaPrimitiveType, ViewGroup::class.java, Boolean::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (p.args[2] as Boolean) return
                    val view = p.result as? View ?: return
                    val name = try {
                        view.resources.getResourceEntryName(p.args[0] as Int)
                    } catch (_: Throwable) { return }

                    if (Config.LOG_LAYOUTS && (name.contains("folder", true) || name.contains("recents", true))) {
                        log("inflate layout='$name' -> ${view.javaClass.name}")
                    }
                    if (name !in Config.FOLDER_LAYOUTS) return
                    hookFolderView(view)
                }
            }
        )
    }

    private fun hookFolderView(folder: View) {
        folder.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.post {
                    val parent = v.parent as? ViewGroup ?: return@post
                    val backdrops = (0 until parent.childCount).map(parent::getChildAt).filter {
                        it !== v && it.visibility == View.VISIBLE &&
                            it.width >= parent.width * 0.9f && it.height >= parent.height * 0.5f
                    }
                    if (backdrops.isEmpty()) {
                        log("folder glass: no backdrop siblings found (parent=${parent.javaClass.name})")
                        return@post
                    }
                    val lens = GlassLens(v, backdrops)
                    lenses[v] = lens
                    lens.open()
                }
            }

            override fun onViewDetachedFromWindow(v: View) {
                lenses.remove(v)?.clear()
            }
        })

        Config.FOLDER_CLOSE_METHOD?.let { m ->
            try {
                XposedHelpers.findAndHookMethod(folder.javaClass, m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        lenses[p.thisObject as View]?.close()
                    }
                })
            } catch (t: Throwable) {
                log("FOLDER_CLOSE_METHOD '$m' not found: $t")
            }
        }
    }
}
