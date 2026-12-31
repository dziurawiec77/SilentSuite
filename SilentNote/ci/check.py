from version import NAME, CODE
import sys, subprocess, xml.etree.ElementTree as ET
apk, variant = sys.argv[1:]
def check(ok):
    if not ok:
        raise SystemExit("APK check failed")
check(variant in ("local","release","unsigned","debug"))
root=ET.fromstring(subprocess.check_output(["apkanalyzer","manifest","print",apk]))
a="{http://schemas.android.com/apk/res/android}"
check(root.tag=="manifest" and root.get("package")=="pl.silentnote"+{"debug":".debug","local":".local"}.get(variant,""))
check([e.get(a+"name") for e in root.iter() if e.tag.split("}")[-1].startswith("uses-permission")]==["android.permission.USE_BIOMETRIC"])
check(root.get(a+"versionName")==NAME and root.get(a+"versionCode")==str(CODE))
sdk=root.find("uses-sdk")
check(sdk.get(a+"minSdkVersion")=="33" and sdk.get(a+"targetSdkVersion")=="36")
app=root.find("application")
check(app.get(a+"allowBackup")=="false")
check(app.get(a+"usesCleartextTraffic")=="false")
check(app.get(a+"fullBackupContent")=="false" and app.get(a+"dataExtractionRules"))
check(app.get(a+"label")=="SilentNote")
check(len(app.findall("activity"))==1)
check(not any(app.findall(t) for t in ("service","provider","receiver","activity-alias")))
check(app.get(a+"debuggable","false")==("true" if variant=="debug" else "false"))
check([e.get(a+"name") for e in app if e.get(a+"exported")=="true"]==["pl.silentnote.MainActivity"])
if variant!="unsigned":
    subprocess.run(["apksigner","verify","--verbose","--print-certs",apk],check=True)
