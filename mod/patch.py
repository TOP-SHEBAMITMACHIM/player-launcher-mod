"""Apply the hidden-apps mod to an apktool-decoded launcher tree. Usage: python patch.py <dec_dir> <mod_dir>"""
import os, shutil, sys

dec, mod = sys.argv[1], sys.argv[2]

def patch(rel, anchor, insert, after=True):
    p = os.path.join(dec, rel)
    s = open(p, encoding="utf-8").read()
    if s.count(anchor) != 1:
        sys.exit(f"anchor not unique/found ({s.count(anchor)}) in {rel}: {anchor!r}")
    s = s.replace(anchor, anchor + insert if after else insert + anchor)
    open(p, "w", encoding="utf-8", newline="\n").write(s)
    print("patched", rel)

S5 = "smali_classes5/com/android/launcher3/"

# 1. All-apps list / search / widgets: hidden packages are not shown.
patch(S5 + "AppFilter.smali",
      '    .param p1, "app"    # Landroid/content/ComponentName;\n',
      "\n    invoke-static {p1}, Lcom/hidecalc/HiddenApps;->isHidden(Landroid/content/ComponentName;)Z\n"
      "    move-result v0\n"
      "    if-eqz v0, :hc_show\n"
      "    const/4 v0, 0x0\n"
      "    return v0\n"
      "    :hc_show\n")

# 1b. On launcher start: place the calculator icon on the home screen once.
patch(S5 + "AppFilter.smali",
      "    iput-object v0, p0, Lcom/android/launcher3/AppFilter;->mFilteredComponents:Ljava/util/Set;\n",
      "\n    invoke-static {p1}, Lcom/hidecalc/HiddenApps;->onLauncherStart(Landroid/content/Context;)V\n")

# 2. Home screen / folders / dock: skip items of hidden packages while loading (not deleted from DB).
patch(S5 + "model/LoaderCursor.smali",
      '    .param p3, "logger"    # Lcom/android/launcher3/model/LoaderMemoryLogger;\n',
      "\n    invoke-virtual {p1}, Lcom/android/launcher3/model/data/ItemInfo;->getTargetComponent()Landroid/content/ComponentName;\n"
      "    move-result-object v0\n"
      "    invoke-static {v0}, Lcom/hidecalc/HiddenApps;->isHidden(Landroid/content/ComponentName;)Z\n"
      "    move-result v0\n"
      "    if-eqz v0, :hc_keep\n"
      "    return-void\n"
      "    :hc_keep\n")

# 2b. Disguise: when reading the calculator's label/icon, read the chosen app's instead.
CL = S5 + "icons/LauncherActivityCachingLogic.smali"
DISGUISE = "    invoke-static {%s}, Lcom/hidecalc/HiddenApps;->disguise(Landroid/content/pm/LauncherActivityInfo;)Landroid/content/pm/LauncherActivityInfo;\n    move-result-object %s\n"
patch(CL,
      ".method public getLabel(Landroid/content/pm/LauncherActivityInfo;)Ljava/lang/CharSequence;\n"
      "    .locals 1\n"
      '    .param p1, "object"    # Landroid/content/pm/LauncherActivityInfo;\n',
      "\n" + DISGUISE % ("p1", "p1"))
patch(CL,
      ".method public loadIcon(Landroid/content/Context;Landroid/content/pm/LauncherActivityInfo;)Lcom/android/launcher3/icons/BitmapInfo;\n"
      "    .locals 4\n"
      '    .param p1, "context"    # Landroid/content/Context;\n'
      '    .param p2, "object"    # Landroid/content/pm/LauncherActivityInfo;\n',
      "\n" + DISGUISE % ("p2", "p2"))

# 3. Manifest: calculator (app icon) + hidden-apps screen.
activities = '''
        <activity android:name="com.hidecalc.CalculatorActivity" android:label="מחשבון" android:icon="@drawable/hc_ic_calc" android:roundIcon="@drawable/hc_ic_calc" android:exported="true" android:taskAffinity="com.hidecalc.calc" android:theme="@android:style/Theme.DeviceDefault.NoActionBar" android:screenOrientation="unspecified" android:configChanges="orientation|screenSize|keyboardHidden">
            <intent-filter>
                <action android:name="android.intent.action.MAIN"/>
                <category android:name="android.intent.category.LAUNCHER"/>
            </intent-filter>
        </activity>
        <service android:name="com.hidecalc.NotifGuard" android:exported="true" android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE">
            <intent-filter>
                <action android:name="android.service.notification.NotificationListenerService"/>
            </intent-filter>
        </service>
        <activity android:name="com.hidecalc.HiddenAppsActivity" android:label="מחשבון" android:exported="false" android:taskAffinity="com.hidecalc.calc" android:excludeFromRecents="true" android:theme="@android:style/Theme.DeviceDefault.NoActionBar" android:configChanges="orientation|screenSize|keyboardHidden"/>
'''
patch("AndroidManifest.xml", "</application>", activities, after=False)

# 4. Icon resources.
src = os.path.join(mod, "res")
for root, _, files in os.walk(src):
    for f in files:
        rel = os.path.relpath(os.path.join(root, f), src)
        dst = os.path.join(dec, "res", rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy(os.path.join(root, f), dst)
        print("added res", rel)
