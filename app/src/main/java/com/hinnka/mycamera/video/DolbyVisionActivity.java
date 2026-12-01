package com.hinnka.mycamera.video;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.DynamicRangeProfiles;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.media.MediaCodecInfo;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.hinnka.mycamera.R;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/** Experimental camera-to-recorder path. The normal LUT video pipeline is separate. */
public final class DolbyVisionActivity extends Activity {
    private static final String TAG = "DolbyVisionActivity";
    private static final int REQUEST_PERMISSIONS = 17;
    private final Handler main = new Handler(android.os.Looper.getMainLooper());
    private HandlerThread thread;
    private Handler worker;
    private SurfaceView viewfinder;
    private TextView status;
    private Button button;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private MediaRecorder recorder;
    private ParcelFileDescriptor descriptor;
    private Uri outputUri;
    private Surface preview;
    private volatile boolean recording;
    private boolean opening;
    private volatile boolean active;
    private volatile boolean surfaceReady;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setColorMode(android.content.pm.ActivityInfo.COLOR_MODE_HDR);
        FrameLayout root = new FrameLayout(this);
        viewfinder = new SurfaceView(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = android.view.View.MeasureSpec.getSize(widthSpec);
                int height = android.view.View.MeasureSpec.getSize(heightSpec);
                int previewHeight = Math.min(height, width * 16 / 9);
                setMeasuredDimension(previewHeight * 9 / 16, previewHeight);
            }
        };
        root.addView(viewfinder, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL); controls.setPadding(24, 24, 24, 24);
        controls.setBackgroundColor(0xbb000000);
        status = new TextView(this); status.setTextColor(0xffffffff);
        status.setText(getString(R.string.dv_description));
        button = new Button(this); button.setText(R.string.dv_start); button.setEnabled(false);
        button.setOnClickListener(v -> { button.setEnabled(false); if (worker != null) worker.post(() -> { if (recording) stopRecording(); else startRecording(); }); });
        controls.addView(status); controls.addView(button);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(controls, params); setContentView(root);
        viewfinder.getHolder().setFixedSize(1280, 720);
        viewfinder.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) { surfaceReady = true; openIfReady(); }
            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }
            @Override public void surfaceDestroyed(SurfaceHolder holder) { surfaceReady = false; }
        });
    }
    @Override protected void onResume() {
        super.onResume(); active = true;
        thread = new HandlerThread("dolby-camera"); thread.start(); worker = new Handler(thread.getLooper());
        if (Build.VERSION.SDK_INT < 33 || !"popsicle".equalsIgnoreCase(Build.DEVICE)) { show(R.string.dv_unsupported, false); return; }
        if (!hasPermissions()) requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQUEST_PERMISSIONS);
        else openIfReady();
    }
    private boolean hasPermissions() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == REQUEST_PERMISSIONS && hasPermissions()) openIfReady(); else show(R.string.dv_permission, false);
    }
    private void openIfReady() {
        if (!active || worker == null || !surfaceReady || !hasPermissions()) return;
        worker.post(this::openCamera);
    }
    private void openCamera() {
        if (!active || opening || camera != null) return;
        opening = true; show(R.string.dv_preparing, false);
        try {
            CameraManager manager = (CameraManager)getSystemService(CAMERA_SERVICE);
            CameraCharacteristics c = manager.getCameraCharacteristics("0");
            DynamicRangeProfiles profiles = c.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES);
            long dv = DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM;
            Size[] sizes = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(MediaRecorder.class);
            if (profiles == null || !profiles.getSupportedProfiles().contains(dv) || sizes == null ||
                Arrays.stream(sizes).noneMatch(s -> s.getWidth() == 3840 && s.getHeight() == 2160)) {
                opening = false; show(R.string.dv_unsupported, false); return;
            }
            preview = viewfinder.getHolder().getSurface();
            if (preview == null || !preview.isValid()) throw new IllegalStateException("Preview surface unavailable");
            manager.openCamera("0", new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { opening = false; if (!active) { d.close(); return; } camera = d; startPreview(); }
                @Override public void onDisconnected(CameraDevice d) { opening = false; d.close(); camera = null; show(R.string.dv_failed, false); }
                @Override public void onError(CameraDevice d, int error) { opening = false; d.close(); camera = null; Log.e(TAG, "Camera error: " + error); show(R.string.dv_failed, false); }
            }, worker);
        } catch (Exception e) { opening = false; fail(e); }
    }
    private void startPreview() {
        if (!active || camera == null || preview == null) return;
        try {
            OutputConfiguration output = new OutputConfiguration(preview);
            output.setDynamicRangeProfile(DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM);
            SessionConfiguration config = new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                java.util.Collections.singletonList(output), command -> worker.post(command), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (!active || camera == null) { s.close(); return; }
                    session = s;
                    try {
                        CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        request.addTarget(preview); request.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
                        s.setRepeatingRequest(request.build(), null, worker); show(R.string.dv_ready, true);
                    } catch (Exception e) { fail(e); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) { s.close(); fail(new IllegalStateException("HDR preview rejected")); }
            });
            camera.createCaptureSession(config);
        } catch (Exception e) { fail(e); }
    }
    private void startRecording() {
        if (!active || camera == null || preview == null || recording) { show(R.string.dv_failed, false); return; }
        try {
            if (session != null) { session.close(); session = null; }
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, "Photon_DV_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4");
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            values.put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/PhotonCamera");
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
            outputUri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            if (outputUri == null) throw new IllegalStateException("Unable to create output");
            descriptor = getContentResolver().openFileDescriptor(outputUri, "w");
            if (descriptor == null) throw new IllegalStateException("Unable to open output");
            recorder = new MediaRecorder(this);
            recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.DOLBY_VISION);
            recorder.setVideoEncodingProfileLevel(MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt, MediaCodecInfo.CodecProfileLevel.DolbyVisionLevelUhd30);
            recorder.setVideoSize(3840, 2160); recorder.setVideoFrameRate(30); recorder.setVideoEncodingBitRate(40000000);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); recorder.setAudioEncodingBitRate(192000); recorder.setAudioSamplingRate(48000);
            recorder.setOutputFile(descriptor.getFileDescriptor()); recorder.setOrientationHint(90); recorder.prepare();
            Surface record = recorder.getSurface();
            OutputConfiguration a = new OutputConfiguration(preview); a.setDynamicRangeProfile(DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM);
            OutputConfiguration b = new OutputConfiguration(record); b.setDynamicRangeProfile(DynamicRangeProfiles.DOLBY_VISION_10B_HDR_OEM);
            SessionConfiguration config = new SessionConfiguration(SessionConfiguration.SESSION_REGULAR, Arrays.asList(a, b),
                command -> worker.post(command), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (!active || camera == null || recorder == null) { s.close(); discardOutput(); return; }
                    session = s;
                    try {
                        CaptureRequest.Builder request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        request.addTarget(preview); request.addTarget(record); request.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
                        s.setRepeatingRequest(request.build(), null, worker);
                        recorder.start(); recording = true; show(R.string.dv_recording, true);
                    } catch (Exception e) { fail(e); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) { s.close(); fail(new IllegalStateException("HDR session rejected")); }
            });
            camera.createCaptureSession(config);
        } catch (Exception e) { fail(e); }
    }
    private void stopRecording() {
        boolean saved = false;
        try { if (session != null) session.stopRepeating(); if (recorder != null && recording) { recorder.stop(); saved = true; } }
        catch (Exception e) { Log.e(TAG, "Unable to stop recording", e); }
        finally {
            recording = false; releaseRecording();
            if (saved && outputUri != null) {
                try { ContentValues values = new ContentValues(); values.put(MediaStore.Video.Media.IS_PENDING, 0); getContentResolver().update(outputUri, values, null, null); outputUri = null; }
                catch (Exception e) { Log.e(TAG, "Unable to publish video", e); saved = false; discardOutput(); }
            } else discardOutput();
            show(saved ? R.string.dv_saved : R.string.dv_failed, active && camera != null);
            if (active && camera != null) startPreview();
        }
    }
    private void releaseRecording() {
        if (session != null) { session.close(); session = null; }
        if (recorder != null) { recorder.release(); recorder = null; }
        if (descriptor != null) { try { descriptor.close(); } catch (Exception ignored) { } descriptor = null; }
    }
    private void discardOutput() { releaseRecording(); if (outputUri != null) { try { getContentResolver().delete(outputUri, null, null); } catch (Exception e) { Log.w(TAG, "Unable to delete incomplete video", e); } outputUri = null; } }
    private void fail(Exception e) { Log.e(TAG, "Dolby Vision recording failed", e); recording = false; discardOutput(); show(R.string.dv_failed, false); }
    private void show(int message, boolean enabled) {
        main.post(() -> { status.setText(message); button.setText(recording ? R.string.dv_stop : R.string.dv_start); button.setEnabled(enabled); });
    }
    @Override protected void onPause() {
        active = false;
        if (worker != null) worker.post(() -> { if (recording) stopRecording(); else discardOutput(); if (camera != null) { camera.close(); camera = null; } preview = null; });
        if (thread != null) thread.quitSafely();
        super.onPause();
    }
}
