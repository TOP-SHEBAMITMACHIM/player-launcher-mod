package com.hidecalc;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.List;

/** Full-screen photo viewer: pinch / double-tap to zoom, swipe to move between photos. */
final class ImageViewer {
    private final Activity mA;
    private final List<File> mFiles;
    private int mIndex;
    private final ZoomView mImage;
    private final TextView mTitle;
    private final TextView mCounter;

    static void show(Activity a, List<File> files, int index, Runnable onClose) {
        if (files.isEmpty()) return;
        ImageViewer v = new ImageViewer(a, files, Math.max(0, index));
        FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(Color.BLACK);
        root.addView(v.mImage, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout top = Ui.hbox(a);
        top.setBackgroundColor(0x99000000);
        top.setPadding(Ui.dp(a, 8), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 4));
        final Dialog[] d = new Dialog[1];
        TextView back = Ui.text(a, "→", 24, Color.WHITE, false);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(x -> d[0].dismiss());
        top.addView(back, new LinearLayout.LayoutParams(Ui.dp(a, 48), Ui.dp(a, 48)));
        LinearLayout titles = Ui.vbox(a);
        titles.addView(v.mTitle);
        titles.addView(v.mCounter);
        top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        v.mImage.setOnClickListener(x -> top.setVisibility(top.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        d[0] = Ui.page(a, root);
        if (d[0].getWindow() != null) {
            d[0].getWindow().setStatusBarColor(Color.BLACK);
            d[0].getWindow().setNavigationBarColor(Color.BLACK);
        }
        if (onClose != null) d[0].setOnDismissListener(x -> onClose.run());
        v.load();
        d[0].show();
    }

    private ImageViewer(Activity a, List<File> files, int index) {
        mA = a;
        mFiles = files;
        mIndex = Math.min(index, files.size() - 1);
        mTitle = Ui.text(a, "", 15, Color.WHITE, true);
        mTitle.setSingleLine(true);
        mTitle.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        mCounter = Ui.text(a, "", 12, 0xFFBBBBBB, false);
        mImage = new ZoomView(a, dir -> {
            int next = mIndex + dir;
            if (next < 0 || next >= mFiles.size()) return;
            mIndex = next;
            load();
        });
    }

    private void load() {
        File f = mFiles.get(mIndex);
        mTitle.setText(f.getName());
        mCounter.setText((mIndex + 1) + " מתוך " + mFiles.size() + " · " + VaultFiles.human(f.length()));
        mImage.setBitmap(decode(f, mA.getResources().getDisplayMetrics().heightPixels * 2));
    }

    static Bitmap decode(File f, int maxSide) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = s;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
        if (b == null) return null;
        try { // respect EXIF rotation from the camera
            android.media.ExifInterface ex = new android.media.ExifInterface(f.getPath());
            int or = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            int deg = or == 6 ? 90 : or == 3 ? 180 : or == 8 ? 270 : 0;
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            }
        } catch (Exception ignored) {
        }
        return b;
    }

    interface Swipe { void go(int dir); }

    /** ImageView with pinch zoom, pan, double-tap zoom and swipe-to-next when not zoomed. */
    static final class ZoomView extends ImageView {
        private final Matrix mM = new Matrix();
        private float mBase = 1f;
        private float mScale = 1f;
        private final ScaleGestureDetector mScaleDet;
        private final GestureDetector mGest;

        ZoomView(Context c, final Swipe swipe) {
            super(c);
            setScaleType(ScaleType.MATRIX);
            mScaleDet = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    float f = d.getScaleFactor();
                    float next = Math.max(1f, Math.min(6f, mScale * f));
                    f = next / mScale;
                    mScale = next;
                    mM.postScale(f, f, d.getFocusX(), d.getFocusY());
                    clamp();
                    return true;
                }
            });
            mGest = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDoubleTap(MotionEvent e) {
                    if (mScale > 1.05f) fit();
                    else {
                        mScale = 2.5f;
                        mM.postScale(2.5f, 2.5f, e.getX(), e.getY());
                        clamp();
                    }
                    return true;
                }
                @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                    performClick();
                    return true;
                }
                @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                    if (mScale <= 1.01f) return false;
                    mM.postTranslate(-dx, -dy);
                    clamp();
                    return true;
                }
                @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                    if (mScale > 1.01f || a == null) return false;
                    float dx = b.getX() - a.getX();
                    if (Math.abs(dx) < 80 || Math.abs(vx) < Math.abs(vy)) return false;
                    // Hebrew (RTL) reading: swipe right = next photo
                    swipe.go(dx > 0 ? 1 : -1);
                    return true;
                }
            });
        }

        void setBitmap(Bitmap b) {
            setImageBitmap(b);
            post(this::fit);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            fit();
        }

        private void fit() {
            if (getDrawable() == null || getWidth() == 0) return;
            float dw = getDrawable().getIntrinsicWidth();
            float dh = getDrawable().getIntrinsicHeight();
            mBase = Math.min(getWidth() / dw, getHeight() / dh);
            mScale = 1f;
            mM.reset();
            mM.postScale(mBase, mBase);
            mM.postTranslate((getWidth() - dw * mBase) / 2f, (getHeight() - dh * mBase) / 2f);
            setImageMatrix(mM);
        }

        private void clamp() {
            if (getDrawable() == null) return;
            RectF r = new RectF(0, 0, getDrawable().getIntrinsicWidth(), getDrawable().getIntrinsicHeight());
            mM.mapRect(r);
            float dx = 0, dy = 0;
            if (r.width() <= getWidth()) dx = (getWidth() - r.width()) / 2f - r.left;
            else if (r.left > 0) dx = -r.left;
            else if (r.right < getWidth()) dx = getWidth() - r.right;
            if (r.height() <= getHeight()) dy = (getHeight() - r.height()) / 2f - r.top;
            else if (r.top > 0) dy = -r.top;
            else if (r.bottom < getHeight()) dy = getHeight() - r.bottom;
            mM.postTranslate(dx, dy);
            setImageMatrix(mM);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            mScaleDet.onTouchEvent(e);
            mGest.onTouchEvent(e);
            return true;
        }

        @Override public boolean performClick() {
            return super.performClick();
        }
    }
}
