package com.hidecalc;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.Surface;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Takes a silent photo with the front camera when someone types a wrong code.
 * Photos are stored privately inside the launcher and shown in the vault settings.
 * File name: yyyyMMdd_HHmmss_<typed code>.jpg
 */
final class IntruderCam {
    private static final String TAG = "hidecalc";
    private static final long MIN_GAP_MS = 6000;
    private static final int MAX_PHOTOS = 60;
    private static long sLast;

    private IntruderCam() {}

    static File dir(Context c) {
        File d = new File(c.getApplicationContext().getFilesDir(), "intruders");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static List<File> photos(Context c) {
        File[] fs = dir(c).listFiles((d, n) -> n.endsWith(".jpg"));
        List<File> l = fs == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(fs));
        Collections.sort(l, (a, b) -> b.getName().compareTo(a.getName())); // newest first
        return l;
    }

    static boolean hasPermission(Context c) {
        return c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    static synchronized void snap(Context ctx, String typed) {
        if (!HiddenApps.isIntruderCamEnabled() || !hasPermission(ctx)) return;
        long now = SystemClock.elapsedRealtime();
        if (now - sLast < MIN_GAP_MS) return;
        sLast = now;
        final String safeTyped = typed.replaceAll("[^0-9]", "");
        new Shot(ctx.getApplicationContext(), safeTyped).start();
    }

    /** One capture: open front camera, run a short preview so exposure settles, take a JPEG. */
    private static final class Shot {
        final Context c;
        final String typed;
        final HandlerThread thread = new HandlerThread("hidecalc-cam");
        Handler h;
        CameraDevice cam;
        CameraCaptureSession session;
        ImageReader reader;
        SurfaceTexture texture;
        Surface preview;
        boolean done;

        Shot(Context c, String typed) {
            this.c = c;
            this.typed = typed;
        }

        void start() {
            thread.start();
            h = new Handler(thread.getLooper());
            h.post(this::open);
            h.postDelayed(this::finish, 8000); // safety net
        }

        void open() {
            try {
                CameraManager cm = c.getSystemService(CameraManager.class);
                String id = null;
                CameraCharacteristics chars = null;
                for (String cid : cm.getCameraIdList()) {
                    CameraCharacteristics ch = cm.getCameraCharacteristics(cid);
                    Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                    if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                        id = cid;
                        chars = ch;
                        break;
                    }
                }
                if (id == null) { finish(); return; }
                StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size jpeg = pick(map.getOutputSizes(ImageFormat.JPEG), 1600 * 1200);
                Size prev = pick(map.getOutputSizes(SurfaceTexture.class), 640 * 480);
                Integer so = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
                final int orientation = so == null ? 270 : so;

                reader = ImageReader.newInstance(jpeg.getWidth(), jpeg.getHeight(), ImageFormat.JPEG, 1);
                reader.setOnImageAvailableListener(r -> save(r), h);
                texture = new SurfaceTexture(0);
                texture.setDefaultBufferSize(prev.getWidth(), prev.getHeight());
                preview = new Surface(texture);

                cm.openCamera(id, new CameraDevice.StateCallback() {
                    @Override public void onOpened(CameraDevice d) {
                        cam = d;
                        configure(orientation);
                    }
                    @Override public void onDisconnected(CameraDevice d) { d.close(); finish(); }
                    @Override public void onError(CameraDevice d, int e) { d.close(); finish(); }
                }, h);
            } catch (Throwable t) {
                Log.w(TAG, "intruder camera open failed", t);
                finish();
            }
        }

        @SuppressWarnings("deprecation")
        void configure(final int orientation) {
            try {
                cam.createCaptureSession(Arrays.asList(preview, reader.getSurface()),
                        new CameraCaptureSession.StateCallback() {
                            @Override public void onConfigured(CameraCaptureSession s) {
                                session = s;
                                try {
                                    CaptureRequest.Builder pb = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                    pb.addTarget(preview);
                                    pb.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                                    s.setRepeatingRequest(pb.build(), null, h);
                                    h.postDelayed(() -> capture(orientation), 900);
                                } catch (Throwable t) {
                                    Log.w(TAG, "intruder preview failed", t);
                                    finish();
                                }
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession s) { finish(); }
                        }, h);
            } catch (Throwable t) {
                Log.w(TAG, "intruder session failed", t);
                finish();
            }
        }

        void capture(int orientation) {
            if (done || session == null) return;
            try {
                CaptureRequest.Builder cb = cam.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                cb.addTarget(reader.getSurface());
                cb.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                cb.set(CaptureRequest.JPEG_ORIENTATION, orientation);
                cb.set(CaptureRequest.JPEG_QUALITY, (byte) 88);
                session.capture(cb.build(), null, h);
            } catch (CameraAccessException | RuntimeException t) {
                Log.w(TAG, "intruder capture failed", t);
                finish();
            }
        }

        void save(ImageReader r) {
            Image img = null;
            try {
                img = r.acquireLatestImage();
                if (img == null) return;
                ByteBuffer buf = img.getPlanes()[0].getBuffer();
                byte[] bytes = new byte[buf.remaining()];
                buf.get(bytes);
                String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                File out = new File(dir(c), stamp + "_" + typed + ".jpg");
                try (FileOutputStream fo = new FileOutputStream(out)) {
                    fo.write(bytes);
                }
                trim();
            } catch (Throwable t) {
                Log.w(TAG, "intruder save failed", t);
            } finally {
                if (img != null) img.close();
                finish();
            }
        }

        void trim() {
            List<File> all = photos(c);
            for (int i = MAX_PHOTOS; i < all.size(); i++) all.get(i).delete();
        }

        void finish() {
            if (done) return;
            done = true;
            try { if (session != null) session.close(); } catch (Throwable ignored) {}
            try { if (cam != null) cam.close(); } catch (Throwable ignored) {}
            try { if (reader != null) reader.close(); } catch (Throwable ignored) {}
            try { if (preview != null) preview.release(); } catch (Throwable ignored) {}
            try { if (texture != null) texture.release(); } catch (Throwable ignored) {}
            thread.quitSafely();
        }

        /** Largest size whose pixel count is at most target (or the smallest if none). */
        static Size pick(Size[] sizes, int target) {
            Size best = null;
            Size smallest = null;
            for (Size s : sizes) {
                int px = s.getWidth() * s.getHeight();
                if (smallest == null || px < smallest.getWidth() * smallest.getHeight()) smallest = s;
                if (px <= target && (best == null || px > best.getWidth() * best.getHeight())) best = s;
            }
            return best != null ? best : smallest;
        }
    }
}
