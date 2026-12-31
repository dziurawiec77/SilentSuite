"""Offline regression checks on source, SQL and release assets. No Android execution."""
import re
import sqlite3
import struct
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
from verify_project import verify_manifest, ANDROID, TOOLS, ROOT, MAIN

src = MAIN / 'java/com/silentpocket/app'
all_code = '\n'.join(file.read_text() for file in src.rglob('*.kt'))
manifest = ET.parse(MAIN / 'AndroidManifest.xml')
app = manifest.find('application')
required = {'android.permission.' + p for p in ['CAMERA', 'POST_NOTIFICATIONS', 'RECEIVE_BOOT_COMPLETED']}
assert {el.get(ANDROID+'name') for el in manifest.findall('uses-permission') if not el.get(TOOLS+'node')} == required
pdf = app.find(f"service[@{ANDROID}name='.vault.PdfService']")
assert pdf.get(ANDROID+'isolatedProcess') == 'true' and pdf.get(ANDROID+'exported') == 'false'
receiver = app.find(f"receiver[@{ANDROID}name='.reminders.ReminderReceiver']")
assert receiver.get(ANDROID+'exported') == 'false'
assert all(not el.get(ANDROID+'screenOrientation') for el in app.findall('activity'))
assert not re.search(r'\bLog\.|println\(|printStackTrace\(|java\.net\.|android\.webkit|Firebase|Crashlytics|AdMob', all_code)
assert 'fallbackToDestructiveMigration' not in all_code
for item in ['FLAG_SECURE','setRecentsScreenshotEnabled(false)','AUTH_BIOMETRIC_STRONG',
             'BiometricPrompt.CryptoObject','AES/GCM/NoPadding','PBKDF2WithHmacSHA256',
             'FLAG_IMMUTABLE','VISIBILITY_SECRET','android.content.extra.IS_SENSITIVE','RECORD_ID.matches(id)']:
    assert item in all_code, item
notification = (src/'reminders/ReminderCenter.kt').read_text().split('manager.notify(ID,')[1].split('.build())')[0]
assert 'R.string.private_alert' in notification and 'R.string.app_name' in notification
assert not any(k in notification for k in ('putExtra(', 'record.', 'item.', 'title.', '.ref'))
assert 'PdfRenderer(' not in (src/'vault/VaultPreview.kt').read_text()
assert 'PdfRenderer(' in (src/'vault/PdfService.kt').read_text()
assert 'IPageRenderer' in (MAIN/'aidl/com/silentpocket/app/vault/IPageRenderer.aidl').read_text()
print('Source privacy declarations, PDF isolation and generic notification: PASS')
with tempfile.TemporaryDirectory() as work:
    for problem in ('INTERNET','ACCESS_NETWORK_STATE','MANAGE_EXTERNAL_STORAGE','EXPORT','BACKUP'):
        tree = ET.parse(MAIN/'AndroidManifest.xml')
        if problem == 'EXPORT':
            tree.find('application/service').set(ANDROID+'exported','true')
        elif problem == 'BACKUP':
            tree.find('application').set(ANDROID+'allowBackup','true')
        else:
            ET.SubElement(tree.getroot(),'uses-permission',{ANDROID+'name':'android.permission.'+problem})
        candidate = Path(work)/'fixture.xml'
        tree.write(candidate)
        try:
            verify_manifest(candidate)
        except SystemExit:
            continue
        raise AssertionError(problem)
print('Manifest guard rejects 5 deliberately inconsistent source fixtures: PASS')

db = sqlite3.connect(':memory:')
vault = (src/'data/VaultDb.kt').read_text()
for statement in re.findall(r'db\.execSQL\("([^"]+)"\)', vault):
    db.execute(statement)
queries = dict((name,sql) for sql,name in re.findall(r'@Query\("([^"]+)"\)\s+(?:suspend )?fun (\w+)',vault))
def run(query_name, **args):
    return db.execute(queries[query_name], args)
db.execute('CREATE TABLE notes (id TEXT PRIMARY KEY,header BLOB,body BLOB)')
db.execute("INSERT INTO notes VALUES('a',x'01',x'02')")
db.execute("INSERT INTO vault_files VALUES('a',x'03')")
for key in ('reminder/n/a','reminder/f/a','reminder/backup','last_backup','restore_settings'):
    db.execute('INSERT INTO vault_state VALUES(?,?)',(key,'20'))
db.commit()
assert run('hasNote',id='a').fetchone()==(1,)
assert len(run('reminders').fetchall())==3
assert run('markDelivered',ref='reminder/f/a',expected='19',mark='-19').rowcount==0
assert run('markDelivered',ref='reminder/f/a',expected='20',mark='-20').rowcount==1
db.commit()
try:
    with db:
        assert run('updateFile',id='a',record=b'new').rowcount==1
        run('clearState',name='reminder/f/a')
        if run('updateFile',id='missing',record=b'bad').rowcount==0:
            raise InterruptedError()
except InterruptedError:
    pass
assert run('file',id='a').fetchone()==('a',b'\x03')
assert run('state',name='reminder/f/a').fetchone()==('-20',)
run('clearReminders')
assert not run('reminders').fetchall()
assert {r[0] for r in db.execute('SELECT name FROM vault_state')}=={'last_backup','restore_settings'}
db.close()
print('SQLite reminder filtering, guarded update, rollback and replacement cleanup: PASS')

for side in (48,72,96,144,192,512,1024):
    path = ROOT/'store'/('feature-1024x500.png' if side == 1024 else f'icons/SilentPocket-{side}.png')
    header = path.read_bytes()[:26]
    assert header[:8] == b'\x89PNG\r\n\x1a\n'
    assert struct.unpack('>IIBB',header[16:]) == (side,500 if side == 1024 else side,8,2 if side == 1024 else 6)
    assert path.stat().st_size < 1024*1024
print('Store dimensions, PNG depth, colour modes and size of 7 files: PASS')
for path in (MAIN/'res').glob('values*/strings.xml'):
    entries = ET.parse(path).findall('string')
    assert len(entries)==len({el.get('name') for el in entries})
    assert all(el.text and el.text.strip() for el in entries)
print('Unique nonempty string resources: PASS')
