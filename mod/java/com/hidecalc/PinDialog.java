package com.hidecalc;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Full-screen "set a code" page: dots + number pad, enter twice to confirm. */
final class PinDialog {
    private static final int MAX = 8;
    private static final int MIN = 4;

    private final Activity mA;
    private final boolean mDecoy;
    private final Runnable mOnDone;
    private final Dialog mDialog;
    private final TextView mTitle;
    private final TextView mHint;
    private final LinearLayout mDots;
    private final StringBuilder mTyped = new StringBuilder();
    private String mFirst;

    static void show(Activity a, String title, String explain, boolean decoy, Runnable onDone) {
        new PinDialog(a, title, explain, decoy, onDone).mDialog.show();
    }

    private PinDialog(Activity a, String title, String explain, boolean decoy, Runnable onDone) {
        mA = a;
        mDecoy = decoy;
        mOnDone = onDone;

        LinearLayout root = Ui.vbox(a);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        root.addView(Ui.header(a, "", null, v -> this.mDialog.dismiss()));

        TextView lock = Ui.text(a, "🔒", 24, Ui.TEXT, false);
        lock.setGravity(Gravity.CENTER);
        lock.setBackground(Ui.oval(Ui.SURFACE_2, 0, 0));
        root.addView(lock, new LinearLayout.LayoutParams(Ui.dp(a, 52), Ui.dp(a, 52)));

        mTitle = Ui.text(a, title, 22, Ui.TEXT, true);
        mTitle.setGravity(Gravity.CENTER);
        mTitle.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 4));
        root.addView(mTitle);

        mHint = Ui.text(a, explain, 14, Ui.TEXT_2, false);
        mHint.setGravity(Gravity.CENTER);
        mHint.setPadding(Ui.dp(a, 32), 0, Ui.dp(a, 32), 0);
        root.addView(mHint, new LinearLayout.LayoutParams(-1, -2));

        mDots = Ui.hbox(a);
        mDots.setGravity(Gravity.CENTER);
        mDots.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, Ui.dp(a, 44));
        dl.topMargin = Ui.dp(a, 12);
        root.addView(mDots, dl);

        root.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1f));
        root.addView(keypad(), new LinearLayout.LayoutParams(-1, -2));

        mDialog = Ui.page(a, root);
        updateDots();
    }

    private View keypad() {
        String[][] keys = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"⌫", "0", "✓"}};
        LinearLayout pad = Ui.vbox(mA);
        pad.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        pad.setPadding(Ui.dp(mA, 24), 0, Ui.dp(mA, 24), Ui.dp(mA, 12));
        for (String[] row : keys) {
            LinearLayout r = Ui.hbox(mA);
            r.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            for (final String k : row) {
                boolean ok = k.equals("✓");
                TextView b = Ui.text(mA, k, ok ? 24 : 26, ok ? Color.BLACK : Ui.TEXT, false);
                b.setGravity(Gravity.CENTER);
                int size = Ui.dp(mA, 60);
                b.setBackground(Ui.press(ok ? Ui.oval(Ui.ACCENT, 0, 0)
                        : k.equals("⌫") ? new ColorDrawable(Color.TRANSPARENT)
                        : Ui.oval(Ui.SURFACE, 0, 0), size / 2f));
                b.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    onKey(k);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
                LinearLayout cell = Ui.hbox(mA);
                cell.setGravity(Gravity.CENTER);
                cell.addView(b, lp);
                r.addView(cell, new LinearLayout.LayoutParams(0, Ui.dp(mA, 68), 1f));
            }
            pad.addView(r);
        }
        return pad;
    }

    private void onKey(String k) {
        if (k.equals("⌫")) {
            if (mTyped.length() > 0) mTyped.setLength(mTyped.length() - 1);
        } else if (k.equals("✓")) {
            submit();
            return;
        } else if (mTyped.length() < MAX) {
            mTyped.append(k);
        }
        updateDots();
    }

    private void submit() {
        String code = mTyped.toString();
        if (mFirst == null) {
            if (code.length() < MIN) { error("הקוד צריך להיות לפחות " + MIN + " ספרות"); return; }
            if (code.startsWith("0")) { error("הקוד לא יכול להתחיל ב-0"); return; }
            if (code.equals(HiddenApps.getCode(!mDecoy))) { error("הקוד הזה כבר בשימוש"); return; }
            mFirst = code;
            mTyped.setLength(0);
            mTitle.setText("הקלד שוב לאישור");
            mHint.setTextColor(Ui.TEXT_2);
            mHint.setText("כדי לוודא שלא הייתה טעות");
            updateDots();
        } else if (!code.equals(mFirst)) {
            mFirst = null;
            mTyped.setLength(0);
            mTitle.setText("נסה שוב");
            error("הקודים לא תאמו. הקלד קוד חדש");
            updateDots();
        } else {
            HiddenApps.setCode(mDecoy, code);
            Toast.makeText(mA, "הקוד נשמר", Toast.LENGTH_SHORT).show();
            mDialog.dismiss();
            if (mOnDone != null) mOnDone.run();
        }
    }

    private void error(String msg) {
        mHint.setTextColor(Ui.DANGER);
        mHint.setText(msg);
        mDots.animate().cancel();
        mDots.setTranslationX(0);
        float d = Ui.dp(mA, 10);
        mDots.animate().translationX(d).setDuration(50).withEndAction(() ->
                mDots.animate().translationX(-d).setDuration(80).withEndAction(() ->
                        mDots.animate().translationX(0).setDuration(50).start()).start()).start();
        mDots.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void updateDots() {
        mDots.removeAllViews();
        int shown = Math.max(MIN, mTyped.length());
        for (int i = 0; i < shown; i++) {
            View dot = new View(mA);
            boolean on = i < mTyped.length();
            dot.setBackground(on ? Ui.oval(Ui.ACCENT, 0, 0) : Ui.oval(Color.TRANSPARENT, Ui.dp(mA, 2), 0xFF4A505A));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(mA, 14), Ui.dp(mA, 14));
            lp.setMargins(Ui.dp(mA, 8), 0, Ui.dp(mA, 8), 0);
            mDots.addView(dot, lp);
        }
    }
}
