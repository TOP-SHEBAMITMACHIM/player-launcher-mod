package com.hidecalc;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shows the hidden apps; lets the user launch them, change which apps are hidden, and change the code. */
public class HiddenAppsActivity extends Activity {
    private static class App {
        String pkg;
        CharSequence label;
        Drawable icon;
    }

    private final List<App> mApps = new ArrayList<>();
    private BaseAdapter mAdapter;
    private TextView mEmpty;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        HiddenApps.init(this);
        // Keep the hidden list out of screenshots and the recents thumbnail.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(0xFF121212);
        getWindow().setNavigationBarColor(0xFF121212);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF121212);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("אפליקציות מוסתרות");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        root.addView(title);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, dp(8), 0, dp(8));
        bar.addView(makeButton("בחר אפליקציות", v -> showPicker()), new LinearLayout.LayoutParams(0, -2, 1f));
        View gap = new View(this);
        bar.addView(gap, new LinearLayout.LayoutParams(dp(8), 1));
        bar.addView(makeButton("שנה קוד", v -> CalculatorActivity.showSetCodeDialog(this, null)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(bar);

        mEmpty = new TextView(this);
        mEmpty.setText("אין אפליקציות מוסתרות.\nלחץ על \"בחר אפליקציות\" כדי להסתיר.");
        mEmpty.setTextColor(0xFFAAAAAA);
        mEmpty.setGravity(Gravity.CENTER);
        mEmpty.setPadding(0, dp(40), 0, 0);
        root.addView(mEmpty);

        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(80));
        grid.setVerticalSpacing(dp(12));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        mAdapter = new BaseAdapter() {
            public int getCount() { return mApps.size(); }
            public Object getItem(int i) { return mApps.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) { return appCell(mApps.get(i)); }
        };
        grid.setAdapter(mAdapter);
        grid.setOnItemClickListener((p, v, i, id) -> launch(mApps.get(i).pkg));
        grid.setOnItemLongClickListener((p, v, i, id) -> {
            final App a = mApps.get(i);
            new AlertDialog.Builder(this)
                    .setTitle(a.label)
                    .setItems(new CharSequence[]{"החזר למסך הרגיל (בטל הסתרה)"}, (d, w) -> {
                        Set<String> s = HiddenApps.getHidden();
                        s.remove(a.pkg);
                        HiddenApps.setHidden(s);
                        reload();
                    })
                    .show();
            return true;
        });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        reload();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Lock again as soon as the screen is left; re-entry requires the code.
        finish();
    }

    private void reload() {
        mApps.clear();
        Map<String, App> all = launchableApps();
        for (String pkg : HiddenApps.getHidden()) {
            App a = all.get(pkg);
            if (a != null) mApps.add(a);
        }
        final Collator col = Collator.getInstance();
        mApps.sort((x, y) -> col.compare(x.label.toString(), y.label.toString()));
        mAdapter.notifyDataSetChanged();
        mEmpty.setVisibility(mApps.isEmpty() ? View.VISIBLE : View.GONE);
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

    private void showPicker() {
        Map<String, App> all = launchableApps();
        final List<App> apps = new ArrayList<>(all.values());
        final Collator col = Collator.getInstance();
        apps.sort((x, y) -> col.compare(x.label.toString(), y.label.toString()));
        final Set<String> hidden = HiddenApps.getHidden();
        final boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) checked[i] = hidden.contains(apps.get(i).pkg);

        ListView list = new ListView(this);
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return apps.size(); }
            public Object getItem(int i) { return apps.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) {
                LinearLayout row = new LinearLayout(HiddenAppsActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                row.setPadding(dp(16), dp(8), dp(16), dp(8));
                ImageView iv = new ImageView(HiddenAppsActivity.this);
                iv.setImageDrawable(apps.get(i).icon);
                row.addView(iv, new LinearLayout.LayoutParams(dp(40), dp(40)));
                TextView tv = new TextView(HiddenAppsActivity.this);
                tv.setText(apps.get(i).label);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                tv.setPadding(dp(12), 0, dp(12), 0);
                tv.setTextDirection(View.TEXT_DIRECTION_LOCALE);
                row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
                CheckBox cb = new CheckBox(HiddenAppsActivity.this);
                cb.setChecked(checked[i]);
                cb.setClickable(false);
                cb.setFocusable(false);
                row.addView(cb);
                return row;
            }
        });
        list.setOnItemClickListener((p, v, i, id) -> {
            checked[i] = !checked[i];
            ((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
        });

        new AlertDialog.Builder(this)
                .setTitle("סמן אפליקציות להסתרה")
                .setView(list)
                .setPositiveButton("שמור", (d, w) -> {
                    for (int i = 0; i < apps.size(); i++) {
                        if (checked[i]) hidden.add(apps.get(i).pkg);
                        else hidden.remove(apps.get(i).pkg);
                    }
                    HiddenApps.setHidden(hidden);
                    reload();
                    Toast.makeText(this, "נשמר", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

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
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(a.icon);
        cell.addView(iv, new LinearLayout.LayoutParams(dp(52), dp(52)));
        TextView tv = new TextView(this);
        tv.setText(a.label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(2);
        cell.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        return cell;
    }

    private Button makeButton(String text, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(0xFF2E2E2E);
        btn.setBackground(bg);
        btn.setOnClickListener(l);
        return btn;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
