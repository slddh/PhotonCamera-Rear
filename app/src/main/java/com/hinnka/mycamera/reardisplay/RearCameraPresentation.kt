package com.hinnka.mycamera.reardisplay

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.hinnka.mycamera.utils.PLog

/**
 * 背屏取景 Presentation：独立 SurfaceView 承载相机预览，叠加拍照/录像与关闭控件。
 *
 * 由主相机 Activity 直接创建并 show 到 displayId=1，主屏 UI 保持在前台，
 * 实现"主屏 + 背屏"同时取景。拍摄动作通过 [callbacks] 委托给相机 ViewModel。
 */
class RearCameraPresentation(
    outer: Context,
    display: Display,
    private val callbacks: Callbacks,
) : Presentation(outer, display) {

    interface Callbacks {
        fun onPreviewSurfaceReady(surface: android.view.Surface?)
        fun onCaptureClick()
        fun onCloseClick()
    }

    private val displayIdForLabel = display.displayId
    private val displayNameForLabel = display.name ?: "?"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val surfaceView = SurfaceView(context).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    PLog.i(TAG, "Rear preview surface created")
                    callbacks.onPreviewSurfaceReady(holder.surface)
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    PLog.i(TAG, "Rear preview surface changed ${width}x${height}")
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    PLog.i(TAG, "Rear preview surface destroyed")
                    callbacks.onPreviewSurfaceReady(null)
                }
            })
        }

        val captureButton = Button(context).apply {
            text = "PHOTO / VIDEO"
            textSize = 16f
            setTextColor(Color.WHITE)
            background = buttonBackground()
            setOnClickListener { callbacks.onCaptureClick() }
        }

        val closeButton = Button(context).apply {
            text = "CLOSE"
            textSize = 13f
            setTextColor(Color.WHITE)
            background = buttonBackground()
            setOnClickListener { callbacks.onCloseClick() }
        }

        val status = TextView(context).apply {
            text = "REAR · $displayIdForLabel · $displayNameForLabel"
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            alpha = 0.8f
        }

        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(
                captureButton,
                LinearLayout.LayoutParams(0, 96, 1f).apply { setMargins(16, 0, 8, 0) }
            )
            addView(
                closeButton,
                LinearLayout.LayoutParams(160, 96).apply { setMargins(8, 0, 16, 0) }
            )
        }

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            addView(surfaceView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(
                status,
                FrameLayout.LayoutParams(MATCH_PARENT, 64, Gravity.TOP).apply { topMargin = 8 }
            )
            addView(
                controls,
                FrameLayout.LayoutParams(MATCH_PARENT, 128, Gravity.BOTTOM).apply { bottomMargin = 16 }
            )
        }
        setContentView(root)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun buttonBackground(): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = 16f
            setColor(Color.parseColor("#CC333333"))
            setStroke(2, Color.WHITE)
        }

    companion object {
        private const val TAG = "RearCameraPresentation"
        private const val MATCH_PARENT = FrameLayout.LayoutParams.MATCH_PARENT
    }
}
