package com.hinnka.mycamera.reardisplay

import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.hinnka.mycamera.utils.PLog

/**
 * 背屏独立取景 Activity。
 *
 * 取景铺满策略：不使用 TextureView.setTransform（其矩阵会叠加在默认拉伸之上，
 * 导致画面被二次缩小），改为让 TextureView 自身按相机 buffer 的 4:3 比例"覆盖"
 * 容器，超出部分由容器 clipChildren 裁掉 —— 等效于标准 centerCrop，无变形。
 */
class RearDisplayHostActivity : AppCompatActivity() {

    private lateinit var container: FrameLayout
    private lateinit var textureView: TextureView
    private var previewW = 0
    private var previewH = 0
    private var frameCount = 0
    private var rearBufferW = REAR_BUFFER_W
    private var rearBufferH = REAR_BUFFER_H

    private val listener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
            st.setDefaultBufferSize(rearBufferW, rearBufferH)
            previewW = rearBufferW
            previewH = rearBufferH
            PLog.i(TAG, "surfaceTexture available view=${width}x$height buffer=${rearBufferW}x$rearBufferH -> attach")
            RearDisplayBridge.onPreviewSurface?.invoke(android.view.Surface(st))
        }

        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
            PLog.i(TAG, "surfaceTexture sizeChanged ${width}x$height")
        }

        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
            PLog.i(TAG, "surfaceTexture destroyed -> detach")
            RearDisplayBridge.onPreviewSurface?.invoke(null)
            return true
        }

        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
            frameCount++
            if (frameCount == 1 || frameCount % 120 == 0) {
                PLog.i(TAG, "rear preview frames=$frameCount")
            }
            if (frameCount == 60) {
                runCatching {
                    val bmp = textureView.getBitmap() ?: return@runCatching
                    val center = bmp.getPixel(bmp.width / 2, bmp.height / 2)
                    val tl = bmp.getPixel(4, 4)
                    val br = bmp.getPixel(bmp.width - 5, bmp.height - 5)
                    PLog.i(
                        TAG,
                        "selfcheck ${bmp.width}x${bmp.height} center=#${Integer.toHexString(center)}" +
                            " tl=#${Integer.toHexString(tl)} br=#${Integer.toHexString(br)}"
                    )
                    bmp.recycle()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rearBufferW = intent.getIntExtra(EXTRA_BUFFER_W, REAR_BUFFER_W)
        rearBufferH = intent.getIntExtra(EXTRA_BUFFER_H, REAR_BUFFER_H)
        PLog.i(TAG, "onCreate displayId=${display?.displayId} buffer=${rearBufferW}x$rearBufferH")

        // 一次性按背屏窗口与相机画面比例算好 TextureView 尺寸（fitCenter：等比显示、留黑边），
        // 之后不再改动，避免运行期修改 layoutParams 触发 TextureView 重建 Surface。
        val bounds = windowManager.currentWindowMetrics.bounds
        val cw = bounds.width()
        val ch = bounds.height()
        val bufferRatio = rearBufferW.toFloat() / rearBufferH.toFloat()
        val containerRatio = if (ch > 0) cw.toFloat() / ch.toFloat() else bufferRatio
        val tw: Int
        val th: Int
        if (containerRatio > bufferRatio) {
            // 容器更宽：高度填满，左右留黑
            th = ch
            tw = (ch * bufferRatio).toInt()
        } else {
            // 容器更高：宽度填满，上下留黑
            tw = cw
            th = (cw / bufferRatio).toInt()
        }
        PLog.i(TAG, "layout window=${cw}x$ch bufferRatio=$bufferRatio tv=${tw}x$th (fitCenter)")

        // 背屏左侧被摄像头模组占据（约占宽 38%），把预览右移到模组右侧的可用区域。
        val cameraModuleRight = (cw * 0.38f).toInt()
        val availableRight = cw - cameraModuleRight
        val desiredLeft = cameraModuleRight + ((availableRight - tw) / 2).coerceAtLeast(0)
        val leftMargin = desiredLeft.coerceIn(0, (cw - tw).coerceAtLeast(0))
        PLog.i(TAG, "preview leftMargin=$leftMargin (module right=$cameraModuleRight)")

        textureView = TextureView(this).apply {
            isOpaque = true
            surfaceTextureListener = listener
            layoutParams = FrameLayout.LayoutParams(
                tw,
                th,
                Gravity.CENTER_VERTICAL or Gravity.START
            ).apply { this.leftMargin = leftMargin }
        }

        container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            clipChildren = true
            addView(textureView)
        }

        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val status = TextView(this).apply {
            text = "REAR"
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            alpha = 0.85f
            setShadowLayer(4f, 0f, 2f, Color.BLACK)
        }

        val shutter = FrameLayout(this).apply {
            background = circleDrawable("#FFFFFFFF", "#33000000")
            contentDescription = "shutter"
            setOnClickListener {
                PLog.i(TAG, "rear shutter clicked")
                RearDisplayBridge.onCapture?.invoke()
            }
        }

        val close = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            background = circleDrawable("#AA000000", "#66FFFFFF")
            setOnClickListener {
                RearDisplayBridge.onClose?.invoke()
                finish()
            }
        }

        // 标签与快门都对齐到预览画面的水平中心，避免落在摄像头一侧。
        val pictureCenterX = leftMargin + tw / 2
        val shutterSize = dp(54)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(container, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(
                status,
                FrameLayout.LayoutParams(tw, dp(28), Gravity.TOP or Gravity.START).apply {
                    this.leftMargin = leftMargin
                    topMargin = dp(4)
                }
            )
            addView(close, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(7)
                rightMargin = dp(7)
            })
            addView(
                shutter,
                FrameLayout.LayoutParams(shutterSize, shutterSize, Gravity.BOTTOM or Gravity.START).apply {
                    this.leftMargin = (pictureCenterX - shutterSize / 2).coerceAtLeast(0)
                    bottomMargin = dp(10)
                }
            )
        }
        setContentView(root)
    }

    private fun circleDrawable(fill: String, stroke: String): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(Color.parseColor(fill))
            setStroke(4, Color.parseColor(stroke))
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

    companion object {
        private const val TAG = "RearDisplayHost"
        private const val MATCH_PARENT = FrameLayout.LayoutParams.MATCH_PARENT
        private const val REAR_BUFFER_W = 1080
        private const val REAR_BUFFER_H = 1440
        const val EXTRA_BUFFER_W = "rear_buffer_w"
        const val EXTRA_BUFFER_H = "rear_buffer_h"
        const val ACTION_CLOSE_REAR = "com.hinnka.mycamera.debug.CLOSE_REAR_ACTIVITY"
    }
}
