package com.hidecalc;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small design kit shared by the vault screens: colors, text styles, cards, rows, full-screen pages. */
final class Ui {
    static final int BG = 0xFF0E1013;
    static final int SURFACE = 0xFF1A1D22;
    static final int SURFACE_2 = 0xFF252931;
    static final int DIVIDER = 0x14FFFFFF;
    static final int TEXT = 0xFFF2F3F5;
    static final int TEXT_2 = 0xFF9BA1AA;
    static final int ACCENT = 0xFFFF9F0A;
    static final int DANGER = 0xFFFF5C5C;

    private Ui() {}

    /** Test builds only: lets screenshots be taken to check the design (setprop debug.hidecalc.preview 1). */
    static final boolean PREVIEW = BuildFlags.DEBUG && "1".equals(sysprop("debug.hidecalc.preview"));

    private static String sysprop(String key) {
        try {
            return (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, key);
        } catch (Throwable t) {
            return null;
        }
    }

    static void secure(Window w) {
        if (w != null && !PREVIEW) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    static GradientDrawable oval(int fill, int strokePx, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    /** Ripple on top of a rounded background (or on nothing, masked to the rounded shape). */
    static Drawable press(Drawable content, float radiusPx) {
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), content,
                rounded(Color.WHITE, radiusPx));
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        t.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        return t;
    }

    static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** Big accent pill button. */
    static TextView primaryButton(Context c, CharSequence label, View.OnClickListener l) {
        TextView b = text(c, label, 16, Color.BLACK, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 20), dp(c, 14), dp(c, 20), dp(c, 14));
        b.setBackground(press(rounded(ACCENT, dp(c, 28)), dp(c, 28)));
        b.setOnClickListener(l);
        return b;
    }

    /** Subtle pill button (surface colored). */
    static TextView chipButton(Context c, CharSequence label, View.OnClickListener l) {
        TextView b = text(c, label, 14, TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 16), dp(c, 9), dp(c, 16), dp(c, 9));
        b.setBackground(press(rounded(SURFACE_2, dp(c, 20)), dp(c, 20)));
        b.setOnClickListener(l);
        return b;
    }

    /** Header with a back arrow and title (RTL: arrow on the right). */
    static LinearLayout header(Context c, CharSequence title, CharSequence subtitle, View.OnClickListener back) {
        LinearLayout h = hbox(c);
        h.setPadding(dp(c, 8), dp(c, 4), dp(c, 16), dp(c, 4));
        if (back != null) {
            TextView arrow = text(c, "→", 24, TEXT, false);
            arrow.setGravity(Gravity.CENTER);
            arrow.setBackground(press(new ColorDrawable(Color.TRANSPARENT), dp(c, 24)));
            arrow.setOnClickListener(back);
            h.addView(arrow, new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        }
        LinearLayout titles = vbox(c);
        titles.setPadding(dp(c, 8), 0, 0, 0);
        titles.addView(text(c, title, 22, TEXT, true));
        if (subtitle != null) titles.addView(text(c, subtitle, 13, TEXT_2, false));
        h.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        return h;
    }

    static TextView sectionTitle(Context c, CharSequence s) {
        TextView t = text(c, s, 13, ACCENT, true);
        t.setPadding(dp(c, 24), dp(c, 20), dp(c, 24), dp(c, 8));
        return t;
    }

    /** Rounded card that stacks rows with thin dividers between them. */
    static LinearLayout card(Context c) {
        LinearLayout card = vbox(c);
        card.setBackground(rounded(SURFACE, dp(c, 18)));
        card.setClipToOutline(true);
        return card;
    }

    static LinearLayout.LayoutParams cardParams(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(c, 16), 0, dp(c, 16), 0);
        return lp;
    }

    static void addDivider(Context c, LinearLayout card) {
        if (card.getChildCount() == 0) return;
        View d = new View(c);
        d.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 0.7f)));
        lp.setMargins(dp(c, 16), 0, dp(c, 16), 0);
        card.addView(d, lp);
    }

    /** A settings row: title, optional subtitle, optional trailing view. */
    static LinearLayout row(Context c, CharSequence title, CharSequence subtitle, int titleColor,
            View trailing, View.OnClickListener l) {
        LinearLayout r = hbox(c);
        r.setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14));
        r.setMinimumHeight(dp(c, 60));
        LinearLayout texts = vbox(c);
        texts.addView(text(c, title, 16, titleColor, false));
        if (subtitle != null) {
            TextView st = text(c, subtitle, 13, TEXT_2, false);
            st.setPadding(0, dp(c, 2), 0, 0);
            texts.addView(st);
        }
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        if (trailing != null) r.addView(trailing);
        if (l != null) {
            r.setBackground(press(new ColorDrawable(Color.TRANSPARENT), 0));
            r.setOnClickListener(l);
        }
        return r;
    }

    static TextView chevron(Context c) {
        TextView t = text(c, "‹", 22, TEXT_2, false);
        t.setPadding(dp(c, 8), 0, 0, 0);
        return t;
    }

    /** Round check mark: filled accent with ✓ when on, hollow ring when off. */
    static TextView check(Context c) {
        TextView t = text(c, "", 15, Color.BLACK, true);
        t.setGravity(Gravity.CENTER);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 26), dp(c, 26)));
        setCheck(c, t, false);
        return t;
    }

    static void setCheck(Context c, TextView t, boolean on) {
        t.setText(on ? "✓" : "");
        t.setBackground(on ? oval(ACCENT, 0, 0) : oval(Color.TRANSPARENT, dp(c, 2), 0xFF5B616B));
    }

    static ImageView icon(Context c, Drawable d, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageDrawable(d);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return iv;
    }

    /** Full-screen page shown above the current activity (keeps the activity in the foreground). */
    static Dialog page(Context c, View content) {
        Dialog d = new Dialog(c, android.R.style.Theme_DeviceDefault_NoActionBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout root = new FrameLayout(c);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new ColorDrawable(BG));
            w.setStatusBarColor(BG);
            w.setNavigationBarColor(BG);
            secure(w);
            w.setWindowAnimations(android.R.style.Animation_Activity);
        }
        return d;
    }

    /** Bottom sheet with a header (icon + title) and a list of actions. */
    static Dialog sheet(Context c, Drawable icon, CharSequence title, CharSequence[] actions,
            int[] colors, final OnPick pick) {
        final Dialog d = new Dialog(c, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        LinearLayout box = vbox(c);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE);
        float r = dp(c, 24);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        box.setBackground(bg);
        box.setPadding(0, dp(c, 10), 0, dp(c, 16));

        View grip = new View(c);
        grip.setBackground(rounded(0xFF3A3F48, dp(c, 2)));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(c, 36), dp(c, 4));
        gl.gravity = Gravity.CENTER_HORIZONTAL;
        gl.bottomMargin = dp(c, 12);
        box.addView(grip, gl);

        LinearLayout head = hbox(c);
        head.setPadding(dp(c, 20), dp(c, 4), dp(c, 20), dp(c, 12));
        if (icon != null) {
            ImageView iv = icon(c, icon, 40);
            head.addView(iv);
        }
        TextView t = text(c, title, 18, TEXT, true);
        t.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        head.addView(t);
        box.addView(head);

        for (int i = 0; i < actions.length; i++) {
            final int which = i;
            TextView a = text(c, actions[i], 16, colors == null ? TEXT : colors[i], false);
            a.setPadding(dp(c, 24), dp(c, 16), dp(c, 24), dp(c, 16));
            a.setBackground(press(new ColorDrawable(Color.TRANSPARENT), 0));
            a.setOnClickListener(v -> {
                d.dismiss();
                pick.onPick(which);
            });
            box.addView(a, new LinearLayout.LayoutParams(-1, -2));
        }
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            secure(w);
        }
        d.show();
        return d;
    }

    interface OnPick { void onPick(int which); }
}
