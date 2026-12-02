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
        <provider android:name="androidx.core.content.FileProvider" android:authorities="com.android.launcher3.hidecalc.files" android:exported="false" android:grantUriPermissions="true">
            <meta-data android:name="android.support.FILE_PROVIDER_PATHS" android:resource="@xml/hc_file_paths"/>
        </provider>
        <activity android:name="com.hidecalc.LockActivity" android:exported="false" android:excludeFromRecents="true" android:taskAffinity="com.hidecalc.lock" android:launchMode="singleTask" android:theme="@android:style/Theme.Translucent.NoTitleBar" android:configChanges="orientation|screenSize|keyboardHidden"/>
        <activity android:name="com.hidecalc.HiddenAppsActivity" android:label="מחשבון" android:exported="false" android:taskAffinity="com.hidecalc.calc" android:excludeFromRecents="true" android:theme="@android:style/Theme.DeviceDefault.NoActionBar" android:configChanges="orientation|screenSize|keyboardHidden"/>
'''
# Front camera for intruder photos (runtime permission, asked from the vault settings).
patch("AndroidManifest.xml", "    <application ",
      '    <uses-permission android:name="android.permission.CAMERA"/>\n'
      '    <uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE"/>\n', after=False)

if os.environ.get("HC_DEBUG") == "1":
    # Test build: allow opening the vault from adb (decoy mode) to screenshot the design.
    activities = activities.replace('android:name="com.hidecalc.HiddenAppsActivity" android:label="מחשבון" android:exported="false"',
                                    'android:name="com.hidecalc.HiddenAppsActivity" android:label="מחשבון" android:exported="true"')
    bf = os.path.join(mod, "java", "com", "hidecalc", "BuildFlags.java")
    src_bf = open(bf, encoding="utf-8").read().replace("DEBUG = false", "DEBUG = true")
    open(bf, "w", encoding="utf-8").write(src_bf)
    print("DEBUG build")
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
