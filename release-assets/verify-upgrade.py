#!/usr/bin/env python3
"""Isolated AVD only. Creates synthetic data in the old signed app, updates to
the new signed APK via install -r, verifies the old note and password.
No physical phone, credentials, personal data or destructive uninstall."""
import argparse, re, subprocess, time, xml.etree.ElementTree as ET
from pathlib import Path
p=argparse.ArgumentParser()
p.add_argument('--serial',required=True)
p.add_argument('--old',required=True)
p.add_argument('--new',required=True)
a=p.parse_args()
assert a.serial.startswith('emulator-'), "Refusing non-emulator"
base=['adb','-s',a.serial]
def adb(*args,check=True):
    return subprocess.run(base+list(args),text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,check=check,timeout=70).stdout
assert adb('shell','getprop','ro.kernel.qemu').strip()=='1' or adb('shell','getprop','ro.boot.qemu').strip()=='1'
pkg='pl.silentnote'
assert pkg not in adb('shell','pm','list','packages',pkg), 'Requires fresh disposable emulator'
PW='synthetic-update-1234'
TITLE='UpdateVerification33'
BODY='PreserveThisNote10300'
FOLDER='SyntheticFolder'
def ui():
    r=adb('shell','uiautomator','dump','/sdcard/sn-upgrade.xml',check=False)
    if 'ERROR' in r: return []
    raw=adb('shell','cat','/sdcard/sn-upgrade.xml',check=False)
    try: return list(ET.fromstring(raw).iter('node'))
    except ET.ParseError: return []
def exact(n,text):
    return any(n.attrib.get(k)==text for k in ('text','content-desc','hint'))
def locate(text,timeout=50,scroll=False):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        nodes=ui()
        for n in nodes:
            if exact(n,text) and n.attrib.get('enabled')!='false':
                b=[int(x) for x in re.findall(r'\d+',n.attrib.get('bounds',''))]
                if len(b)==4 and b[2]>b[0] and b[3]>b[1]:
                    return n,b
        if scroll:
            size=re.findall(r'(\d+)x(\d+)',adb('shell','wm','size'))[-1]
            w,h=map(int,size)
            adb('shell','input','swipe',str(w//2),str(h*3//4),str(w//2),str(h//3),'350')
        time.sleep(0.35)
    raise RuntimeError('Missing expected synthetic screen control: '+text)
def tap(text,scroll=False):
    n,b=locate(text,scroll=scroll)
    adb('shell','input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2))
def text(hint,value):
    tap(hint,scroll=True)
    adb('shell','input','text',value)
    # Back only if keyboard is shown; the app's back action must not run.
    inp=adb('shell','dumpsys','input_method')
    if re.search(r'(?:mInputShown|mIsInputViewShown)=true',inp):
        adb('shell','input','keyevent','4')
    time.sleep(.25)
def start():
    adb('shell','am','start','-W','-n',pkg+'/.MainActivity')
def metadata():
    dump=adb('shell','dumpsys','package',pkg)
    def get(pattern):
        found=re.search(pattern,dump)
        assert found,pattern
        return found.group(1).strip()
    return get(r'(?:userId|appId)=(\d+)'),get(r'firstInstallTime=(.+)'),get(r'versionCode=(\d+)')
adb('shell','wm','dismiss-keyguard',check=False)
print('install old signed APK',flush=True)
assert 'Success' in adb('install',a.old)
old=metadata(); assert old[2]=='10200',old
start()
locate('Utwórz notes')
text('Hasło główne',PW)
text('Powtórz hasło',PW)
tap('Utwórz notes',scroll=True)
locate('Nowa notatka')
tap('Nowa notatka')
text('Tytuł',TITLE)
text('Zacznij pisać…',BODY)
text('Folder lub nowa nazwa',FOLDER)
tap('Przypnij na górze',scroll=True)
tap('Zapisz i wróć',scroll=True)
locate(TITLE)
tap('Zablokuj')
locate('Odblokuj')
adb('shell','am','force-stop',pkg)
print('install -r new signed APK',flush=True)
assert 'Success' in adb('install','-r',a.new)
new=metadata(); assert new[:2]==old[:2] and new[2]=='10300',(old,new)
start()
locate('Odblokuj')
assert not any(exact(n,'Odblokuj biometrycznie') for n in ui()),'Biometry must be off after update until opt-in'
text('Hasło główne',PW)
tap('Odblokuj',scroll=True)
locate(TITLE)
tap(TITLE)
locate(BODY)
locate(FOLDER,scroll=True)
tap('Zapisz i wróć',scroll=True)
tap('Ustawienia i kopie')
locate('Biometria wyłączona.',scroll=True)
locate('SilentNote 1.3.0',scroll=True)
print('UPGRADE PASS: original UID, first install time, password, note title/body/folder preserved; biometrics opt-in is off.',flush=True)

# Optional positive-path fingerprint test on an emulator. This is separate
# from upgrade acceptance: if the system enrollment UI is not automatable,
# report that limitation instead of claiming a biometric pass.
def try_enroll_fingerprint():
    pin='2580'
    if 'set to' not in adb('shell','locksettings','set-pin',pin,check=False).lower():
        print('BIO ENROLLMENT UNCONFIRMED: could not set synthetic AVD screen PIN.',flush=True)
        return False
    adb('shell','am','start','-a','android.settings.BIOMETRIC_ENROLL',
        '--ei','android.provider.extra.BIOMETRIC_AUTHENTICATORS_ALLOWED','15',check=False)
    deadline=time.monotonic()+120
    submitted=False
    while time.monotonic()<deadline:
        nodes=ui()
        labels=[n.attrib.get('text','').strip() for n in nodes]
        if not submitted and any('confirm your pin' in x.lower() or 'enter your pin' in x.lower() for x in labels):
            adb('shell','input','text',pin)
            adb('shell','input','keyevent','66')
            submitted=True
            time.sleep(1)
            continue
        def visible(text): return next((n for n in nodes if exact(n,text) and n.attrib.get('enabled')!='false'),None)
        for word in ('Done','Finish'):
            if visible(word) and any('fingerprint' in lab.lower() for lab in labels):
                tap(word); return True
        clicked=False
        for word in ('Fingerprint','Next','Continue','I agree','Start','Enroll'):
            if visible(word):
                tap(word); clicked=True; break
        if clicked:
            time.sleep(.6); continue
        if any('fingerprint' in x.lower() or 'sensor' in x.lower() for x in labels):
            adb('emu','finger','touch','1',check=False)
            time.sleep(.3)
            adb('emu','finger','remove','1',check=False)
        time.sleep(.6)
    return False

if try_enroll_fingerprint():
    start()
    locate('Odblokuj')
    text('Hasło główne',PW)
    tap('Odblokuj',scroll=True)
    locate(TITLE)
    tap('Ustawienia i kopie')
    try:
        locate('Włącz biometrię',timeout=15,scroll=True)
    except RuntimeError:
        print('BIO ENROLLMENT UNCONFIRMED: Android did not expose a strong enrolled biometric to SilentNote.',flush=True)
    else:
        def touch_until(text,timeout=30):
            end=time.monotonic()+timeout
            while time.monotonic()<end:
                adb('emu','finger','touch','1',check=False)
                time.sleep(.5)
                adb('emu','finger','remove','1',check=False)
                if any(exact(n,text) for n in ui()):return
                time.sleep(.5)
            raise RuntimeError('Biometric operation did not reach '+text)
        tap('Włącz biometrię',scroll=True)
        text('Obecne hasło',PW)
        tap('Potwierdź hasło i włącz',scroll=True)
        touch_until('Biometria włączona. Zachowaj hasło główne.')
        tap('Zablokuj')
        tap('Odblokuj biometrycznie',scroll=True)
        touch_until(TITLE)
        tap('Ustawienia i kopie')
        tap('Wyłącz biometrię',scroll=True)
        locate('Biometria wyłączona.',scroll=True)
        tap('Zablokuj')
        locate('Odblokuj')
        assert not any(exact(n,'Odblokuj biometrycznie') for n in ui())
        text('Hasło główne',PW)
        tap('Odblokuj',scroll=True)
        locate(TITLE)
        print('BIOMETRIC PASS: enrolled strong fingerprint, enabled with password, biometric unlock, disabled and password fallback.',flush=True)
else:
    print('BIO ENROLLMENT UNCONFIRMED: system enrollment UI did not finish in the isolated AVD.',flush=True)
