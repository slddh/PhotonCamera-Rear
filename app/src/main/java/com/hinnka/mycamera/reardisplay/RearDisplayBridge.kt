package com.hinnka.mycamera.reardisplay

/**
 * 背屏取景各组件之间的轻量桥接：
 * - ViewModel 绑定拍摄动作回调；
 * - Activity 绑定 Presentation 的 show/dismiss；
 * - Presentation 把 Surface 就绪事件回传给 ViewModel。
 *
 * 所有回调在组件销毁时注销，避免生命周期泄漏。
 */
object RearDisplayBridge {
    var onPreviewSurface: ((android.view.Surface?) -> Unit)? = null
    var onCapture: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null
    /** Set by the host Activity; invoked when the user toggles rear preview. */
    var onEnabledChange: ((Boolean) -> Unit)? = null

    fun bindViewModel(
        onPreviewSurface: (android.view.Surface?) -> Unit,
        onCapture: () -> Unit,
        onClose: () -> Unit,
    ) {
        this.onPreviewSurface = onPreviewSurface
        this.onCapture = onCapture
        this.onClose = onClose
    }

    fun unbindViewModel() {
        onPreviewSurface = null
        onCapture = null
        onClose = null
    }
}
