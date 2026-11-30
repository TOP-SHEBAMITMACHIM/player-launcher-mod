package com.hidecalc;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** A working calculator. Typing the secret code and pressing "=" opens the hidden-apps screen. */
public class CalculatorActivity extends Activity {
    private TextView mHistory;
    private TextView mDisplay;
    private TextView mResult;
    private final StringBuilder mExpr = new StringBuilder();
    private boolean mJustEvaluated;

    private static final int MAX_LEN = 40;
    private static final int C_DIGIT = 0xFF333333;
    private static final int C_FN = 0xFFA5A5A5;
    private static final int C_OP = 0xFFFF9F0A;

    private static final String[][] KEYS = {
            {"AC", "⌫", "%", "÷"},
            {"7", "8", "9", "×"},
            {"4", "5", "6", "−"},
            {"1", "2", "3", "+"},
            {"±", "0", ".", "="},
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        HiddenApps.init(this);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int pad = dp(14);
        root.setPadding(pad, pad, pad, pad);

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setGravity(Gravity.BOTTOM);
        screen.setPadding(dp(8), 0, dp(8), 0);

        mHistory = line(0xFF8E8E93, 18);
        screen.addView(mHistory, new LinearLayout.LayoutParams(-1, -2));

        mDisplay = line(Color.WHITE, 64);
        mDisplay.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        mDisplay.setAutoSizeTextTypeUniformWithConfiguration(24, 56, 2, TypedValue.COMPLEX_UNIT_SP);
        screen.addView(mDisplay, new LinearLayout.LayoutParams(-1, dp(70)));

        mResult = line(0xFF8E8E93, 24);
        mResult.setIncludeFontPadding(true);
        screen.addView(mResult, new LinearLayout.LayoutParams(-1, -2));
        root.addView(screen, new LinearLayout.LayoutParams(-1, 0, 2.4f));

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (String[] row : KEYS) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (String k : row) r.addView(makeKey(k), keyParams());
            grid.addView(r, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 5f));
        setContentView(root);
        refresh();

        if (HiddenApps.getCode(false) == null) {
            showCodeDialog(this, "הגדרת קוד סודי",
                    "כדי לפתוח את האפליקציות המוסתרות: מקלידים את הקוד במחשבון ולוחצים =", false, null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyDisguiseToTask(this);
    }

    /** Recents shows the disguise app's name/icon instead of "מחשבון". */
    static void applyDisguiseToTask(Activity a) {
        try {
            String pkg = HiddenApps.getDisguise();
            if (pkg == null) return;
            android.content.pm.PackageManager pm = a.getPackageManager();
            android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            android.graphics.drawable.Drawable d = pm.getApplicationIcon(ai);
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                    96, 96, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
            d.setBounds(0, 0, 96, 96);
            d.draw(cv);
            a.setTaskDescription(new android.app.ActivityManager.TaskDescription(
                    pm.getApplicationLabel(ai).toString(), bmp));
        } catch (Throwable ignored) {
        }
    }

    private TextView line(int color, int sp) {
        TextView t = new TextView(this);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.START);
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        return t;
    }

    private LinearLayout.LayoutParams keyParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        int m = dp(5);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    private Button makeKey(final String k) {
        Button btn = new Button(this);
        btn.setText(k);
        btn.setAllCaps(false);
        btn.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, k.equals("AC") ? 22 : 28);
        btn.setPadding(0, 0, 0, 0);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setStateListAnimator(null);
        boolean op = "÷×−+=".contains(k);
        boolean fn = k.equals("AC") || k.equals("⌫") || k.equals("%");
        int color = op ? C_OP : fn ? C_FN : C_DIGIT;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(40));
        bg.setColor(color);
        btn.setBackground(new RippleDrawable(
                ColorStateList.valueOf(fn ? 0x55FFFFFF : 0x40FFFFFF), bg, null));
        btn.setTextColor(fn ? Color.BLACK : Color.WHITE);
        btn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            onKey(k);
        });
        if (k.equals("⌫")) {
            btn.setOnLongClickListener(v -> { onKey("AC"); return true; });
        }
        return btn;
    }

    private void onKey(String k) {
        char c = k.charAt(0);
        switch (k) {
            case "AC":
                mExpr.setLength(0);
                mHistory.setText("");
                mJustEvaluated = false;
                break;
            case "⌫":
                if (mJustEvaluated) { mExpr.setLength(0); mJustEvaluated = false; }
                else if (mExpr.length() > 0) mExpr.setLength(mExpr.length() - 1);
                break;
            case "=":
                onEquals();
                return;
            case "±":
                toggleSign();
                mJustEvaluated = false;
                break;
            case "%":
                if (mExpr.length() == 0 || !Character.isDigit(last())) return;
                mExpr.append('%');
                mJustEvaluated = false;
                break;
            case ".":
                if (mJustEvaluated) { mExpr.setLength(0); mJustEvaluated = false; }
                if (currentNumber().contains(".")) return;
                if (mExpr.length() == 0 || !Character.isDigit(last())) mExpr.append('0');
                mExpr.append('.');
                break;
            default:
                if (isBinaryOp(c)) {
                    mJustEvaluated = false;
                    if (mExpr.length() == 0) {
                        if (c == '−') mExpr.append(c);
                        break;
                    }
                    if (isBinaryOp(last())) mExpr.setLength(mExpr.length() - 1);
                    if (mExpr.length() == 0 || last() == '.') break;
                    mExpr.append(c);
                } else { // digit
                    if (mJustEvaluated) { mExpr.setLength(0); mJustEvaluated = false; }
                    if (mExpr.length() > 0 && last() == '%') mExpr.append('×');
                    if (currentNumber().equals("0")) mExpr.setLength(mExpr.length() - 1);
                    if (mExpr.length() >= MAX_LEN) return;
                    mExpr.append(c);
                }
        }
        refresh();
    }

    private char last() {
        return mExpr.charAt(mExpr.length() - 1);
    }

    /** Digits/dot of the number currently being typed (without sign). */
    private String currentNumber() {
        int i = mExpr.length();
        while (i > 0 && (Character.isDigit(mExpr.charAt(i - 1)) || mExpr.charAt(i - 1) == '.')) i--;
        return mExpr.substring(i);
    }

    private void toggleSign() {
        int end = mExpr.length();
        if (end > 0 && last() == '%') end--;
        int i = end;
        while (i > 0 && (Character.isDigit(mExpr.charAt(i - 1)) || mExpr.charAt(i - 1) == '.')) i--;
        if (i == end) return; // no number to toggle
        boolean negated = i > 0 && mExpr.charAt(i - 1) == '−'
                && (i == 1 || isBinaryOp(mExpr.charAt(i - 2)));
        if (negated) mExpr.deleteCharAt(i - 1);
        else mExpr.insert(i, '−');
    }

    private void onEquals() {
        if (!hasOp(mExpr) && mExpr.length() > 0) {
            int which = HiddenApps.checkCode(mExpr.toString());
            if (which != HiddenApps.CODE_NONE) {
                mExpr.setLength(0);
                mHistory.setText("");
                mJustEvaluated = false;
                refresh();
                startActivity(new Intent(this, HiddenAppsActivity.class)
                        .putExtra(HiddenAppsActivity.EXTRA_DECOY, which == HiddenApps.CODE_DECOY));
                return;
            }
        }
        if (mExpr.length() == 0 || !hasOp(mExpr)) return;
        String r = evaluate(mExpr.toString());
        if (r == null) {
            mResult.setText("שגיאה");
            return;
        }
        mHistory.setText(pretty(mExpr.toString()) + " =");
        mExpr.setLength(0);
        mExpr.append(r);
        mJustEvaluated = true;
        refresh();
    }

    private void refresh() {
        mDisplay.setText(mExpr.length() == 0 ? "0" : pretty(mExpr.toString()));
        String r = hasOp(mExpr) && !mJustEvaluated ? evaluate(mExpr.toString()) : null;
        mResult.setText(r == null ? "" : pretty(r));
    }

    /** Adds thousands separators to every number in the expression. */
    private static String pretty(String s) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (Character.isDigit(c)) {
                int j = i;
                while (j < s.length() && Character.isDigit(s.charAt(j))) j++;
                String intPart = s.substring(i, j);
                for (int k = 0; k < intPart.length(); k++) {
                    if (k > 0 && (intPart.length() - k) % 3 == 0) out.append(',');
                    out.append(intPart.charAt(k));
                }
                if (j < s.length() && s.charAt(j) == '.') {
                    int f = j + 1;
                    while (f < s.length() && Character.isDigit(s.charAt(f))) f++;
                    out.append(s, j, f);
                    j = f;
                }
                i = j;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static boolean isBinaryOp(char c) {
        return c == '+' || c == '−' || c == '×' || c == '÷';
    }

    private static boolean hasOp(CharSequence s) {
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isBinaryOp(c) || c == '%') return true;
        }
        return false;
    }

    // ---------- tiny expression evaluator: + − × ÷ % with precedence ----------
    private String mSrc;
    private int mPos;

    private String evaluate(String s) {
        if (s.isEmpty()) return null;
        mSrc = s;
        mPos = 0;
        try {
            double v = parseSum();
            if (mPos != mSrc.length() || Double.isNaN(v) || Double.isInfinite(v)) return null;
            return format(v);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private double parseSum() {
        double v = parseProduct();
        while (mPos < mSrc.length()) {
            char c = mSrc.charAt(mPos);
            if (c == '+') { mPos++; v += parseProduct(); }
            else if (c == '−') { mPos++; v -= parseProduct(); }
            else break;
        }
        return v;
    }

    private double parseProduct() {
        double v = parseUnary();
        while (mPos < mSrc.length()) {
            char c = mSrc.charAt(mPos);
            if (c == '×') { mPos++; v *= parseUnary(); }
            else if (c == '÷') { mPos++; v /= parseUnary(); }
            else break;
        }
        return v;
    }

    private double parseUnary() {
        if (mPos < mSrc.length() && mSrc.charAt(mPos) == '−') { mPos++; return -parseUnary(); }
        double v = parseNumber();
        while (mPos < mSrc.length() && mSrc.charAt(mPos) == '%') { mPos++; v /= 100; }
        return v;
    }

    private double parseNumber() {
        int start = mPos;
        while (mPos < mSrc.length() && (Character.isDigit(mSrc.charAt(mPos)) || mSrc.charAt(mPos) == '.')) mPos++;
        if (start == mPos) throw new IllegalStateException();
        return Double.parseDouble(mSrc.substring(start, mPos));
    }

    private static String format(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v).replace('-', '−');
        String s = String.format(java.util.Locale.US, "%.10f", v);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.replace('-', '−');
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Shared with the hidden-apps screen. decoy=true edits the decoy code. */
    static void showCodeDialog(final Activity a, String title, String msg, final boolean decoy,
            final Runnable onDone) {
        final EditText first = new EditText(a);
        first.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        first.setHint("קוד חדש (4+ ספרות)");
        final EditText second = new EditText(a);
        second.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        second.setHint("הקלד שוב את הקוד");
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(20 * a.getResources().getDisplayMetrics().density);
        box.setPadding(p, p / 2, p, 0);
        box.addView(first);
        box.addView(second);

        AlertDialog.Builder bld = new AlertDialog.Builder(a)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("שמור", null)
                .setNegativeButton("ביטול", null);
        if (msg != null) bld.setMessage(msg);
        final AlertDialog d = bld.create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String c1 = first.getText().toString();
            String c2 = second.getText().toString();
            String other = HiddenApps.getCode(!decoy);
            if (c1.length() < 4) {
                Toast.makeText(a, "הקוד חייב להיות לפחות 4 ספרות", Toast.LENGTH_SHORT).show();
            } else if (c1.startsWith("0")) {
                Toast.makeText(a, "הקוד לא יכול להתחיל ב-0", Toast.LENGTH_SHORT).show();
            } else if (!c1.equals(c2)) {
                Toast.makeText(a, "הקודים לא תואמים", Toast.LENGTH_SHORT).show();
            } else if (c1.equals(other)) {
                Toast.makeText(a, "הקוד הזה כבר בשימוש", Toast.LENGTH_SHORT).show();
            } else {
                HiddenApps.setCode(decoy, c1);
                Toast.makeText(a, "הקוד נשמר", Toast.LENGTH_SHORT).show();
                d.dismiss();
                if (onDone != null) onDone.run();
            }
        }));
        d.show();
    }
}
