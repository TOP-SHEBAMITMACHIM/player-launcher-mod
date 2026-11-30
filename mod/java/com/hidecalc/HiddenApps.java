package com.hidecalc;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Stores the hidden-app list and the secret calculator code.
 * Called from the patched launcher code (AppFilter / LoaderCursor) on any thread.
 */
public final class HiddenApps {
    private static final String PREFS = "hidecalc_prefs";
    private static final String KEY_HIDDEN = "hidden_packages";
    private static final String KEY_CODE = "secret_code";

    private static volatile Set<String> sHidden;
    private static volatile Context sContext;

    private HiddenApps() {}

    private static Context ctx() {
        Context c = sContext;
        if (c != null) return c;
        try {
            Object app = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if (app instanceof Context) {
                c = ((Context) app).getApplicationContext();
                if (c == null) c = (Context) app;
                sContext = c;
            }
        } catch (Throwable ignored) {
        }
        return c;
    }

    static void init(Context c) {
        if (sContext == null) sContext = c.getApplicationContext();
    }

    private static SharedPreferences prefs() {
        Context c = ctx();
        if (c == null) return null;
        // Device-protected storage so the list is readable even before first unlock.
        Context dp = c.createDeviceProtectedStorageContext();
        return dp.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Set<String> hidden() {
        Set<String> s = sHidden;
        if (s != null) return s;
        synchronized (HiddenApps.class) {
            if (sHidden == null) {
                SharedPreferences p = prefs();
                if (p == null) return Collections.emptySet();
                sHidden = Collections.unmodifiableSet(
                        new HashSet<>(p.getStringSet(KEY_HIDDEN, Collections.emptySet())));
            }
            return sHidden;
        }
    }

    /** Patched into the launcher: true means "don't show this app". */
    public static boolean isHidden(ComponentName cn) {
        if (cn == null) return false;
        try {
            return hidden().contains(cn.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isHiddenPackage(String pkg) {
        return pkg != null && hidden().contains(pkg);
    }

    public static Set<String> getHidden() {
        return new HashSet<>(hidden());
    }

    public static synchronized void setHidden(Set<String> packages) {
        SharedPreferences p = prefs();
        if (p == null) return;
        p.edit().putStringSet(KEY_HIDDEN, new HashSet<>(packages)).commit();
        sHidden = Collections.unmodifiableSet(new HashSet<>(packages));
        reloadLauncher();
    }

    public static String getCode() {
        SharedPreferences p = prefs();
        return p == null ? null : p.getString(KEY_CODE, null);
    }

    public static void setCode(String code) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putString(KEY_CODE, code).commit();
    }

    private static final String KEY_ICON_ADDED = "calc_icon_added_v1";
    private static boolean sStartHandled;

    /**
     * Patched into AppFilter's constructor (runs when the launcher process starts).
     * This launcher keeps every app on the home-screen pages, and new activities inside an
     * updated package are never placed there, so put the calculator icon on the home screen once.
     */
    public static void onLauncherStart(Context c) {
        try {
            init(c);
            if (sStartHandled) return;
            sStartHandled = true;
            SharedPreferences p = prefs();
            if (p == null || p.getBoolean(KEY_ICON_ADDED, false)) return;
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                try {
                    Context ctx = ctx();
                    Class<?> q = Class.forName("com.android.launcher3.model.ItemInstallQueue");
                    Object holder = q.getField("INSTANCE").get(null);
                    Object queue = holder.getClass().getMethod("get", Context.class).invoke(holder, ctx);
                    q.getMethod("queueItem", String.class, android.os.UserHandle.class)
                            .invoke(queue, ctx.getPackageName(), android.os.Process.myUserHandle());
                    p.edit().putBoolean(KEY_ICON_ADDED, true).apply();
                } catch (Throwable t) {
                    android.util.Log.w("hidecalc", "could not add calculator icon", t);
                }
            }, 4000);
        } catch (Throwable ignored) {
        }
    }

    /** LauncherAppState.getInstance(ctx).getModel().forceReload(), via reflection. */
    static void reloadLauncher() {
        try {
            Context c = ctx();
            Class<?> las = Class.forName("com.android.launcher3.LauncherAppState");
            Object state = las.getMethod("getInstance", Context.class).invoke(null, c);
            Object model = las.getMethod("getModel").invoke(state);
            model.getClass().getMethod("forceReload").invoke(model);
        } catch (Throwable ignored) {
        }
    }
}
