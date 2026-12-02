package com.hidecalc;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.media.ThumbnailUtils;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The "Files" tab of the vault: a small file explorer over the vault's private folder. */
final class FilesPanel {
    private final Activity mA;
    private final boolean mDecoy;
    private final File mRoot;
    private File mDir;
    private final List<File> mItems = new ArrayList<>();
    private final Set<File> mSel = new LinkedHashSet<>();
    private String mQuery = "";
    private String mSort;
    private boolean mDesc;
    private boolean mGridMode;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private static final ExecutorService THUMBS = Executors.newFixedThreadPool(2);
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    private LinearLayout mRootView;
    private LinearLayout mPathBar;
    private LinearLayout mSelBar;
    private TextView mSelCount;
    private EditText mSearch;
    private TextView mInfo;
    private GridView mGrid;
    private View mEmpty;
    private LinearLayout mActions;
    private TextView mAddButton;
    private BaseAdapter mAdapter;

    private final Runnable mOnChanged;

    FilesPanel(Activity a, boolean decoy, Runnable onChanged) {
        mA = a;
        mDecoy = decoy;
        mOnChanged = onChanged;
        mRoot = VaultFiles.root(a, decoy);
        mDir = mRoot;
        SharedPreferences p = prefs();
        mSort = p.getString("sort", "name");
        mDesc = p.getBoolean("desc", false);
        mGridMode = p.getBoolean("grid", false);
        build();
        refresh();
    }

    private SharedPreferences prefs() {
        return mA.getSharedPreferences("hidecalc_files_ui", Context.MODE_PRIVATE);
    }

    View view() { return mRootView; }

    private int dp(float v) { return Ui.dp(mA, v); }

    // ------------------------------------------------------------------ layout

    private void build() {
        mRootView = Ui.vbox(mA);

        // Path bar: breadcrumbs + tools
        mPathBar = Ui.hbox(mA);
        mPathBar.setPadding(dp(12), 0, dp(8), dp(4));
        mRootView.addView(mPathBar, new LinearLayout.LayoutParams(-1, dp(44)));

        // Selection bar (replaces the path bar while selecting)
        mSelBar = Ui.hbox(mA);
        mSelBar.setPadding(dp(8), 0, dp(12), dp(4));
        TextView close = Ui.text(mA, "✕", 20, Ui.TEXT, false);
        close.setGravity(Gravity.CENTER);
        close.setBackground(Ui.press(new ColorDrawable(Color.TRANSPARENT), dp(20)));
        close.setOnClickListener(v -> clearSelection());
        mSelBar.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));
        mSelCount = Ui.text(mA, "", 17, Ui.TEXT, true);
        mSelCount.setPadding(dp(8), 0, 0, 0);
        mSelBar.addView(mSelCount, new LinearLayout.LayoutParams(0, -2, 1f));
        mSelBar.addView(Ui.chipButton(mA, "בחר הכל", v -> {
            mSel.addAll(mItems);
            updateSelectionUi();
        }));
        mSelBar.setVisibility(View.GONE);
        mRootView.addView(mSelBar, new LinearLayout.LayoutParams(-1, dp(44)));

        mSearch = new EditText(mA);
        mSearch.setHint("חיפוש בתיקייה");
        mSearch.setHintTextColor(Ui.TEXT_2);
        mSearch.setTextColor(Ui.TEXT);
        mSearch.setTextSize(15);
        mSearch.setSingleLine(true);
        mSearch.setBackground(Ui.rounded(Ui.SURFACE, dp(20)));
        mSearch.setPadding(dp(16), dp(8), dp(16), dp(8));
        mSearch.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        mSearch.setVisibility(View.GONE);
        mSearch.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                mQuery = e.toString().trim().toLowerCase(Locale.ROOT);
                refresh();
            }
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.setMargins(dp(14), 0, dp(14), dp(6));
        mRootView.addView(mSearch, sl);

        mInfo = Ui.text(mA, "", 12, Ui.TEXT_2, false);
        mInfo.setPadding(dp(20), 0, dp(20), dp(4));
        mRootView.addView(mInfo);

        FrameLayout body = new FrameLayout(mA);
        mGrid = new GridView(mA);
        mGrid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        mGrid.setClipToPadding(false);
        mAdapter = new BaseAdapter() {
            public int getCount() { return mItems.size(); }
            public Object getItem(int i) { return mItems.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) {
                return mGridMode ? tile(mItems.get(i)) : row(mItems.get(i));
            }
        };
        mGrid.setAdapter(mAdapter);
        mGrid.setOnItemClickListener((p, v, i, id) -> onTap(mItems.get(i)));
        mGrid.setOnItemLongClickListener((p, v, i, id) -> {
            File f = mItems.get(i);
            if (!mSel.remove(f)) mSel.add(f);
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            updateSelectionUi();
            return true;
        });
        body.addView(mGrid, new FrameLayout.LayoutParams(-1, -1));
        mEmpty = emptyState();
        body.addView(mEmpty, new FrameLayout.LayoutParams(-1, -1));
        mRootView.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Selection actions
        mActions = Ui.hbox(mA);
        mActions.setBackground(Ui.rounded(Ui.SURFACE, dp(22)));
        mActions.setPadding(dp(4), dp(4), dp(4), dp(4));
        mActions.setVisibility(View.GONE);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2);
        al.setMargins(dp(12), dp(6), dp(12), dp(14));
        mRootView.addView(mActions, al);

        mAddButton = Ui.primaryButton(mA, "+  הסתרת קבצים", v -> onAdd());
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.setMargins(dp(16), dp(8), dp(16), dp(16));
        mRootView.addView(mAddButton, bl);

        applyMode();
    }

    private View emptyState() {
        LinearLayout e = Ui.vbox(mA);
        e.setGravity(Gravity.CENTER);
        e.setPadding(dp(32), 0, dp(32), dp(40));
        TextView icon = Ui.text(mA, "🗂️", 34, Ui.TEXT, false);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(Ui.oval(Ui.SURFACE, 0, 0));
        e.addView(icon, new LinearLayout.LayoutParams(dp(84), dp(84)));
        TextView t = Ui.text(mA, "אין כאן קבצים", 18, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(18), 0, dp(6));
        e.addView(t);
        TextView s = Ui.text(mA, "קבצים שתסתיר יועברו לכאן ויעלמו מהגלריה, ממנהל הקבצים ומהמחשב.", 14, Ui.TEXT_2, false);
        s.setGravity(Gravity.CENTER);
        e.addView(s);
        return e;
    }

    private void applyMode() {
        if (mGridMode) {
            mGrid.setNumColumns(3);
            mGrid.setHorizontalSpacing(dp(6));
            mGrid.setVerticalSpacing(dp(6));
            mGrid.setPadding(dp(10), dp(2), dp(10), dp(8));
        } else {
            mGrid.setNumColumns(1);
            mGrid.setHorizontalSpacing(0);
            mGrid.setVerticalSpacing(0);
            mGrid.setPadding(0, 0, 0, dp(8));
        }
    }

    private void buildPathBar() {
        mPathBar.removeAllViews();
        HorizontalScrollView hs = new HorizontalScrollView(mA);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout crumbs = Ui.hbox(mA);
        List<File> chain = new ArrayList<>();
        for (File f = mDir; f != null; f = f.getParentFile()) {
            chain.add(0, f);
            if (f.equals(mRoot)) break;
        }
        for (int i = 0; i < chain.size(); i++) {
            final File f = chain.get(i);
            boolean last = i == chain.size() - 1;
            TextView c = Ui.text(mA, f.equals(mRoot) ? "הכספת" : f.getName(), 14,
                    last ? Ui.TEXT : Ui.TEXT_2, last);
            c.setPadding(dp(6), dp(6), dp(6), dp(6));
            if (!last) {
                c.setBackground(Ui.press(new ColorDrawable(Color.TRANSPARENT), dp(10)));
                c.setOnClickListener(v -> open(f));
            }
            crumbs.addView(c);
            if (!last) crumbs.addView(Ui.text(mA, "‹", 16, Ui.TEXT_2, false));
        }
        hs.addView(crumbs);
        mPathBar.addView(hs, new LinearLayout.LayoutParams(0, -2, 1f));
        hs.post(() -> hs.fullScroll(View.FOCUS_LEFT));

        mPathBar.addView(tool("🔍", v -> {
            boolean show = mSearch.getVisibility() != View.VISIBLE;
            mSearch.setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) mSearch.setText("");
            else mSearch.requestFocus();
        }));
        mPathBar.addView(tool("⇅", v -> showSort()));
        mPathBar.addView(tool(mGridMode ? "☰" : "▦", v -> {
            mGridMode = !mGridMode;
            prefs().edit().putBoolean("grid", mGridMode).apply();
            applyMode();
            refresh();
        }));
    }

    private TextView tool(String glyph, View.OnClickListener l) {
        TextView t = Ui.text(mA, glyph, 18, Ui.TEXT, false);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.press(new ColorDrawable(Color.TRANSPARENT), dp(20)));
        t.setOnClickListener(l);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return t;
    }

    // ------------------------------------------------------------------ data

    void refresh() {
        mItems.clear();
        for (File f : VaultFiles.list(mDir)) {
            if (mQuery.isEmpty() || f.getName().toLowerCase(Locale.ROOT).contains(mQuery)) mItems.add(f);
        }
        VaultFiles.sortFolderFirst(mItems, mSort, mDesc);
        mSel.retainAll(mItems);
        buildPathBar();
        int folders = 0;
        long bytes = 0;
        for (File f : mItems) {
            if (f.isDirectory()) folders++;
            else bytes += f.length();
        }
        int files = mItems.size() - folders;
        String info;
        if (mItems.isEmpty()) info = mQuery.isEmpty() ? "" : "לא נמצא";
        else {
            List<String> parts = new ArrayList<>();
            if (folders > 0) parts.add(folders == 1 ? "תיקייה אחת" : folders + " תיקיות");
            if (files > 0) parts.add((files == 1 ? "קובץ אחד" : files + " קבצים") + " · " + VaultFiles.human(bytes));
            info = TextUtils.join(" · ", parts);
        }
        mInfo.setText(info);
        mEmpty.setVisibility(mItems.isEmpty() && mQuery.isEmpty() ? View.VISIBLE : View.GONE);
        mAdapter.notifyDataSetChanged();
        updateSelectionUi();
        if (mOnChanged != null) mOnChanged.run();
    }

    private void open(File dir) {
        mDir = dir;
        mSel.clear();
        mQuery = "";
        mSearch.setText("");
        mSearch.setVisibility(View.GONE);
        refresh();
        mGrid.setSelection(0);
    }

    /** Back key: leave selection, then go up a folder. Returns false at the vault root. */
    boolean onBack() {
        if (!mSel.isEmpty()) { clearSelection(); return true; }
        if (mSearch.getVisibility() == View.VISIBLE) { mSearch.setText(""); mSearch.setVisibility(View.GONE); return true; }
        if (!mDir.equals(mRoot)) { open(mDir.getParentFile()); return true; }
        return false;
    }

    // ------------------------------------------------------------------ items

    private View row(File f) {
        boolean sel = mSel.contains(f);
        LinearLayout r = Ui.hbox(mA);
        r.setPadding(dp(16), dp(8), dp(16), dp(8));
        r.setBackground(sel ? Ui.rounded(0x33FF9F0A, 0) : Ui.press(new ColorDrawable(Color.TRANSPARENT), 0));
        r.addView(thumb(f, 46, 12));
        LinearLayout texts = Ui.vbox(mA);
        texts.setPadding(dp(14), 0, dp(10), 0);
        TextView name = Ui.text(mA, f.getName(), 15, Ui.TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        texts.addView(name);
        String sub = f.isDirectory()
                ? childrenLabel(f) + " · " + VaultFiles.date(f.lastModified())
                : VaultFiles.human(f.length()) + " · " + VaultFiles.date(f.lastModified());
        texts.addView(Ui.text(mA, sub, 12, Ui.TEXT_2, false));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        if (!mSel.isEmpty()) {
            TextView c = Ui.check(mA);
            Ui.setCheck(mA, c, sel);
            r.addView(c);
        } else if (f.isDirectory()) {
            r.addView(Ui.chevron(mA));
        }
        return r;
    }

    private View tile(File f) {
        boolean sel = mSel.contains(f);
        FrameLayout box = new FrameLayout(mA);
        LinearLayout col = Ui.vbox(mA);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(4), dp(6), dp(4), dp(6));
        col.setBackground(sel ? Ui.rounded(0x33FF9F0A, dp(14)) : Ui.press(Ui.rounded(Ui.SURFACE, dp(14)), dp(14)));
        View t = thumb(f, 92, 10);
        col.addView(t);
        TextView name = Ui.text(mA, f.getName(), 12, Ui.TEXT, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        name.setGravity(Gravity.CENTER);
        name.setPadding(dp(2), dp(4), dp(2), 0);
        col.addView(name, new LinearLayout.LayoutParams(-1, -2));
        box.addView(col);
        if (!mSel.isEmpty()) {
            TextView c = Ui.check(mA);
            Ui.setCheck(mA, c, sel);
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.END);
            cl.setMargins(dp(6), dp(6), dp(6), dp(6));
            box.addView(c, cl);
        }
        return box;
    }

    private String childrenLabel(File dir) {
        int n = VaultFiles.list(dir).size();
        return n == 0 ? "ריקה" : n == 1 ? "פריט אחד" : n + " פריטים";
    }

    /** Square: emoji for the type, replaced by a real thumbnail for photos/videos/music art. */
    private View thumb(final File f, int sizeDp, int radiusDp) {
        final FrameLayout fr = new FrameLayout(mA);
        fr.setBackground(Ui.rounded(Ui.SURFACE_2, dp(radiusDp)));
        fr.setClipToOutline(true);
        fr.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        final String kind = VaultFiles.kind(f);
        TextView e = Ui.text(mA, VaultFiles.emoji(kind), sizeDp > 60 ? 34 : 22, Ui.TEXT, false);
        e.setGravity(Gravity.CENTER);
        fr.addView(e, new FrameLayout.LayoutParams(-1, -1));
        if (kind.equals("image") || kind.equals("video") || kind.equals("audio")) {
            final ImageView iv = new ImageView(mA);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            fr.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            final String key = f.getAbsolutePath() + ":" + f.lastModified();
            Bitmap cached = CACHE.get(key);
            if (cached != null) {
                iv.setImageBitmap(cached);
            } else {
                iv.setTag(key);
                final int px = dp(Math.max(sizeDp, 96));
                THUMBS.execute(() -> {
                    Bitmap b = null;
                    try {
                        Size s = new Size(px, px);
                        if (kind.equals("image")) b = ThumbnailUtils.createImageThumbnail(f, s, null);
                        else if (kind.equals("video")) b = ThumbnailUtils.createVideoThumbnail(f, s, null);
                        else b = ThumbnailUtils.createAudioThumbnail(f, s, null);
                    } catch (Throwable ignored) {
                    }
                    final Bitmap fb = b;
                    if (fb != null) CACHE.put(key, fb);
                    mMain.post(() -> {
                        if (fb != null && key.equals(iv.getTag())) iv.setImageBitmap(fb);
                    });
                });
            }
            if (kind.equals("video")) {
                TextView play = Ui.text(mA, "▶", sizeDp > 60 ? 22 : 13, Color.WHITE, false);
                play.setGravity(Gravity.CENTER);
                play.setShadowLayer(6, 0, 0, Color.BLACK);
                fr.addView(play, new FrameLayout.LayoutParams(-1, -1));
            }
        }
        return fr;
    }

    // ------------------------------------------------------------------ tap / open

    private void onTap(File f) {
        if (!mSel.isEmpty()) {
            if (!mSel.remove(f)) mSel.add(f);
            updateSelectionUi();
            return;
        }
        if (f.isDirectory()) { open(f); return; }
        String kind = VaultFiles.kind(f);
        if (kind.equals("image")) {
            List<File> imgs = new ArrayList<>();
            for (File x : mItems) if (VaultFiles.kind(x).equals("image")) imgs.add(x);
            ImageViewer.show(mA, imgs, imgs.indexOf(f), this::refresh);
        } else if (kind.equals("text") && f.length() < 512 * 1024) {
            showText(f);
        } else {
            openExternal(f);
        }
    }

    private void openExternal(File f) {
        Intent i = VaultFiles.openWith(mA, f);
        if (i == null) {
            Toast.makeText(mA, "לא ניתן לפתוח את הקובץ", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(mA, "הכספת תינעל כשהקובץ ייפתח", Toast.LENGTH_SHORT).show();
        try {
            mA.startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(mA, "אין אפליקציה שיכולה לפתוח את הקובץ", Toast.LENGTH_SHORT).show();
        }
    }

    private void showText(File f) {
        final Dialog[] d = new Dialog[1];
        LinearLayout page = Ui.vbox(mA);
        page.addView(Ui.header(mA, f.getName(), VaultFiles.human(f.length()), v -> d[0].dismiss()));
        android.widget.ScrollView sv = new android.widget.ScrollView(mA);
        TextView t = Ui.text(mA, "", 14, Ui.TEXT, false);
        t.setTextIsSelectable(true);
        t.setPadding(dp(18), dp(6), dp(18), dp(24));
        try {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            t.setText(new String(b, java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            t.setText("לא ניתן לקרוא את הקובץ");
        }
        sv.addView(t);
        page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        d[0] = Ui.page(mA, page);
        d[0].show();
    }

    // ------------------------------------------------------------------ selection

    private void clearSelection() {
        mSel.clear();
        updateSelectionUi();
    }

    private void updateSelectionUi() {
        boolean selecting = !mSel.isEmpty();
        mPathBar.setVisibility(selecting ? View.GONE : View.VISIBLE);
        mSelBar.setVisibility(selecting ? View.VISIBLE : View.GONE);
        mAddButton.setVisibility(selecting ? View.GONE : View.VISIBLE);
        mActions.setVisibility(selecting ? View.VISIBLE : View.GONE);
        mSelCount.setText(mSel.size() == 1 ? "פריט אחד נבחר" : mSel.size() + " נבחרו");
        mActions.removeAllViews();
        if (selecting) {
            addAction("↩", "הוצאה", v -> restoreSelected());
            addAction("➜", "העברה", v -> moveSelected());
            if (mSel.size() == 1) addAction("✎", "שם", v -> renameSelected());
            if (mSel.size() == 1 && mSel.iterator().next().isFile()) {
                addAction("↗", "פתיחה עם", v -> openExternal(mSel.iterator().next()));
            }
            addAction("🗑", "מחיקה", v -> deleteSelected());
        }
        mAdapter.notifyDataSetChanged();
    }

    private void addAction(String glyph, String label, View.OnClickListener l) {
        LinearLayout b = Ui.vbox(mA);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(6), 0, dp(6));
        b.setBackground(Ui.press(new ColorDrawable(Color.TRANSPARENT), dp(18)));
        TextView g = Ui.text(mA, glyph, 18, label.equals("מחיקה") ? Ui.DANGER : Ui.TEXT, false);
        g.setGravity(Gravity.CENTER);
        b.addView(g);
        TextView t = Ui.text(mA, label, 11, label.equals("מחיקה") ? Ui.DANGER : Ui.TEXT_2, false);
        t.setGravity(Gravity.CENTER);
        b.addView(t);
        b.setOnClickListener(l);
        mActions.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    private void restoreSelected() {
        if (!VaultFiles.hasStorageAccess()) {
            ImportBrowser.askAccess(mA);
            return;
        }
        final List<File> items = new ArrayList<>(mSel);
        runWithProgress("מוציא מהכספת", items.size(), (prog) -> {
            int failed = 0;
            File last = null;
            for (int i = 0; i < items.size(); i++) {
                final int n = i;
                File out = VaultFiles.restore(mA, mRoot, items.get(i), (d, t, name) -> prog.set(n, name));
                if (out == null) failed++;
                else last = out;
            }
            final int ff = failed;
            final File lf = last;
            return () -> {
                clearSelection();
                refresh();
                if (ff > 0) Toast.makeText(mA, ff + " פריטים לא הוצאו", Toast.LENGTH_LONG).show();
                else if (lf != null) Toast.makeText(mA, "הוחזר אל " + lf.getParent(), Toast.LENGTH_LONG).show();
            };
        });
    }

    private void moveSelected() {
        final List<File> items = new ArrayList<>(mSel);
        final List<File> folders = new ArrayList<>();
        collectFolders(mRoot, folders);
        final List<String> labels = new ArrayList<>();
        for (File f : folders) {
            String rel = VaultFiles.rel(mRoot, f);
            labels.add(rel.isEmpty() ? "📁  הכספת (ראשי)" : "📁  " + rel.replace("/", " ‹ "));
        }
        labels.add("➕  תיקייה חדשה כאן…");
        Ui.sheet(mA, null, "להעביר לאן?", labels.toArray(new CharSequence[0]), null, which -> {
            if (which == folders.size()) {
                input("תיקייה חדשה", "", "יצירה והעברה", name -> {
                    File nf = VaultFiles.newFolder(mDir, name);
                    if (nf != null) doMove(items, nf);
                });
            } else {
                doMove(items, folders.get(which));
            }
        });
    }

    private void doMove(List<File> items, File dest) {
        int failed = 0;
        for (File f : items) if (!VaultFiles.moveInside(mRoot, f, dest)) failed++;
        clearSelection();
        refresh();
        Toast.makeText(mA, failed == 0 ? "הועבר" : failed + " פריטים לא הועברו", Toast.LENGTH_SHORT).show();
    }

    private void collectFolders(File dir, List<File> out) {
        out.add(dir);
        List<File> kids = VaultFiles.list(dir);
        VaultFiles.sortFolderFirst(kids, "name", false);
        for (File k : kids) {
            if (k.isDirectory() && !mSel.contains(k)) collectFolders(k, out);
        }
    }

    private void renameSelected() {
        final File f = mSel.iterator().next();
        input("שינוי שם", f.getName(), "שמירה", name -> {
            if (VaultFiles.rename(mRoot, f, name)) {
                clearSelection();
                refresh();
            } else {
                Toast.makeText(mA, "השם לא תקין או כבר קיים", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void deleteSelected() {
        final List<File> items = new ArrayList<>(mSel);
        String what = items.size() == 1 ? "\"" + items.get(0).getName() + "\"" : items.size() + " פריטים";
        Ui.sheet(mA, null, "למחוק את " + what + "?",
                new CharSequence[]{"מחיקה לצמיתות (אי אפשר לשחזר)", "ביטול"},
                new int[]{Ui.DANGER, Ui.TEXT}, which -> {
                    if (which != 0) return;
                    for (File f : items) VaultFiles.delete(mRoot, f);
                    clearSelection();
                    refresh();
                    Toast.makeText(mA, "נמחק", Toast.LENGTH_SHORT).show();
                });
    }

    // ------------------------------------------------------------------ add / sort

    void onAdd() {
        Ui.sheet(mA, null, "הוספה לכספת",
                new CharSequence[]{"📥  הסתרת קבצים מהמכשיר", "📁  תיקייה חדשה"}, null, which -> {
                    if (which == 0) {
                        ImportBrowser.show(mA, files -> hideFiles(files));
                    } else {
                        input("תיקייה חדשה", "", "יצירה", name -> {
                            if (VaultFiles.newFolder(mDir, name) == null) {
                                Toast.makeText(mA, "לא ניתן ליצור", Toast.LENGTH_SHORT).show();
                            }
                            refresh();
                        });
                    }
                });
    }

    private void hideFiles(final List<File> files) {
        final File dest = mDir;
        int total = 0;
        for (File f : files) total += VaultFiles.count(f);
        runWithProgress("מסתיר קבצים", total, (prog) -> {
            int failed = VaultFiles.hide(mA, mRoot, files, dest, (d, t, name) -> prog.set(d, name));
            return () -> {
                refresh();
                Toast.makeText(mA, failed == 0 ? "הקבצים הוסתרו" : failed + " פריטים לא הוסתרו",
                        Toast.LENGTH_LONG).show();
            };
        });
    }

    private void showSort() {
        final String[] keys = {"name", "date", "size", "type"};
        String[] names = {"שם", "תאריך", "גודל", "סוג"};
        CharSequence[] labels = new CharSequence[keys.length + 1];
        for (int i = 0; i < keys.length; i++) labels[i] = (keys[i].equals(mSort) ? "● " : "○ ") + names[i];
        labels[keys.length] = mDesc ? "↓  סדר יורד (לחץ להפוך)" : "↑  סדר עולה (לחץ להפוך)";
        Ui.sheet(mA, null, "מיון לפי", labels, null, which -> {
            if (which == keys.length) mDesc = !mDesc;
            else mSort = keys[which];
            prefs().edit().putString("sort", mSort).putBoolean("desc", mDesc).apply();
            refresh();
        });
    }

    // ------------------------------------------------------------------ small dialogs

    interface OnText { void onText(String s); }

    private void input(String title, String initial, String ok, final OnText cb) {
        final Dialog d = new Dialog(mA, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        LinearLayout box = Ui.vbox(mA);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(Ui.rounded(Ui.SURFACE, dp(24)));
        box.setPadding(dp(20), dp(20), dp(20), dp(12));
        box.addView(Ui.text(mA, title, 18, Ui.TEXT, true));
        final EditText e = new EditText(mA);
        e.setText(initial);
        e.setSingleLine(true);
        e.setTextColor(Ui.TEXT);
        e.setTextSize(16);
        e.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        e.setBackground(Ui.rounded(Ui.SURFACE_2, dp(14)));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        int dot = initial.lastIndexOf('.');
        e.setSelection(0, dot > 0 ? dot : initial.length());
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(-1, -2);
        el.setMargins(0, dp(14), 0, dp(14));
        box.addView(e, el);
        LinearLayout btns = Ui.hbox(mA);
        btns.setGravity(Gravity.END);
        TextView cancel = Ui.text(mA, "ביטול", 15, Ui.TEXT_2, true);
        cancel.setPadding(dp(14), dp(10), dp(14), dp(10));
        cancel.setOnClickListener(v -> d.dismiss());
        TextView okb = Ui.text(mA, ok, 15, Ui.ACCENT, true);
        okb.setPadding(dp(14), dp(10), dp(14), dp(10));
        okb.setOnClickListener(v -> {
            String s = e.getText().toString().trim();
            if (s.isEmpty()) return;
            d.dismiss();
            cb.onText(s);
        });
        btns.addView(cancel);
        btns.addView(okb);
        box.addView(btns, new LinearLayout.LayoutParams(-1, -2));
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(mA.getResources().getDisplayMetrics().widthPixels - dp(40), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            Ui.secure(w);
        }
        d.show();
        e.requestFocus();
    }

    interface ProgressSink { void set(int done, String name); }
    interface Job { Runnable run(ProgressSink p); }

    /** Runs a slow file job on a background thread with a progress window. */
    private void runWithProgress(String title, final int total, final Job job) {
        final Dialog d = new Dialog(mA, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        d.setCancelable(false);
        LinearLayout box = Ui.vbox(mA);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackground(Ui.rounded(Ui.SURFACE, dp(24)));
        box.setPadding(dp(22), dp(22), dp(22), dp(22));
        box.addView(Ui.text(mA, title, 18, Ui.TEXT, true));
        final android.widget.ProgressBar bar = new android.widget.ProgressBar(mA, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(Math.max(1, total));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, dp(18));
        bl.setMargins(0, dp(16), 0, dp(8));
        box.addView(bar, bl);
        final TextView status = Ui.text(mA, "", 13, Ui.TEXT_2, false);
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        box.addView(status);
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(mA.getResources().getDisplayMetrics().widthPixels - dp(40), ViewGroup.LayoutParams.WRAP_CONTENT);
            Ui.secure(w);
        }
        d.show();
        new Thread(() -> {
            Runnable after;
            try {
                after = job.run((done, name) -> mMain.post(() -> {
                    bar.setProgress(done);
                    status.setText(Math.min(done, total) + " מתוך " + total + " · " + name);
                }));
            } catch (Throwable t) {
                after = () -> Toast.makeText(mA, "שגיאה: " + t.getMessage(), Toast.LENGTH_LONG).show();
            }
            final Runnable fa = after;
            mMain.post(() -> {
                try { d.dismiss(); } catch (Throwable ignored) {}
                if (!mA.isFinishing() && fa != null) fa.run();
            });
        }, "hidecalc-files").start();
    }
}
