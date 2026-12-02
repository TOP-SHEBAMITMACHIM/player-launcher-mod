package com.hidecalc;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * State of the mod: hidden apps (real + decoy vault), codes, wrong-code lockout, icon disguise.
 * Called from the patched launcher code on any thread.
 */
public final class HiddenApps {
    private static final String TAG = "hidecalc";
    private static final String PREFS = "hidecalc_prefs";
    private static final String KEY_HIDDEN = "hidden_packages";
    private static final String KEY_DECOY_HIDDEN = "decoy_hidden_packages";
    private static final String KEY_CODE = "secret_code";
    private static final String KEY_DECOY_CODE = "decoy_code";
    private static final String KEY_FAILS = "wrong_code_count";
    private static final String KEY_LOCK_UNTIL = "locked_until_wall";
    private static final String KEY_DISGUISE = "disguise_package";
    private static final String KEY_BLOCK_NOTIF = "block_notifications";
    private static final String KEY_INTRUDER = "intruder_camera";
    private static final String KEY_ICON_ADDED = "calc_icon_added_v1";

    public static final int MAX_FAILS = 5;
    public static final long LOCK_MS = 5 * 60 * 1000L;

    public static final int CODE_NONE = 0;
    public static final int CODE_REAL = 1;
    public static final int CODE_DECOY = 2;
    public static final int CODE_WRONG = 3;

    private static volatile Set<String> sHiddenAll; // union of real + decoy
    private static volatile Context sContext;
    private static boolean sStartHandled;

    private HiddenApps() {}

    // ------------------------------------------------------------------ plumbing

    static Context ctx() {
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
        return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Set<String> readSet(String key) {
        SharedPreferences p = prefs();
        if (p == null) return new HashSet<>();
        return new HashSet<>(p.getStringSet(key, Collections.emptySet()));
    }

    private static Set<String> hiddenAll() {
        Set<String> s = sHiddenAll;
        if (s != null) return s;
        synchronized (HiddenApps.class) {
            if (sHiddenAll == null) {
                if (prefs() == null) return Collections.emptySet();
                Set<String> all = readSet(KEY_HIDDEN);
                all.addAll(readSet(KEY_DECOY_HIDDEN));
                sHiddenAll = Collections.unmodifiableSet(all);
            }
            return sHiddenAll;
        }
    }

    // ------------------------------------------------------------------ hidden apps

    /** Patched into the launcher: true means "don't show this app". */
    public static boolean isHidden(ComponentName cn) {
        if (cn == null) return false;
        try {
            return hiddenAll().contains(cn.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isHiddenPackage(String pkg) {
        return pkg != null && hiddenAll().contains(pkg);
    }

    public static Set<String> getHidden(boolean decoy) {
        return readSet(decoy ? KEY_DECOY_HIDDEN : KEY_HIDDEN);
    }

    public static synchronized void setHidden(boolean decoy, Set<String> packages) {
        SharedPreferences p = prefs();
        if (p == null) return;
        p.edit().putStringSet(decoy ? KEY_DECOY_HIDDEN : KEY_HIDDEN, new HashSet<>(packages)).commit();
        sHiddenAll = null;
        hiddenAll();
        reloadLauncher();
        NotifGuard.sweep();
    }

    // ------------------------------------------------------------------ codes + lockout

    public static String getCode(boolean decoy) {
        SharedPreferences p = prefs();
        return p == null ? null : p.getString(decoy ? KEY_DECOY_CODE : KEY_CODE, null);
    }

    public static void setCode(boolean decoy, String code) {
        SharedPreferences p = prefs();
        if (p == null) return;
        String key = decoy ? KEY_DECOY_CODE : KEY_CODE;
        if (code == null) p.edit().remove(key).commit();
        else p.edit().putString(key, code).commit();
    }

    /**
     * Called when "=" is pressed on a plain number. Returns which vault to open, if any.
     * After MAX_FAILS wrong codes in a row no code works for LOCK_MS (the calculator stays silent).
     */
    public static int checkCode(String typed) {
        SharedPreferences p = prefs();
        if (p == null || typed == null) return CODE_NONE;
        long now = System.currentTimeMillis();
        String real = p.getString(KEY_CODE, null);
        String decoy = p.getString(KEY_DECOY_CODE, null);
        // Only plain numbers of code length count as a guess; normal arithmetic never does.
        boolean guess = real != null && typed.length() >= 4 && typed.matches("[0-9]+");
        long until = p.getLong(KEY_LOCK_UNTIL, 0);
        if (until > now && until - now <= LOCK_MS) {
            // Locked: nothing opens. The owner's own codes are not treated as an intrusion.
            boolean own = typed.equals(real) || typed.equals(decoy);
            return guess && !own ? CODE_WRONG : CODE_NONE;
        }
        if (typed.equals(real)) {
            p.edit().putInt(KEY_FAILS, 0).remove(KEY_LOCK_UNTIL).commit();
            return CODE_REAL;
        }
        if (typed.equals(decoy)) {
            p.edit().putInt(KEY_FAILS, 0).remove(KEY_LOCK_UNTIL).commit();
            return CODE_DECOY;
        }
        if (!guess) return CODE_NONE;
        int fails = p.getInt(KEY_FAILS, 0) + 1;
        SharedPreferences.Editor e = p.edit();
        if (fails >= MAX_FAILS) {
            e.putInt(KEY_FAILS, 0).putLong(KEY_LOCK_UNTIL, now + LOCK_MS);
        } else {
            e.putInt(KEY_FAILS, fails);
        }
        e.commit();
        return CODE_WRONG;
    }

    // ------------------------------------------------------------------ intruder photos

    public static boolean isIntruderCamEnabled() {
        SharedPreferences p = prefs();
        return p != null && p.getBoolean(KEY_INTRUDER, true);
    }

    public static void setIntruderCamEnabled(boolean on) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putBoolean(KEY_INTRUDER, on).commit();
    }

    // ------------------------------------------------------------------ notifications

    public static boolean isNotifBlockEnabled() {
        SharedPreferences p = prefs();
        return p == null || p.getBoolean(KEY_BLOCK_NOTIF, true);
    }

    public static void setNotifBlockEnabled(boolean on) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putBoolean(KEY_BLOCK_NOTIF, on).commit();
        if (on) {
            enableNotifListener();
            NotifGuard.sweep();
        }
    }

    /** True when Android has approved the notification blocker (by the user or via adb). */
    public static boolean isNotifListenerGranted(Context c) {
        try {
            android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
            return nm.isNotificationListenerAccessGranted(new ComponentName(c, NotifGuard.class));
        } catch (Throwable t) {
            return false;
        }
    }

    /** The launcher holds WRITE_SECURE_SETTINGS, so it can enable its own listener. */
    static void enableNotifListener() {
        try {
            Context c = ctx();
            String me = new ComponentName(c, NotifGuard.class).flattenToString();
            String cur = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
            if (cur != null && (":" + cur + ":").contains(":" + me + ":")) return;
            String next = (cur == null || cur.isEmpty()) ? me : cur + ":" + me;
            Settings.Secure.putString(c.getContentResolver(), "enabled_notification_listeners", next);
        } catch (Throwable t) {
            Log.w(TAG, "could not enable notification listener", t);
        }
    }

    // ------------------------------------------------------------------ cleanup

    /** The icon-disguise option was removed; drop its saved choice so the calculator looks normal. */
    private static void clearOldDisguise(SharedPreferences p) {
        if (!p.contains(KEY_DISGUISE)) return;
        p.edit().remove(KEY_DISGUISE).commit();
        try {
            Context c = ctx();
            Class<?> las = Class.forName("com.android.launcher3.LauncherAppState");
            Object state = las.getMethod("getInstance", Context.class).invoke(null, c);
            Object cache = las.getMethod("getIconCache").invoke(state);
            cache.getClass().getMethod("removeIconsForPkg", String.class, android.os.UserHandle.class)
                    .invoke(cache, c.getPackageName(), Process.myUserHandle());
        } catch (Throwable t) {
            Log.w(TAG, "could not clear icon cache", t);
        }
        reloadLauncher();
    }

    // ------------------------------------------------------------------ launcher start

    /** Patched into AppFilter's constructor (runs when the launcher process starts). */
    public static void onLauncherStart(Context c) {
        try {
            init(c);
            if (sStartHandled) return;
            sStartHandled = true;
            final SharedPreferences p = prefs();
            if (p == null) return;
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                clearOldDisguise(p);
                AppLock.start(ctx());
                if (isNotifBlockEnabled()) enableNotifListener();
                // This launcher keeps every app on the home-screen pages; activities added by a
                // launcher update are never placed there, so put the calculator icon there once.
                if (!p.getBoolean(KEY_ICON_ADDED, false)) {
                    try {
                        Context ctx = ctx();
                        Class<?> q = Class.forName("com.android.launcher3.model.ItemInstallQueue");
                        Object holder = q.getField("INSTANCE").get(null);
                        Object queue = holder.getClass().getMethod("get", Context.class).invoke(holder, ctx);
                        q.getMethod("queueItem", String.class, android.os.UserHandle.class)
                                .invoke(queue, ctx.getPackageName(), Process.myUserHandle());
                        p.edit().putBoolean(KEY_ICON_ADDED, true).apply();
                    } catch (Throwable t) {
                        Log.w(TAG, "could not add calculator icon", t);
                    }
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
