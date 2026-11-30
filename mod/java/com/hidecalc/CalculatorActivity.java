package com.hidecalc;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** A working calculator. Typing the secret code and pressing "=" opens the hidden-apps screen. */
public class CalculatorActivity extends Activity {
    private TextView mDisplay;
    private TextView mResult;
    private final StringBuilder mExpr = new StringBuilder();

    private static final String[][] KEYS = {
            {"C", "⌫", "%", "÷"},
            {"7", "8", "9", "×"},
            {"4", "5", "6", "−"},
            {"1", "2", "3", "+"},
            {"00", "0", ".", "="},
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
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);

        mDisplay = new TextView(this);
        mDisplay.setTextColor(Color.WHITE);
        mDisplay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
        mDisplay.setGravity(Gravity.END | Gravity.BOTTOM);
        mDisplay.setSingleLine(true);
        mDisplay.setTextDirection(View.TEXT_DIRECTION_LTR);
        mDisplay.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.addView(mDisplay, new LinearLayout.LayoutParams(-1, 0, 2f));

        mResult = new TextView(this);
        mResult.setTextColor(0xFF9E9E9E);
        mResult.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        mResult.setGravity(Gravity.END);
        mResult.setSingleLine(true);
        mResult.setTextDirection(View.TEXT_DIRECTION_LTR);
        root.addView(mResult, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        for (String[] row : KEYS) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            for (String k : row) r.addView(makeKey(k), keyParams());
            grid.addView(r, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 5f));
        setContentView(root);

        if (HiddenApps.getCode() == null) showSetCodeDialog(this, null);
    }

    private LinearLayout.LayoutParams keyParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        int m = dp(4);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    private Button makeKey(final String k) {
        Button btn = new Button(this);
        btn.setText(k);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        btn.setTypeface(Typeface.DEFAULT);
        btn.setPadding(0, 0, 0, 0);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        boolean op = "÷×−+=".contains(k);
        boolean fn = "C⌫%".contains(k);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(k.equals("=") ? 0xFFFF9800 : op ? 0xFF3A3A3A : fn ? 0xFF5A5A5A : 0xFF222222);
        btn.setBackground(bg);
        btn.setTextColor(op && !k.equals("=") ? 0xFFFF9800 : Color.WHITE);
        btn.setOnClickListener(v -> onKey(k));
        return btn;
    }

    private void onKey(String k) {
        switch (k) {
            case "C":
                mExpr.setLength(0);
                break;
            case "⌫":
                if (mExpr.length() > 0) mExpr.setLength(mExpr.length() - 1);
                break;
            case "=":
                onEquals();
                return;
            default:
                if (isOp(k.charAt(0)) && mExpr.length() > 0 && isOp(mExpr.charAt(mExpr.length() - 1))) {
                    mExpr.setLength(mExpr.length() - 1);
                }
                if (isOp(k.charAt(0)) && mExpr.length() == 0 && !k.equals("−")) return;
                mExpr.append(k);
        }
        refresh();
    }

    private void onEquals() {
        String code = HiddenApps.getCode();
        if (code != null && mExpr.toString().equals(code)) {
            mExpr.setLength(0);
            refresh();
            startActivity(new Intent(this, HiddenAppsActivity.class));
            return;
        }
        String r = evaluate(mExpr.toString());
        if (r != null) {
            mExpr.setLength(0);
            mExpr.append(r);
        } else {
            mResult.setText("שגיאה");
            return;
        }
        refresh();
        mResult.setText("");
    }

    private void refresh() {
        mDisplay.setText(mExpr.toString());
        String r = hasOp(mExpr) ? evaluate(mExpr.toString()) : null;
        mResult.setText(r == null ? "" : r);
    }

    private static boolean isOp(char c) {
        return c == '+' || c == '−' || c == '×' || c == '÷' || c == '%';
    }

    private static boolean hasOp(CharSequence s) {
        for (int i = 1; i < s.length(); i++) if (isOp(s.charAt(i))) return true;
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

    /** Shared with the hidden-apps screen for "change code". */
    static void showSetCodeDialog(final Activity a, final Runnable onDone) {
        final EditText first = new EditText(a);
        first.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        first.setHint("קוד חדש (לפחות 4 ספרות)");
        final EditText second = new EditText(a);
        second.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        second.setHint("הקלד שוב את הקוד");
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(20 * a.getResources().getDisplayMetrics().density);
        box.setPadding(p, p / 2, p, 0);
        box.addView(first);
        box.addView(second);

        final AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("הגדרת קוד סודי")
                .setMessage("כדי לפתוח את האפליקציות המוסתרות: מקלידים את הקוד במחשבון ולוחצים =")
                .setView(box)
                .setPositiveButton("שמור", null)
                .setNegativeButton("ביטול", null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String c1 = first.getText().toString();
            String c2 = second.getText().toString();
            if (c1.length() < 4) {
                Toast.makeText(a, "הקוד חייב להיות לפחות 4 ספרות", Toast.LENGTH_SHORT).show();
            } else if (!c1.equals(c2)) {
                Toast.makeText(a, "הקודים לא תואמים", Toast.LENGTH_SHORT).show();
            } else {
                HiddenApps.setCode(c1);
                Toast.makeText(a, "הקוד נשמר", Toast.LENGTH_SHORT).show();
                d.dismiss();
                if (onDone != null) onDone.run();
            }
        }));
        d.show();
    }
}
