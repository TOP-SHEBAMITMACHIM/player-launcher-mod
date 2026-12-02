package com.hidecalc;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shown over a locked app. See {@link AppLock}. */
public class LockActivity extends Activity {
    static final String EXTRA_PKG = "pkg";
    static final String EXTRA_MODE = "mode";

    private String mPkg;
    private CharSequence mLabel = "";
    private Drawable mIcon;
    private final StringBuilder mTyped = new StringBuilder();
    private LinearLayout mDots;
    private TextView mHint;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        HiddenApps.init(this);
        Ui.secure(getWindow());
        mPkg = getIntent().getStringExtra(EXTRA_PKG);
        String mode = getIntent().getStringExtra(EXTRA_MODE);
        if (mPkg == null) { finish(); return; }
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(mPkg, 0);
            mLabel = pm.getApplicationLabel(ai);
            mIcon = pm.getApplicationIcon(ai);
        } catch (PackageManager.NameNotFoundException e) {
            finish();
            return;
        }
        if (AppLock.MODE_FAKE.equals(mode)) buildFake();
        else buildPin();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String pkg = i.getStringExtra(EXTRA_PKG);
        if (pkg != null && !pkg.equals(mPkg)) {
            // A different locked app came to front: rebuild for it.
            setIntent(i);
            recreate();
        }
    }

    // ------------------------------------------------------------------ result

    private void unlock() {
        AppLock.markUnlocked(mPkg);
        finish();
        overridePendingTransition(0, 0);
    }

    /** Leave without unlocking: go to the home screen so the app stays covered. */
    private void goHome() {
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    public void onBackPressed() {
        goHome();
    }

    /** Checks a code. Real code unlocks; a wrong code counts toward the lockout and takes a photo. */
    private boolean tryCode(String typed, boolean submit) {
        String real = HiddenApps.getCode(false);
        if (real == null) { unlock(); return true; }
        if (!submit) {
            // Unlock as soon as the right code is typed (no need to press ✓). Respect the lockout.
            if (typed.equals(real) && HiddenApps.checkCode(typed) == HiddenApps.CODE_REAL) {
                unlock();
                return true;
            }
            return false;
        }
        int r = HiddenApps.checkCode(typed);
        if (r == HiddenApps.CODE_REAL) { unlock(); return true; }
        if (r == HiddenApps.CODE_WRONG) IntruderCam.snap(this, typed);
        return false;
    }

    // ------------------------------------------------------------------ PIN style

    private void buildPin() {
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        LinearLayout root = Ui.vbox(this);
        root.setBackgroundColor(Ui.BG);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 0.6f));

        ImageView icon = new ImageView(this);
        icon.setImageDrawable(mIcon);
        root.addView(icon, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView t = Ui.text(this, mLabel + " נעולה", 20, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(24), dp(12), dp(24), dp(4));
        root.addView(t);
        mHint = Ui.text(this, "הקלד את הקוד כדי לפתוח", 14, Ui.TEXT_2, false);
        mHint.setGravity(Gravity.CENTER);
        root.addView(mHint);

        mDots = Ui.hbox(this);
        mDots.setGravity(Gravity.CENTER);
        mDots.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, dp(44));
        dl.topMargin = dp(8);
        root.addView(mDots, dl);
        updateDots();

        root.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        root.addView(keypad(), new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
    }

    private View keypad() {
        String[][] keys = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"⌫", "0", "✓"}};
        LinearLayout pad = Ui.vbox(this);
        pad.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        pad.setPadding(dp(24), 0, dp(24), dp(16));
        for (String[] row : keys) {
            LinearLayout r = Ui.hbox(this);
            r.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            for (final String k : row) {
                boolean ok = k.equals("✓");
                TextView bt = Ui.text(this, k, ok ? 24 : 26, ok ? Color.BLACK : Ui.TEXT, false);
                bt.setGravity(Gravity.CENTER);
                int size = dp(60);
                bt.setBackground(Ui.press(ok ? Ui.oval(Ui.ACCENT, 0, 0)
                        : k.equals("⌫") ? new ColorDrawable(Color.TRANSPARENT)
                        : Ui.oval(Ui.SURFACE, 0, 0), size / 2f));
                bt.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    onPinKey(k);
                });
                LinearLayout cell = Ui.hbox(this);
                cell.setGravity(Gravity.CENTER);
                cell.addView(bt, new LinearLayout.LayoutParams(size, size));
                r.addView(cell, new LinearLayout.LayoutParams(0, dp(68), 1f));
            }
            pad.addView(r);
        }
        return pad;
    }

    private void onPinKey(String k) {
        if (k.equals("⌫")) {
            if (mTyped.length() > 0) mTyped.setLength(mTyped.length() - 1);
        } else if (k.equals("✓")) {
            if (mTyped.length() == 0) return;
            if (!tryCode(mTyped.toString(), true)) {
                mTyped.setLength(0);
                mHint.setTextColor(Ui.DANGER);
                mHint.setText("קוד שגוי");
                shake(mDots);
            }
        } else if (mTyped.length() < 12) {
            mTyped.append(k);
            if (tryCode(mTyped.toString(), false)) return;
        }
        updateDots();
    }

    private void updateDots() {
        mDots.removeAllViews();
        int shown = Math.max(4, mTyped.length());
        for (int i = 0; i < shown; i++) {
            View dot = new View(this);
            boolean on = i < mTyped.length();
            dot.setBackground(on ? Ui.oval(Ui.ACCENT, 0, 0) : Ui.oval(Color.TRANSPARENT, dp(2), 0xFF4A505A));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(14), dp(14));
            lp.setMargins(dp(8), 0, dp(8), 0);
            mDots.addView(dot, lp);
        }
    }

    // ------------------------------------------------------------------ fake "not compatible" style

    // Colors sampled from this device's real system crash dialog (MTK, Android 13).
    private static final int FAKE_CARD = 0xFFF2F0F4;
    private static final int FAKE_TEXT = 0xFF1B1B1F;
    private static final int FAKE_ACCENT = 0xFF4D5C92;

    private void buildFake() {
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        // Dim whatever is behind (the home screen), exactly like a real system dialog.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().setDimAmount(0.5f);

        FrameLayout root = new FrameLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setOnClickListener(v -> { }); // taps outside the card do nothing (like a modal dialog)

        LinearLayout card = Ui.vbox(this);
        card.setBackground(Ui.rounded(FAKE_CARD, dp(2)));
        card.setElevation(dp(10));
        card.setPadding(0, dp(26), 0, dp(8));

        TextView title = Ui.text(this, "‏האפליקציה " + mLabel + " הפסיקה", 19, FAKE_TEXT, false);
        title.setGravity(Gravity.CENTER);
        title.setPadding(dp(24), 0, dp(24), dp(20));
        card.addView(title);

        // Hidden code field, revealed by a long press on "סגירת האפליקציה".
        final EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setImeOptions(EditorInfo.IME_ACTION_DONE);
        code.setTextColor(FAKE_TEXT);
        code.setTextDirection(View.TEXT_DIRECTION_LTR);
        code.setGravity(Gravity.CENTER);
        code.setBackground(Ui.rounded(0xFFE4E1E9, dp(10)));
        code.setPadding(dp(12), dp(10), dp(12), dp(10));
        code.setVisibility(View.GONE);
        code.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable e) { tryCode(e.toString(), false); }
        });
        code.setOnEditorActionListener((v, action, ev) -> {
            boolean go = action == EditorInfo.IME_ACTION_DONE
                    || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_UP);
            if (!go) return false;
            String s = code.getText().toString();
            if (!s.isEmpty() && !tryCode(s, true)) goHome(); // wrong: behave like the real dialog
            return true;
        });

        card.addView(fakeButton("פרטי אפליקציה", R("hc_ic_info"), v -> goHome(), null));
        card.addView(fakeButton("סגירת האפליקציה", R("hc_ic_close"), v -> goHome(), v -> {
            code.setVisibility(View.VISIBLE);
            code.requestFocus();
            InputMethodManager imm = getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(code, InputMethodManager.SHOW_IMPLICIT);
            return true;
        }));

        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.setMargins(dp(16), dp(4), dp(16), dp(8));
        card.addView(code, cl);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(300), -2, Gravity.CENTER);
        root.addView(card, lp);
        setContentView(root);
    }

    /** A full-width row that looks like one of the system dialog's action buttons. */
    private View fakeButton(String label, int iconRes, View.OnClickListener tap, View.OnLongClickListener hold) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setMinimumHeight(dp(48));
        row.setBackground(Ui.press(new ColorDrawable(Color.TRANSPARENT), 0));
        ImageView iv = new ImageView(this);
        if (iconRes != 0) iv.setImageResource(iconRes);
        row.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView t = Ui.text(this, label, 16, FAKE_TEXT, false);
        t.setPadding(dp(14), 0, 0, 0);
        row.addView(t);
        row.setOnClickListener(tap);
        if (hold != null) row.setOnLongClickListener(hold);
        return row;
    }

    private int R(String name) {
        return getResources().getIdentifier(name, "drawable", getPackageName());
    }

    // ------------------------------------------------------------------ helpers

    private void shake(View v) {
        float d = dp(10);
        v.animate().translationX(d).setDuration(50).withEndAction(() ->
                v.animate().translationX(-d).setDuration(80).withEndAction(() ->
                        v.animate().translationX(0).setDuration(50).start()).start()).start();
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }
}
