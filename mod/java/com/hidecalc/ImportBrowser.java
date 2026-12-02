package com.hidecalc;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Environment;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Full-screen picker over the device's shared storage: choose files/folders to hide. */
final class ImportBrowser {
    interface OnPicked { void onPicked(List<File> files); }

    private final Activity mA;
    private final OnPicked mCb;
    private Dialog mDialog;
    private final List<File> mRoots;
    private File mDir;
    private final List<File> mItems = new ArrayList<>();
    private final Set<File> mSel = new LinkedHashSet<>();
    private final LinearLayout mHeaderHolder;
    private final TextView mEmpty;
    private final BaseAdapter mAdapter;
    private final TextView mGo;

    static void show(Activity a, OnPicked cb) {
        if (!VaultFiles.hasStorageAccess()) {
            askAccess(a);
            return;
        }
        new ImportBrowser(a, cb).mDialog.show();
    }

    /** Android needs a one-time "All files access" approval before files can be moved. */
    static void askAccess(final Activity a) {
        Ui.sheet(a, null, "צריך אישור גישה לקבצים",
                new CharSequence[]{"פתיחת מסך האישור", "ביטול"}, new int[]{Ui.ACCENT, Ui.TEXT_2}, which -> {
                    if (which != 0) return;
                    Toast.makeText(a, "הפעל \"גישה לכל הקבצים\", ואז חזור לכספת עם הקוד", Toast.LENGTH_LONG).show();
                    try {
                        a.startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:" + a.getPackageName())));
                    } catch (RuntimeException e) {
                        try {
                            a.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                        } catch (RuntimeException e2) {
                            Toast.makeText(a, "הגדרות ← אפליקציות ← גישה מיוחדת ← גישה לכל הקבצים", Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    private int dp(float v) { return Ui.dp(mA, v); }

    private ImportBrowser(Activity a, OnPicked cb) {
        mA = a;
        mCb = cb;
        mRoots = VaultFiles.storageRoots(a);
        mDir = mRoots.get(0);

        LinearLayout page = Ui.vbox(a);
        mHeaderHolder = Ui.vbox(a);
        page.addView(mHeaderHolder);

        // Quick places
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = Ui.hbox(a);
        chips.setPadding(dp(12), 0, dp(12), dp(8));
        File ext = Environment.getExternalStorageDirectory();
        addChip(chips, "📱 זיכרון פנימי", ext);
        for (int i = 1; i < mRoots.size(); i++) addChip(chips, "💾 כרטיס SD", mRoots.get(i));
        addChip(chips, "⬇️ הורדות", new File(ext, Environment.DIRECTORY_DOWNLOADS));
        addChip(chips, "📷 מצלמה", new File(ext, Environment.DIRECTORY_DCIM));
        addChip(chips, "🖼️ תמונות", new File(ext, Environment.DIRECTORY_PICTURES));
        addChip(chips, "🎵 מוזיקה", new File(ext, Environment.DIRECTORY_MUSIC));
        addChip(chips, "🎬 סרטים", new File(ext, Environment.DIRECTORY_MOVIES));
        addChip(chips, "📄 מסמכים", new File(ext, Environment.DIRECTORY_DOCUMENTS));
        hs.addView(chips);
        page.addView(hs);

        android.widget.FrameLayout body = new android.widget.FrameLayout(a);
        ListView list = new ListView(a);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        mAdapter = new BaseAdapter() {
            public int getCount() { return mItems.size(); }
            public Object getItem(int i) { return mItems.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) { return row(mItems.get(i)); }
        };
        list.setAdapter(mAdapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            File f = mItems.get(i);
            if (f.isDirectory()) open(f);
            else toggle(f);
        });
        list.setOnItemLongClickListener((p, v, i, id) -> {
            toggle(mItems.get(i));
            return true;
        });
        body.addView(list, new android.widget.FrameLayout.LayoutParams(-1, -1));
        mEmpty = Ui.text(a, "התיקייה ריקה", 15, Ui.TEXT_2, false);
        mEmpty.setGravity(Gravity.CENTER);
        body.addView(mEmpty, new android.widget.FrameLayout.LayoutParams(-1, -1));
        page.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));

        mGo = Ui.primaryButton(a, "", v -> {
            if (mSel.isEmpty()) return;
            mDialog.dismiss();
            mCb.onPicked(new ArrayList<>(mSel));
        });
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, -2);
        gl.setMargins(dp(16), dp(8), dp(16), dp(16));
        page.addView(mGo, gl);

        mDialog = Ui.page(a, page);
        mDialog.setOnKeyListener((d, code, ev) -> {
            if (code == android.view.KeyEvent.KEYCODE_BACK && ev.getAction() == android.view.KeyEvent.ACTION_UP) {
                back();
                return true;
            }
            return code == android.view.KeyEvent.KEYCODE_BACK;
        });
        refresh();
    }

    private void addChip(LinearLayout chips, String label, final File dir) {
        if (!dir.isDirectory()) return;
        TextView c = Ui.chipButton(mA, label, v -> open(dir));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(dp(6));
        chips.addView(c, lp);
    }

    private void back() {
        if (isRoot(mDir)) {
            mDialog.dismiss();
        } else {
            open(mDir.getParentFile());
        }
    }

    private boolean isRoot(File f) {
        for (File r : mRoots) if (r.equals(f)) return true;
        return f.getParentFile() == null;
    }

    private void open(File dir) {
        mDir = dir;
        refresh();
    }

    private void toggle(File f) {
        if (!mSel.remove(f)) mSel.add(f);
        refresh();
    }

    private String place(File dir) {
        for (int i = 0; i < mRoots.size(); i++) {
            String r = mRoots.get(i).getAbsolutePath();
            String label = i == 0 ? "זיכרון פנימי" : "כרטיס SD";
            String p = dir.getAbsolutePath();
            if (p.equals(r)) return label;
            if (p.startsWith(r + "/")) return label + " ‹ " + p.substring(r.length() + 1).replace("/", " ‹ ");
        }
        return dir.getAbsolutePath();
    }

    private void refresh() {
        mItems.clear();
        File[] fs = mDir.listFiles();
        if (fs != null) {
            for (File f : fs) if (!f.getName().startsWith(".")) mItems.add(f);
        }
        VaultFiles.sortFolderFirst(mItems, "name", false);
        mHeaderHolder.removeAllViews();
        mHeaderHolder.addView(Ui.header(mA, "בחירת קבצים להסתרה", place(mDir), v -> back()));
        mEmpty.setVisibility(mItems.isEmpty() ? View.VISIBLE : View.GONE);
        long bytes = 0;
        for (File f : mSel) bytes += VaultFiles.size(f);
        mGo.setText(mSel.isEmpty() ? "סמן קבצים או תיקיות"
                : "הסתרה (" + mSel.size() + " · " + VaultFiles.human(bytes) + ")");
        mGo.setAlpha(mSel.isEmpty() ? 0.5f : 1f);
        mAdapter.notifyDataSetChanged();
    }

    private View row(final File f) {
        LinearLayout r = Ui.hbox(mA);
        r.setPadding(dp(16), dp(8), dp(12), dp(8));
        boolean sel = mSel.contains(f);
        r.setBackground(sel ? Ui.rounded(0x33FF9F0A, 0) : Ui.press(new ColorDrawable(Color.TRANSPARENT), 0));
        TextView icon = Ui.text(mA, VaultFiles.emoji(VaultFiles.kind(f)), 22, Ui.TEXT, false);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(Ui.rounded(Ui.SURFACE_2, dp(12)));
        r.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout texts = Ui.vbox(mA);
        texts.setPadding(dp(14), 0, dp(10), 0);
        TextView name = Ui.text(mA, f.getName(), 15, Ui.TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        texts.addView(name);
        String sub;
        if (f.isDirectory()) {
            String[] kids = f.list();
            int n = kids == null ? 0 : kids.length;
            sub = n == 0 ? "ריקה" : n == 1 ? "פריט אחד" : n + " פריטים";
        } else {
            sub = VaultFiles.human(f.length()) + " · " + VaultFiles.date(f.lastModified());
        }
        texts.addView(Ui.text(mA, sub, 12, Ui.TEXT_2, false));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView check = Ui.check(mA);
        Ui.setCheck(mA, check, sel);
        // For folders, the round check selects the whole folder; the row itself opens it.
        LinearLayout hit = Ui.hbox(mA);
        hit.setGravity(Gravity.CENTER);
        hit.addView(check);
        hit.setOnClickListener(v -> toggle(f));
        r.addView(hit, new LinearLayout.LayoutParams(dp(44), dp(44)));
        return r;
    }
}
