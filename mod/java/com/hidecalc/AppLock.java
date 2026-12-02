package com.hidecalc;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.util.Log;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Locks chosen apps: when one comes to the front (from the home screen, recents or a
 * notification), a lock screen is shown over it. Two styles:
 *  - MODE_PIN:  a normal "app is locked" code screen.
 *  - MODE_FAKE: looks like an Android "app isn't compatible" message; a long press on
 *               "Close" reveals a hidden code field.
 * An app stays unlocked until another app (or the home screen) comes to the front or the
 * screen turns off.
 */
final class AppLock {
    static final String TAG = "hidecalc";
    static final String MODE_PIN = "pin";
    static final String MODE_FAKE = "fake";
    private static final String PREFS = "hidecalc_applock";

    private static volatile String sUnlocked;
    private static boolean sStarted;
    private static long sLastShown;
    private static String sLastShownPkg;

    private AppLock() {}

    private static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** package -> mode for every locked app. */
    static Map<String, String> locked(Context c) {
        Map<String, String> out = new HashMap<>();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            if (e.getValue() instanceof String) out.put(e.getKey(), (String) e.getValue());
        }
        return out;
    }

    static String modeOf(Context c, String pkg) {
        return prefs(c).getString(pkg, null);
    }

    static void setMode(Context c, String pkg, String mode) {
        if (mode == null) prefs(c).edit().remove(pkg).apply();
        else prefs(c).edit().putString(pkg, mode).apply();
        if (pkg.equals(sUnlocked)) sUnlocked = null;
    }

    static void markUnlocked(String pkg) {
        sUnlocked = pkg;
    }

    // ------------------------------------------------------------------ watching the foreground

    /** Called once when the launcher process starts. */
    static synchronized void start(final Context app) {
        if (sStarted) return;
        sStarted = true;
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { sUnlocked = null; }
            }, f, Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "screen-off receiver failed", t);
        }
        try {
            Class<?> listenerIf = Class.forName("com.android.systemui.shared.system.TaskStackChangeListener");
            Class<?> listeners = Class.forName("com.android.systemui.shared.system.TaskStackChangeListeners");
            Object proxy = Proxy.newProxyInstance(listenerIf.getClassLoader(), new Class<?>[]{listenerIf},
                    (p, m, args) -> {
                        if (name(m).equals("equals")) return args != null && p == args[0];
                        if (name(m).equals("hashCode")) return System.identityHashCode(p);
                        if (name(m).equals("toString")) return "HideCalcAppLock";
                        try {
                            String name = m.getName();
                            if (name.equals("onTaskMovedToFront") && args != null && args.length == 1
                                    && args[0] instanceof ActivityManager.RunningTaskInfo) {
                                onFront(app, (ActivityManager.RunningTaskInfo) args[0]);
                            } else if (name.equals("onActivityRestartAttempt") && args != null
                                    && args.length > 0 && args[0] instanceof ActivityManager.RunningTaskInfo) {
                                onFront(app, (ActivityManager.RunningTaskInfo) args[0]);
                            } else if (name.equals("onTaskCreated") && args != null && args.length == 2
                                    && args[1] instanceof ComponentName) {
                                onFrontComponent(app, (ComponentName) args[1]);
                            }
                        } catch (Throwable t) {
                            Log.w(TAG, "applock listener", t);
                        }
                        Class<?> rt = m.getReturnType();
                        if (rt == boolean.class) return false;
                        if (rt == int.class) return 0;
                        return null;
                    });
            Object inst = listeners.getMethod("getInstance").invoke(null);
            listeners.getMethod("registerTaskStackListener", listenerIf).invoke(inst, proxy);
        } catch (Throwable t) {
            Log.w(TAG, "could not watch foreground apps", t);
        }
    }

    private static String name(java.lang.reflect.Method m) { return m.getName(); }

    private static void onFront(Context app, ActivityManager.RunningTaskInfo info) {
        ComponentName cn = info.topActivity != null ? info.topActivity : info.baseActivity;
        if (cn == null && info.baseIntent != null) cn = info.baseIntent.getComponent();
        if (cn != null) onFrontComponent(app, cn);
    }

    private static void onFrontComponent(Context app, ComponentName cn) {
        String pkg = cn.getPackageName();
        if (pkg.equals(app.getPackageName())) {
            // Our own lock screens don't count; the home screen / recents ends the unlock.
            if (!cn.getClassName().startsWith("com.hidecalc.")) sUnlocked = null;
            return;
        }
        String mode = modeOf(app, pkg);
        if (mode == null) {
            if (sUnlocked != null && !pkg.equals(sUnlocked)) sUnlocked = null;
            return;
        }
        if (pkg.equals(sUnlocked)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (pkg.equals(sLastShownPkg) && now - sLastShown < 800) return; // de-duplicate events
        sLastShown = now;
        sLastShownPkg = pkg;
        Intent i = new Intent(app, LockActivity.class)
                .putExtra(LockActivity.EXTRA_PKG, pkg)
                .putExtra(LockActivity.EXTRA_MODE, mode)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            app.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "could not show lock", t);
        }
    }

    static boolean isLocked(Context c, String pkg) {
        return modeOf(c, pkg) != null;
    }

    static int count(Context c) {
        Set<String> keys = prefs(c).getAll().keySet();
        return keys.size();
    }
}
