package com.hinnka.mycamera.reardisplay

import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import com.hinnka.mycamera.utils.PLog

/**
 * 背屏取景宿主 Activity（验证 / 调试入口）。
 *
 * 可通过 adb 显式启动以在背屏显示取景 Presentation。正式路径由主相机 Activity
 * 直接创建 [RearCameraPresentation]；此 Activity 仅用于快速验证与故障排查。
 */
class RearDisplayHostActivity : AppCompatActivity() {

    private var presentation: RearCameraPresentation? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val display = RearDisplayProbe.getRearDisplay()
        if (display == null) {
            PLog.e(TAG, "No rear display candidate")
            finish()
            return
        }
        try {
            val p = RearCameraPresentation(this, display, object : RearCameraPresentation.Callbacks {
                override fun onPreviewSurfaceReady(surface: android.view.Surface?) {
                    RearDisplayBridge.onPreviewSurface?.invoke(surface)
                }

                override fun onCaptureClick() {
                    RearDisplayBridge.onCapture?.invoke()
                }

                override fun onCloseClick() {
                    RearDisplayBridge.onClose?.invoke()
                    finish()
                }
            })
            p.setOnDismissListener {
                PLog.i(TAG, "Rear presentation dismissed")
                RearDisplayBridge.onPreviewSurface?.invoke(null)
            }
            p.show()
            presentation = p
            PLog.i(TAG, "Rear camera presentation shown on displayId=${display.displayId}")
        } catch (t: Throwable) {
            PLog.e(TAG, "Failed to show rear presentation", t)
            finish()
        }
    }

    override fun onDestroy() {
        try {
            presentation?.dismiss()
        } catch (t: Throwable) {
            Log.w(TAG, "dismiss failed", t)
        }
        presentation = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RearDisplayHost"
    }
}
