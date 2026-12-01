package com.hinnka.mycamera.reardisplay

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.hinnka.mycamera.utils.PLog

/**
 * 背屏独立取景 Activity。
 *
 * 通过 `am start --display 1` 启动到小米背屏（displayId=1）。自身是一个不透明的
 * 全屏取景界面：SurfaceView 的 Surface 经 Bridge 交给主屏相机的 Camera2Controller，
 * 作为第二路预览输出；拍照/录像/关闭按钮经 Bridge 转发给主屏 ViewModel。
 *
 * 主屏 MainActivity 保持前台，实现真正的"主屏 + 背屏"双预览。
 */
class RearDisplayHostActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PLog.i(TAG, "onCreate displayId=${display?.displayId}")

        val surfaceView = SurfaceView(this).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    PLog.i(TAG, "rear surface created -> attach to camera")
                    RearDisplayBridge.onPreviewSurface?.invoke(holder.surface)
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    PLog.i(TAG, "rear surface changed ${width}x${height}")
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    PLog.i(TAG, "rear surface destroyed -> detach from camera")
                    RearDisplayBridge.onPreviewSurface?.invoke(null)
                }
            })
        }

        val status = TextView(this).apply {
            text = "REAR CAMERA"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            alpha = 0.85f
        }

        val shutter = Button(this).apply {
            text = "PHOTO / VIDEO"
            textSize = 16f
            setTextColor(Color.WHITE)
            background = buttonBackground()
            setOnClickListener { RearDisplayBridge.onCapture?.invoke() }
        }

        val close = Button(this).apply {
            text = "CLOSE"
            textSize = 13f
            setTextColor(Color.WHITE)
            background = buttonBackground()
            setOnClickListener {
                RearDisplayBridge.onClose?.invoke()
                finish()
            }
        }

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(shutter, LinearLayout.LayoutParams(0, 96, 1f).apply { setMargins(16, 0, 8, 0) })
            addView(close, LinearLayout.LayoutParams(140, 96).apply { setMargins(8, 0, 16, 0) })
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(surfaceView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(MATCH_PARENT, 56, Gravity.TOP).apply { topMargin = 6 })
            addView(controls, FrameLayout.LayoutParams(MATCH_PARENT, 120, Gravity.BOTTOM).apply { bottomMargin = 12 })
        }
        setContentView(root)
    }

    private val closeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
            if (intent.action == ACTION_CLOSE_REAR) finish()
        }
    }

    override fun onStart() {
        super.onStart()
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                closeReceiver,
                android.content.IntentFilter(ACTION_CLOSE_REAR),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
            )
        }
    }

    override fun onStop() {
        runCatching { unregisterReceiver(closeReceiver) }
        super.onStop()
    }

    override fun onDestroy() {
        RearDisplayBridge.onPreviewSurface?.invoke(null)
        super.onDestroy()
    }

    private fun buttonBackground(): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = 16f
            setColor(Color.parseColor("#CC333333"))
            setStroke(2, Color.WHITE)
        }

    companion object {
        private const val TAG = "RearDisplayHost"
        private const val MATCH_PARENT = FrameLayout.LayoutParams.MATCH_PARENT
        const val ACTION_CLOSE_REAR = "com.hinnka.mycamera.debug.CLOSE_REAR_ACTIVITY"
    }
}
