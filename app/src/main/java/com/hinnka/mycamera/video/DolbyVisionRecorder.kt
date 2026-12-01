package com.hinnka.mycamera.video

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaCodecInfo
import android.media.MediaRecorder
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Surface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Owns one pending MediaStore transaction and one direct camera-to-recorder stream.
 * All methods must run on the camera handler. A prepared recording is not published
 * until stop() succeeds; abort() may be called at any point in the lifecycle.
 */
class DolbyVisionRecorder(private val context: Context, private val onError: (Int, Int) -> Unit = { _, _ -> }) {
    private var recorder: MediaRecorder? = null
    private var descriptor: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var started = false

    fun prepare(orientation: Int, bitrateMbps: Int = 40, width: Int = 3840, height: Int = 2160): Surface {
        require(bitrateMbps in supportedBitratesMbps(width, height)) { "Unsupported Dolby Vision bitrate" }
        check(recorder == null && uri == null)
        try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "Photon_DV_${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/PhotonCamera")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            uri = checkNotNull(context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
            descriptor = checkNotNull(context.contentResolver.openFileDescriptor(checkNotNull(uri), "w"))
            val r = MediaRecorder(context)
            recorder = r
            r.setOnErrorListener { _, what, extra -> onError(what, extra) }
            r.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setVideoEncoder(MediaRecorder.VideoEncoder.DOLBY_VISION)
            r.setVideoEncodingProfileLevel(MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt, requiredLevel(width, height))
            r.setVideoSize(width, height)
            r.setVideoFrameRate(30)
            r.setVideoEncodingBitRate(bitrateMbps * 1_000_000)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(192_000)
            r.setAudioSamplingRate(48_000)
            r.setOutputFile(checkNotNull(descriptor).fileDescriptor)
            r.setOrientationHint(orientation)
            r.prepare()
            return r.surface
        } catch (error: Exception) {
            abort()
            throw error
        }
    }

    fun start() {
        check(!started)
        checkNotNull(recorder).start()
        started = true
    }

    fun pause() { check(started); checkNotNull(recorder).pause() }
    fun resume() { check(started); checkNotNull(recorder).resume() }

    fun stop(): Uri {
        check(started)
        val output = checkNotNull(uri)
        try {
            checkNotNull(recorder).stop()
            started = false
            releaseResources()
            val updated = context.contentResolver.update(output, ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }, null, null)
            check(updated == 1) { "Unable to publish Dolby Vision recording" }
            uri = null
            return output
        } catch (error: Exception) {
            abort()
            throw error
        }
    }

    fun abort() {
        started = false
        releaseResources()
        val output = uri
        uri = null
        if (output != null) {
            try { context.contentResolver.delete(output, null, null) } catch (_: Exception) { }
        }
    }

    companion object {
        /** Advertised codec limits are a capability filter, not proof that a device
         * will configure or record successfully. Runtime errors remain fatal. */
        private fun requiredLevel(width: Int, height: Int): Int =
            if (width == 4096 && height == 3072) MediaCodecInfo.CodecProfileLevel.DolbyVisionLevelUhd60
            else MediaCodecInfo.CodecProfileLevel.DolbyVisionLevelUhd30

        fun supportedBitratesMbps(width: Int = 3840, height: Int = 2160): List<Int> {
            if (!((width == 3840 && height == 2160) || (width == 4096 && height == 3072))) return emptyList()
            val type = MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION
            val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { it.isEncoder }
            return listOf(30, 40, 50, 60, 80, 100, 120, 160, 200).filter { mbps ->
                codecs.any { info ->
                    try {
                        if (info.supportedTypes.none { it.equals(type, ignoreCase = true) }) return@any false
                        val caps = info.getCapabilitiesForType(type)
                        val profile = caps.profileLevels.any {
                            it.profile == MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt &&
                                it.level >= requiredLevel(width, height)
                        }
                        val video = caps.videoCapabilities ?: return@any false
                        profile && video.areSizeAndRateSupported(width, height, 30.0) &&
                            video.bitrateRange.contains(mbps * 1_000_000)
                    } catch (_: Exception) { false }
                }
            }
        }
    }

    private fun releaseResources() {
        try { recorder?.release() } catch (_: Exception) { } finally {
            recorder = null
            try { descriptor?.close() } catch (_: Exception) { } finally { descriptor = null }
        }
    }
}
