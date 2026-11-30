package com.hidecalc;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Dismisses notifications posted by hidden apps, so they don't reveal that the app is installed. */
public class NotifGuard extends NotificationListenerService {
    private static volatile NotifGuard sInstance;

    @Override
    public void onListenerConnected() {
        sInstance = this;
        sweepNow();
    }

    @Override
    public void onListenerDisconnected() {
        if (sInstance == this) sInstance = null;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (HiddenApps.isNotifBlockEnabled() && HiddenApps.isHiddenPackage(sbn.getPackageName())) {
                cancelNotification(sbn.getKey());
            }
        } catch (Throwable ignored) {
        }
    }

    /** Called after the hidden list changes. */
    static void sweep() {
        NotifGuard g = sInstance;
        if (g != null) g.sweepNow();
    }

    private void sweepNow() {
        try {
            if (!HiddenApps.isNotifBlockEnabled()) return;
            StatusBarNotification[] all = getActiveNotifications();
            if (all == null) return;
            for (StatusBarNotification sbn : all) {
                if (HiddenApps.isHiddenPackage(sbn.getPackageName())) cancelNotification(sbn.getKey());
            }
        } catch (Throwable ignored) {
        }
    }
}
