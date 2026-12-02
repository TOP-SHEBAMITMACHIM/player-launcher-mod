package com.hidecalc;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Hidden-apps vault. Opened with the real code (full vault) or the decoy code (a separate,
 * normally empty vault that looks the same, for when someone forces you to show it).
 */
public class HiddenAppsActivity extends Activity {
    public static final String EXTRA_DECOY = "decoy";

    private static class App {
        String pkg;
        CharSequence label;
        Drawable icon;
    }

    private final List<App> mApps = new ArrayList<>();
    private BaseAdapter mAdapter;
    private View mEmpty;
    private GridView mGrid;
    private TextView mSubtitle;
    private boolean mDecoy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        HiddenApps.init(this);
        mDecoy = getIntent().getBooleanExtra(EXTRA_DECOY, false);
        // Keep the hidden list out of screenshots and the recents thumbnail.
        Ui.secure(getWindow());
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout root = Ui.vbox(this);
        root.setBackgroundColor(Ui.BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // Header: title + count, settings chip.
        LinearLayout head = Ui.hbox(this);
        head.setPadding(dp(20), dp(14), dp(16), dp(8));
        LinearLayout titles = Ui.vbox(this);
        titles.addView(Ui.text(this, "הכספת", 22, Ui.TEXT, true));
        mSubtitle = Ui.text(this, "", 13, Ui.TEXT_2, false);
        titles.addView(mSubtitle);
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(Ui.chipButton(this, "הגדרות", v -> showSettings()));
        root.addView(head);

        // Tabs: apps / files
        LinearLayout tabs = Ui.hbox(this);
        tabs.setBackground(Ui.rounded(Ui.SURFACE, dp(22)));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        mTabApps = tab("📱  אפליקציות", v -> selectTab(false));
        mTabFiles = tab("🗂️  קבצים", v -> selectTab(true));
        tabs.addView(mTabApps, new LinearLayout.LayoutParams(0, dp(38), 1f));
        tabs.addView(mTabFiles, new LinearLayout.LayoutParams(0, dp(38), 1f));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.setMargins(dp(16), 0, dp(16), dp(10));
        root.addView(tabs, tl);

        FrameLayout pages = new FrameLayout(this);
        root.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Apps page: grid of hidden apps, or empty state, + add button.
        mAppsPage = Ui.vbox(this);
        FrameLayout body = new FrameLayout(this);
        mGrid = new GridView(this);
        mGrid.setNumColumns(4);
        mGrid.setVerticalSpacing(dp(6));
        mGrid.setHorizontalSpacing(dp(4));
        mGrid.setPadding(dp(10), dp(4), dp(10), dp(8));
        mGrid.setClipToPadding(false);
        mGrid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        mAdapter = new BaseAdapter() {
            public int getCount() { return mApps.size(); }
            public Object getItem(int i) { return mApps.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) { return appCell(mApps.get(i)); }
        };
        mGrid.setAdapter(mAdapter);
        mGrid.setOnItemClickListener((p, v, i, id) -> launch(mApps.get(i).pkg));
        mGrid.setOnItemLongClickListener((p, v, i, id) -> {
            showAppActions(mApps.get(i));
            return true;
        });
        body.addView(mGrid, new FrameLayout.LayoutParams(-1, -1));

        mEmpty = emptyState();
        body.addView(mEmpty, new FrameLayout.LayoutParams(-1, -1));
        mAppsPage.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView add = Ui.primaryButton(this, "+  הוספת אפליקציות", v -> showPicker());
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2);
        al.setMargins(dp(16), dp(8), dp(16), dp(16));
        mAppsPage.addView(add, al);
        pages.addView(mAppsPage, new FrameLayout.LayoutParams(-1, -1));

        // Files page: the file explorer.
        mFiles = new FilesPanel(this, mDecoy, this::updateSubtitle);
        pages.addView(mFiles.view(), new FrameLayout.LayoutParams(-1, -1));

        setContentView(root);
        if (BuildFlags.DEBUG && getIntent().getBooleanExtra("preview_settings", false)) {
            // Test builds only: show the full settings page without listing any hidden apps.
            mDecoy = false;
            showSettings();
            return;
        }
        reload();
        boolean files = getSharedPreferences("hidecalc_files_ui", MODE_PRIVATE).getBoolean("tab_files", false);
        if (BuildFlags.DEBUG && getIntent().hasExtra("tab_files")) files = getIntent().getBooleanExtra("tab_files", false);
        selectTab(files);
    }

    private LinearLayout mAppsPage;
    private FilesPanel mFiles;
    private TextView mTabApps;
    private TextView mTabFiles;
    private boolean mOnFiles;

    private TextView tab(String label, View.OnClickListener l) {
        TextView t = Ui.text(this, label, 14, Ui.TEXT_2, true);
        t.setGravity(Gravity.CENTER);
        t.setOnClickListener(l);
        return t;
    }

    private void selectTab(boolean files) {
        mOnFiles = files;
        getSharedPreferences("hidecalc_files_ui", MODE_PRIVATE).edit().putBoolean("tab_files", files).apply();
        mAppsPage.setVisibility(files ? View.GONE : View.VISIBLE);
        mFiles.view().setVisibility(files ? View.VISIBLE : View.GONE);
        styleTab(mTabApps, !files);
        styleTab(mTabFiles, files);
        if (files) mFiles.refresh();
        updateSubtitle();
    }

    private void styleTab(TextView t, boolean on) {
        t.setTextColor(on ? android.graphics.Color.BLACK : Ui.TEXT_2);
        t.setBackground(on ? Ui.rounded(Ui.ACCENT, dp(18)) : new ColorDrawable(Color.TRANSPARENT));
    }

    private void updateSubtitle() {
        if (mOnFiles) {
            java.io.File root = VaultFiles.root(this, mDecoy);
            int n = VaultFiles.count(root) - (new java.io.File(root, VaultFiles.INDEX).exists() ? 1 : 0);
            mSubtitle.setText(n <= 0 ? "אין קבצים מוסתרים"
                    : (n == 1 ? "קובץ אחד" : n + " קבצים") + " · " + VaultFiles.human(VaultFiles.size(root)));
        } else {
            mSubtitle.setText(mApps.isEmpty() ? "אין אפליקציות מוסתרות"
                    : mApps.size() == 1 ? "אפליקציה אחת" : mApps.size() + " אפליקציות");
        }
    }

    @Override
    public void onBackPressed() {
        if (mOnFiles && mFiles.onBack()) return;
        super.onBackPressed();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Lock again as soon as the screen is left; re-entry requires the code.
        finish();
    }

    private View emptyState() {
        LinearLayout e = Ui.vbox(this);
        e.setGravity(Gravity.CENTER);
        e.setPadding(dp(32), 0, dp(32), dp(40));
        TextView lock = Ui.text(this, "🔒", 34, Ui.TEXT, false);
        lock.setGravity(Gravity.CENTER);
        lock.setBackground(Ui.oval(Ui.SURFACE, 0, 0));
        e.addView(lock, new LinearLayout.LayoutParams(dp(84), dp(84)));
        TextView t = Ui.text(this, "אין כאן עדיין אפליקציות", 18, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(18), 0, dp(6));
        e.addView(t);
        TextView s = Ui.text(this, "אפליקציות שתוסיף לכאן ייעלמו ממסך הבית, מהחיפוש ומההתראות.", 14, Ui.TEXT_2, false);
        s.setGravity(Gravity.CENTER);
        e.addView(s);
        return e;
    }

    private void reload() {
        mApps.clear();
        Map<String, App> all = launchableApps();
        for (String pkg : HiddenApps.getHidden(mDecoy)) {
            App a = all.get(pkg);
            if (a != null) mApps.add(a);
        }
        sort(mApps);
        mAdapter.notifyDataSetChanged();
        boolean empty = mApps.isEmpty();
        mEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        mGrid.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (mFiles != null) updateSubtitle();
    }

    private static void sort(List<App> l) {
        final Collator col = Collator.getInstance();
        l.sort((x, y) -> col.compare(x.label.toString(), y.label.toString()));
    }

    private Map<String, App> launchableApps() {
        PackageManager pm = getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
        Map<String, App> out = new LinkedHashMap<>();
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || out.containsKey(pkg)) continue;
            App a = new App();
            a.pkg = pkg;
            a.label = ri.loadLabel(pm);
            a.icon = ri.loadIcon(pm);
            out.put(pkg, a);
        }
        return out;
    }

    // ------------------------------------------------------------------ app actions

    private void showAppActions(final App a) {
        Ui.sheet(this, a.icon, a.label,
                new CharSequence[]{"פתיחה", "החזרה למסך הבית (ביטול הסתרה)"},
                new int[]{Ui.TEXT, Ui.DANGER},
                which -> {
                    if (which == 0) {
                        launch(a.pkg);
                    } else {
                        Set<String> s = HiddenApps.getHidden(mDecoy);
                        s.remove(a.pkg);
                        HiddenApps.setHidden(mDecoy, s);
                        reload();
                        Toast.makeText(this, a.label + " חזרה למסך הבית", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    // ------------------------------------------------------------------ picker page

    private void showPicker() {
        final List<App> all = new ArrayList<>(launchableApps().values());
        if (mDecoy) {
            // The decoy vault must not reveal what the real vault hides.
            final Set<String> secret = HiddenApps.getHidden(false);
            all.removeIf(a -> secret.contains(a.pkg));
        }
        sort(all);
        final Set<String> chosen = new HashSet<>(HiddenApps.getHidden(mDecoy));
        chosen.retainAll(pkgs(all));
        final List<App> shown = new ArrayList<>(all);

        LinearLayout page = Ui.vbox(this);
        final Dialog[] dlg = new Dialog[1];
        page.addView(Ui.header(this, "בחירת אפליקציות", "האפליקציות המסומנות יוסתרו",
                v -> dlg[0].dismiss()));

        EditText search = new EditText(this);
        search.setHint("חיפוש אפליקציה");
        search.setHintTextColor(Ui.TEXT_2);
        search.setTextColor(Ui.TEXT);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setBackground(Ui.rounded(Ui.SURFACE, dp(22)));
        search.setPadding(dp(18), dp(10), dp(18), dp(10));
        search.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.setMargins(dp(16), 0, dp(16), dp(8));
        page.addView(search, sl);

        final TextView save = Ui.primaryButton(this, "", null);
        final Runnable updateSave = () -> save.setText(chosen.isEmpty() ? "שמירה"
                : "שמירה (" + chosen.size() + " מסומנות)");

        final ListView list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        final BaseAdapter adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) {
                App a = shown.get(i);
                LinearLayout row = Ui.hbox(HiddenAppsActivity.this);
                row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                row.setPadding(dp(20), dp(10), dp(20), dp(10));
                row.setBackground(Ui.press(new ColorDrawable(Color.TRANSPARENT), 0));
                row.addView(Ui.icon(HiddenAppsActivity.this, a.icon, 42));
                TextView tv = Ui.text(HiddenAppsActivity.this, a.label, 16, Ui.TEXT, false);
                tv.setPadding(dp(14), 0, dp(14), 0);
                tv.setSingleLine(true);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
                TextView check = Ui.check(HiddenAppsActivity.this);
                Ui.setCheck(HiddenAppsActivity.this, check, chosen.contains(a.pkg));
                row.addView(check);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            String pkg = shown.get(i).pkg;
            if (!chosen.remove(pkg)) chosen.add(pkg);
            adapter.notifyDataSetChanged();
            updateSave.run();
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                String q = e.toString().trim().toLowerCase(Locale.ROOT);
                shown.clear();
                for (App a : all) {
                    if (q.isEmpty() || a.label.toString().toLowerCase(Locale.ROOT).contains(q)) shown.add(a);
                }
                adapter.notifyDataSetChanged();
            }
        });

        save.setOnClickListener(v -> {
            Set<String> keep = HiddenApps.getHidden(mDecoy);
            keep.removeAll(pkgs(all));   // apps not in this list (e.g. uninstalled) stay as they were
            keep.addAll(chosen);
            HiddenApps.setHidden(mDecoy, keep);
            reload();
            dlg[0].dismiss();
            Toast.makeText(this, "נשמר", Toast.LENGTH_SHORT).show();
        });
        updateSave.run();
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.setMargins(dp(16), dp(8), dp(16), dp(16));
        page.addView(save, bl);

        dlg[0] = Ui.page(this, page);
        dlg[0].show();
    }

    private static Set<String> pkgs(List<App> l) {
        Set<String> s = new HashSet<>();
        for (App a : l) s.add(a.pkg);
        return s;
    }

    // ------------------------------------------------------------------ settings page

    private void showSettings() {
        final Dialog[] dlg = new Dialog[1];
        LinearLayout page = Ui.vbox(this);
        page.addView(Ui.header(this, "הגדרות", null, v -> dlg[0].dismiss()));

        ScrollView scroll = new ScrollView(this);
        final LinearLayout content = Ui.vbox(this);
        content.setPadding(0, 0, 0, dp(24));
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        final Runnable[] build = new Runnable[1];
        build[0] = () -> {
            content.removeAllViews();

            content.addView(Ui.sectionTitle(this, "קודים"));
            LinearLayout codes = Ui.card(this);
            codes.addView(Ui.row(this, "שינוי הקוד", "הקוד שפותח את המסך הזה",
                    Ui.TEXT, Ui.chevron(this), v -> PinDialog.show(this, "קוד חדש",
                            "מקלידים אותו במחשבון ולוחצים =", mDecoy, null)));
            if (!mDecoy) {
                final boolean hasDecoy = HiddenApps.getCode(true) != null;
                Ui.addDivider(this, codes);
                codes.addView(Ui.row(this, "קוד הסוואה",
                        hasDecoy ? "מוגדר · פותח כספת נפרדת וריקה" : "לא מוגדר · כספת ריקה למקרה שמכריחים אותך",
                        Ui.TEXT, Ui.chevron(this), v -> PinDialog.show(this, "קוד הסוואה",
                                "קוד שני שפותח כספת נפרדת וריקה, למקרה שמכריחים אותך להראות",
                                true, build[0])));
                if (hasDecoy) {
                    Ui.addDivider(this, codes);
                    codes.addView(Ui.row(this, "מחיקת קוד ההסוואה", null, Ui.DANGER, null, v -> {
                        HiddenApps.setCode(true, null);
                        Toast.makeText(this, "קוד ההסוואה נמחק", Toast.LENGTH_SHORT).show();
                        build[0].run();
                    }));
                }
            }
            content.addView(codes, Ui.cardParams(this));

            if (!mDecoy) {
                content.addView(Ui.sectionTitle(this, "פרטיות"));
                LinearLayout privacy = Ui.card(this);
                final boolean granted = HiddenApps.isNotifListenerGranted(this);
                final boolean notifOn = HiddenApps.isNotifBlockEnabled() && granted;
                final Switch sw = makeSwitch(notifOn);
                privacy.addView(Ui.row(this, "חסימת התראות",
                        granted || !HiddenApps.isNotifBlockEnabled()
                                ? "התראות של אפליקציות מוסתרות לא יופיעו"
                                : "צריך אישור חד-פעמי של אנדרואיד · לחץ כדי לאשר",
                        Ui.TEXT, sw, v -> {
                            if (notifOn) {
                                HiddenApps.setNotifBlockEnabled(false);
                                build[0].run();
                            } else if (granted) {
                                HiddenApps.setNotifBlockEnabled(true);
                                build[0].run();
                            } else {
                                HiddenApps.setNotifBlockEnabled(true);
                                askNotifAccess();
                            }
                        }));
                content.addView(privacy, Ui.cardParams(this));

                content.addView(Ui.sectionTitle(this, "נעילת אפליקציות"));
                LinearLayout lockCard = Ui.card(this);
                int nLocked = AppLock.count(this);
                lockCard.addView(Ui.row(this, "אפליקציות נעולות",
                        nLocked == 0 ? "קוד בכל פתיחה, או הודעת שגיאה מזויפת"
                                : nLocked == 1 ? "אפליקציה אחת נעולה" : nLocked + " אפליקציות נעולות",
                        Ui.TEXT, Ui.chevron(this), v -> showAppLock(build[0])));
                content.addView(lockCard, Ui.cardParams(this));

                content.addView(Ui.sectionTitle(this, "צילום פורצים"));
                LinearLayout cam = Ui.card(this);
                final boolean camOn = HiddenApps.isIntruderCamEnabled() && IntruderCam.hasPermission(this);
                final Switch camSw = makeSwitch(camOn);
                cam.addView(Ui.row(this, "צילום בקוד שגוי",
                        "המצלמה הקדמית מצלמת בשקט מי שמקליד קוד שגוי במחשבון",
                        Ui.TEXT, camSw, v -> {
                            if (camOn) {
                                HiddenApps.setIntruderCamEnabled(false);
                                build[0].run();
                            } else if (IntruderCam.hasPermission(this)) {
                                HiddenApps.setIntruderCamEnabled(true);
                                build[0].run();
                            } else {
                                requestPermissions(new String[]{android.Manifest.permission.CAMERA}, REQ_CAMERA);
                            }
                        }));
                final List<java.io.File> shots = IntruderCam.photos(this);
                Ui.addDivider(this, cam);
                cam.addView(Ui.row(this, "תמונות שצולמו",
                        shots.isEmpty() ? "אין תמונות" : shots.size() == 1 ? "תמונה אחת" : shots.size() + " תמונות",
                        Ui.TEXT, Ui.chevron(this), v -> showIntruders(build[0])));
                content.addView(cam, Ui.cardParams(this));

                content.addView(Ui.sectionTitle(this, "אבטחה"));
                LinearLayout sec = Ui.card(this);
                sec.addView(Ui.row(this, "הגנה מניחוש",
                        "אחרי " + HiddenApps.MAX_FAILS + " קודים שגויים ברצף אף קוד לא עובד "
                                + (HiddenApps.LOCK_MS / 60000) + " דקות. המחשבון לא מראה שום סימן.",
                        Ui.TEXT, null, null));
                Ui.addDivider(this, sec);
                sec.addView(Ui.row(this, "נעילה אוטומטית",
                        "המסך הזה ננעל ברגע שיוצאים ממנו, ולא נראה בצילומי מסך",
                        Ui.TEXT, null, null));
                content.addView(sec, Ui.cardParams(this));
            }
        };
        mRebuildSettings = build[0];
        build[0].run();

        dlg[0] = Ui.page(this, page);
        dlg[0].show();
    }

    private static final int REQ_CAMERA = 41;
    private Runnable mRebuildSettings;

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code != REQ_CAMERA) return;
        boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        HiddenApps.setIntruderCamEnabled(ok);
        if (!ok) Toast.makeText(this, "בלי הרשאת מצלמה אי אפשר לצלם", Toast.LENGTH_SHORT).show();
        if (mRebuildSettings != null) mRebuildSettings.run();
    }

    /**
     * Opens Android's own approval screen for the notification blocker. Leaving the vault locks it
     * (onStop), so the user re-enters the code afterwards - explained in the toast.
     */
    private void askNotifAccess() {
        android.content.ComponentName cn = new android.content.ComponentName(this, NotifGuard.class);
        Intent detail = new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, cn.flattenToString());
        Intent list = new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
        Toast.makeText(this, "הפעל את המתג ואשר. אחר כך חזור לכספת עם הקוד.", Toast.LENGTH_LONG).show();
        try {
            startActivity(detail);
        } catch (RuntimeException e) {
            try {
                startActivity(list);
            } catch (RuntimeException e2) {
                Toast.makeText(this, "פתח: הגדרות ← אפליקציות ← גישה מיוחדת ← גישה להתראות",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private Switch makeSwitch(boolean on) {
        Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setClickable(false);
        sw.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.ACCENT, 0xFFB8BCC4}));
        sw.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0x80FF9F0A, 0xFF3A3F48}));
        return sw;
    }

    // ------------------------------------------------------------------ app lock

    private void showAppLock(final Runnable onChange) {
        final Dialog[] dlg = new Dialog[1];
        final List<App> apps = new ArrayList<>(launchableApps().values());
        sort(apps);
        LinearLayout page = Ui.vbox(this);
        page.addView(Ui.header(this, "נעילת אפליקציות", "לחץ על אפליקציה כדי לבחור סוג נעילה", v -> {
            dlg[0].dismiss();
            onChange.run();
        }));

        LinearLayout legend = Ui.card(this);
        legend.addView(Ui.row(this, "🔒  מסך קוד", "מסך נעילה רגיל שמבקש את הקוד", Ui.TEXT, null, null));
        Ui.addDivider(this, legend);
        legend.addView(Ui.row(this, "⚠️  הודעה מזויפת",
                "נראה כמו הודעת אנדרואיד \"האפליקציה לא תואמת\". לחיצה ארוכה על \"סגירה\" פותחת שדה קוד",
                Ui.TEXT, null, null));
        LinearLayout.LayoutParams ll = Ui.cardParams(this);
        ll.bottomMargin = dp(8);
        page.addView(legend, ll);

        final ListView list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        final BaseAdapter adapter = new BaseAdapter() {
            public int getCount() { return apps.size(); }
            public Object getItem(int i) { return apps.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) {
                App a = apps.get(i);
                LinearLayout row = Ui.hbox(HiddenAppsActivity.this);
                row.setPadding(dp(20), dp(9), dp(20), dp(9));
                row.setBackground(Ui.press(new ColorDrawable(Color.TRANSPARENT), 0));
                row.addView(Ui.icon(HiddenAppsActivity.this, a.icon, 40));
                TextView tv = Ui.text(HiddenAppsActivity.this, a.label, 16, Ui.TEXT, false);
                tv.setPadding(dp(14), 0, dp(10), 0);
                tv.setSingleLine(true);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
                String mode = AppLock.modeOf(HiddenAppsActivity.this, a.pkg);
                TextView chip = Ui.text(HiddenAppsActivity.this,
                        mode == null ? "פתוחה" : AppLock.MODE_FAKE.equals(mode) ? "⚠️ מזויפת" : "🔒 קוד",
                        13, mode == null ? Ui.TEXT_2 : android.graphics.Color.BLACK, true);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(dp(12), dp(6), dp(12), dp(6));
                chip.setBackground(Ui.rounded(mode == null ? Ui.SURFACE_2 : Ui.ACCENT, dp(16)));
                row.addView(chip);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> {
            App a = apps.get(i);
            String cur = AppLock.modeOf(this, a.pkg);
            String next = cur == null ? AppLock.MODE_PIN : AppLock.MODE_PIN.equals(cur) ? AppLock.MODE_FAKE : null;
            if (next != null && HiddenApps.getCode(false) == null) {
                Toast.makeText(this, "קודם צריך להגדיר קוד", Toast.LENGTH_SHORT).show();
                return;
            }
            AppLock.setMode(this, a.pkg, next);
            adapter.notifyDataSetChanged();
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView note = Ui.text(this, "הנעילה משתמשת בקוד של הכספת. אחרי פתיחה, האפליקציה נשארת פתוחה עד שעוברים לאפליקציה אחרת או שהמסך נכבה.",
                12, Ui.TEXT_2, false);
        note.setPadding(dp(20), dp(6), dp(20), dp(14));
        page.addView(note);

        dlg[0] = Ui.page(this, page);
        dlg[0].setOnDismissListener(x -> onChange.run());
        dlg[0].show();
    }

    // ------------------------------------------------------------------ intruder photos

    private void showIntruders(final Runnable onChange) {
        final Dialog[] dlg = new Dialog[1];
        final List<java.io.File> shots = IntruderCam.photos(this);
        LinearLayout page = Ui.vbox(this);
        LinearLayout head = Ui.header(this, "צילומי פורצים",
                shots.isEmpty() ? "אין תמונות" : shots.size() + " תמונות · החדשות למעלה", v -> dlg[0].dismiss());
        if (!shots.isEmpty()) {
            head.addView(Ui.chipButton(this, "מחק הכל", v -> {
                for (java.io.File f : shots) f.delete();
                Toast.makeText(this, "כל התמונות נמחקו", Toast.LENGTH_SHORT).show();
                dlg[0].dismiss();
                onChange.run();
            }));
        }
        page.addView(head);

        if (shots.isEmpty()) {
            TextView t = Ui.text(this, "עדיין אף אחד לא הקליד קוד שגוי.\nכשזה יקרה, התמונה תופיע כאן.", 15, Ui.TEXT_2, false);
            t.setGravity(Gravity.CENTER);
            page.addView(t, new LinearLayout.LayoutParams(-1, 0, 1f));
        } else {
            GridView grid = new GridView(this);
            grid.setNumColumns(2);
            grid.setHorizontalSpacing(dp(10));
            grid.setVerticalSpacing(dp(10));
            grid.setPadding(dp(14), dp(4), dp(14), dp(14));
            grid.setClipToPadding(false);
            grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
            grid.setAdapter(new BaseAdapter() {
                public int getCount() { return shots.size(); }
                public Object getItem(int i) { return shots.get(i); }
                public long getItemId(int i) { return i; }
                public View getView(int i, View cv, ViewGroup parent) {
                    java.io.File f = shots.get(i);
                    LinearLayout card = Ui.card(HiddenAppsActivity.this);
                    android.widget.ImageView iv = new android.widget.ImageView(HiddenAppsActivity.this);
                    iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                    iv.setImageBitmap(decode(f, 360));
                    card.addView(iv, new LinearLayout.LayoutParams(-1, dp(170)));
                    TextView cap = Ui.text(HiddenAppsActivity.this, when(f), 12, Ui.TEXT_2, false);
                    cap.setPadding(dp(10), dp(6), dp(10), dp(8));
                    card.addView(cap);
                    return card;
                }
            });
            grid.setOnItemClickListener((p, v, i, id) -> showPhoto(shots.get(i), () -> {
                dlg[0].dismiss();
                onChange.run();
                showIntruders(onChange);
            }));
            page.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        dlg[0] = Ui.page(this, page);
        dlg[0].show();
    }

    private void showPhoto(final java.io.File f, final Runnable onDeleted) {
        final Dialog[] dlg = new Dialog[1];
        LinearLayout page = Ui.vbox(this);
        page.addView(Ui.header(this, when(f), typedOf(f), v -> dlg[0].dismiss()));
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        iv.setImageBitmap(decode(f, 1400));
        page.addView(iv, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView del = Ui.text(this, "מחיקת התמונה", 16, Ui.DANGER, true);
        del.setGravity(Gravity.CENTER);
        del.setPadding(0, dp(14), 0, dp(14));
        del.setBackground(Ui.press(Ui.rounded(Ui.SURFACE, dp(28)), dp(28)));
        del.setOnClickListener(v -> {
            f.delete();
            dlg[0].dismiss();
            onDeleted.run();
        });
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, -2);
        dl.setMargins(dp(16), dp(8), dp(16), dp(16));
        page.addView(del, dl);
        dlg[0] = Ui.page(this, page);
        dlg[0].show();
    }

    /** "30.11.2026 · 09:41" from yyyyMMdd_HHmmss_code.jpg */
    private static String when(java.io.File f) {
        String n = f.getName();
        try {
            return n.substring(6, 8) + "." + n.substring(4, 6) + "." + n.substring(0, 4)
                    + " · " + n.substring(9, 11) + ":" + n.substring(11, 13);
        } catch (RuntimeException e) {
            return n;
        }
    }

    private static String typedOf(java.io.File f) {
        String n = f.getName().replace(".jpg", "");
        int i = n.lastIndexOf('_');
        String code = i >= 0 ? n.substring(i + 1) : "";
        return code.isEmpty() ? null : "הקוד שהוקלד: " + code;
    }

    private static android.graphics.Bitmap decode(java.io.File f, int maxSide) {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(f.getPath(), o);
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        return android.graphics.BitmapFactory.decodeFile(f.getPath(), o);
    }

    // ------------------------------------------------------------------ helpers

    private void launch(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            Toast.makeText(this, "לא ניתן לפתוח", Toast.LENGTH_SHORT).show();
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    private View appCell(App a) {
        LinearLayout cell = Ui.vbox(this);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(2), dp(10), dp(2), dp(8));
        cell.setBackground(Ui.press(new ColorDrawable(Color.TRANSPARENT), dp(16)));
        cell.addView(Ui.icon(this, a.icon, 54));
        TextView tv = Ui.text(this, a.label, 12, Ui.TEXT, false);
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(2);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tv.setPadding(0, dp(6), 0, 0);
        cell.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        return cell;
    }

    private int dp(int v) {
        return Ui.dp(this, v);
    }
}
