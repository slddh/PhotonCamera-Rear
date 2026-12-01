package com.hinnka.mycamera.reardisplay

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import com.hinnka.mycamera.utils.PLog

/**
 * 背屏（secondary / presentation display）探测与判定。
 *
 * 职责：
 * 1. 枚举系统当前暴露给应用的所有 Display，输出可诊断的结构化日志；
 * 2. 监听 Display 热插拔与状态变化；
 * 3. 识别"背屏候选"：非默认屏且带 FLAG_PRESENTATION，或任意非默认的有效内置屏；
 * 4. 探测目标 Display 是否真正允许第三方放置 Presentation 窗口（决定标准路径可行性）。
 *
 * 该类只读系统状态，不修改任何系统设置。所有结论以真机日志为准。
 */
object RearDisplayProbe {
    private const val TAG = "RearDisplayProbe"

    private var appContext: Context? = null
    private var displayManager: DisplayManager? = null
    private var listener: DisplayManager.DisplayListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var started = false

    /** 结构化描述一块屏幕，供日志与调试 UI 复用。 */
    data class DisplayInfo(
        val id: Int,
        val name: String,
        val type: String,
        val state: String,
        val flags: Int,
        val hasPresentationFlag: Boolean,
        val isSecure: Boolean,
        val isPrivate: Boolean,
        val widthPx: Int,
        val heightPx: Int,
        val dpi: Int,
        val isValid: Boolean,
    ) {
        val isPresentationCategory: Boolean get() = hasPresentationFlag || id != Display.DEFAULT_DISPLAY

        fun describe(): String = buildString {
            append("Display(id=$id, name=$name, type=$type, state=$state")
            append(", flags=0x${flags.toString(16)}[")
            if (hasPresentationFlag) append("PRESENTATION ")
            if (isSecure) append("SECURE ")
            if (isPrivate) append("PRIVATE ")
            append("], real=${widthPx}x${heightPx}, dpi=$dpi, valid=$isValid, presentationCategory=$isPresentationCategory)")
        }
    }

    fun init(context: Context) {
        if (started) return
        started = true
        val ctx = context.applicationContext
        appContext = ctx
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        displayManager = dm
        if (dm == null) {
            PLog.e(TAG, "DisplayManager unavailable")
            return
        }
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                PLog.i(TAG, "onDisplayAdded id=$displayId")
                scan("onDisplayAdded")
            }

            override fun onDisplayRemoved(displayId: Int) {
                PLog.i(TAG, "onDisplayRemoved id=$displayId")
                scan("onDisplayRemoved")
            }

            override fun onDisplayChanged(displayId: Int) {
                PLog.i(TAG, "onDisplayChanged id=$displayId")
                val display = dm.getDisplay(displayId)
                if (display != null) PLog.i(TAG, "changed: ${describe(display).describe()}")
            }
        }
        try {
            dm.registerDisplayListener(l, mainHandler)
            listener = l
        } catch (t: Throwable) {
            PLog.e(TAG, "registerDisplayListener failed", t)
        }
        scan("init")
    }

    /** 枚举全部 Display 并输出日志，返回快照。 */
    fun scan(reason: String): List<DisplayInfo> {
        val dm = displayManager ?: return emptyList()
        val displays = try {
            dm.displays
        } catch (t: Throwable) {
            PLog.e(TAG, "getDisplays failed", t)
            return emptyList()
        }
        val infos = displays.map(::describe)
        val sb = StringBuilder()
        sb.appendLine("=== Display scan ($reason) count=${infos.size} defaultId=${Display.DEFAULT_DISPLAY} ===")
        infos.forEach { sb.appendLine(it.describe()) }
        val candidates = rearCandidates(infos)
        sb.appendLine("rear candidates=${candidates.map { it.id }}")
        PLog.i(TAG, sb.toString().trimEnd())
        return infos
    }

    fun describe(display: Display): DisplayInfo {
        val metrics = DisplayMetrics()
        display.getRealMetrics(metrics)
        val flags = display.flags
        return DisplayInfo(
            id = display.displayId,
            name = display.name ?: "?",
            type = displayTypeToString(readDisplayType(display)),
            state = displayStateToString(display.state),
            flags = flags,
            hasPresentationFlag = flags and Display.FLAG_PRESENTATION != 0,
            isSecure = flags and Display.FLAG_SECURE != 0,
            isPrivate = flags and Display.FLAG_PRIVATE != 0,
            widthPx = metrics.widthPixels,
            heightPx = metrics.heightPixels,
            dpi = metrics.densityDpi,
            isValid = display.isValid,
        )
    }

    /**
     * 背屏候选判定：优先带 FLAG_PRESENTATION 的非默认屏；
     * 否则取任意非默认且有效的内置屏。返回空表示系统未向第三方暴露背屏。
     */
    fun rearCandidates(infos: List<DisplayInfo>): List<DisplayInfo> {
        val nonDefault = infos.filter { it.id != Display.DEFAULT_DISPLAY && it.isValid }
        val presentation = nonDefault.filter { it.hasPresentationFlag }
        return if (presentation.isNotEmpty()) presentation else nonDefault
    }

    /** 当前可尝试投射的背屏 Display（可能为 null）。 */
    fun getRearDisplay(): Display? {
        val dm = displayManager ?: return null
        val all = dm.displays
        val candidates = rearCandidates(all.map(::describe)).mapNotNull { info ->
            all.firstOrNull { it.displayId == info.id }
        }
        return candidates.firstOrNull()
    }

    /**
     * 该 SDK 的 android.jar 未暴露 Display.getType()/TYPE_* 常量（stub 精简），
     * 因此以反射读取；运行时不存在则回退 UNKNOWN。仅用于诊断，不影响判定逻辑。
     */
    private fun readDisplayType(display: Display): Int = try {
        val method = Display::class.java.getMethod("getType")
        (method.invoke(display) as? Int) ?: -1
    } catch (t: Throwable) {
        -1
    }

    private fun displayTypeToString(type: Int): String = when (type) {
        1 -> "BUILT_IN"
        2 -> "HDMI"
        3 -> "OVERLAY"
        4 -> "VIRTUAL"
        5 -> "WIFI"
        -1 -> "UNKNOWN(no-getType)"
        else -> "UNKNOWN($type)"
    }

    private fun displayStateToString(state: Int): String = when (state) {
        Display.STATE_OFF -> "OFF"
        Display.STATE_ON -> "ON"
        Display.STATE_DOZE -> "DOZE"
        Display.STATE_UNKNOWN -> "UNKNOWN"
        else -> "UNKNOWN($state)"
    }

    fun release() {
        val dm = displayManager
        val l = listener
        if (dm != null && l != null) {
            try {
                dm.unregisterDisplayListener(l)
            } catch (t: Throwable) {
                PLog.e(TAG, "unregisterDisplayListener failed", t)
            }
        }
        listener = null
        displayManager = null
        appContext = null
        started = false
    }
}
