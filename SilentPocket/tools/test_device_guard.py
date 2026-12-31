"""Contract checks for the test runner. No Android device is contacted."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

import re
from device_results import GROUPS, cases, check

src = Path(__file__).resolve().parents[1]/'app/src/androidTest'
found = sorted('com.silentpocket.app.'+f.stem+'#'+name for f in src.rglob('*.kt')
               for name in re.findall(r'@Test\s+fun (\w+)\(',f.read_text()))
assert len(set(found)) == 10 and found == sorted(cases('all'))


def fixture(group, mode='ok'):
    tests = cases(group)
    if mode == 'incomplete':
        tests.pop()
    elif mode == 'duplicate':
        tests[-1] = tests[0]
    elif mode == 'unexpected':
        tests[-1] += 'Unknown'
    lines = []
    for case in tests:
        cls, method = case.split('#')
        for status in ('1', '0'):
            lines += [f'INSTRUMENTATION_STATUS: class={cls}',
                      f'INSTRUMENTATION_STATUS: test={method}',
                      f'INSTRUMENTATION_STATUS_CODE: {status}']
    if mode == 'skipped':
        lines[-1] = 'INSTRUMENTATION_STATUS_CODE: -3'
    if mode == 'reversed':
        lines[-1], lines[-4] = lines[-4], lines[-1]
    lines.append(f'OK ({len(tests)} test' + ('s)' if len(tests) != 1 else ')'))
    if mode != 'interrupted':
        lines.append('INSTRUMENTATION_CODE: -1')
    return '\r\n'.join(lines) + '\r\n'


for group in GROUPS:
    assert check(fixture(group), group) == len(cases(group))
print('Six test groups match the 10 Android source methods. Mock summaries: PASS')

with tempfile.TemporaryDirectory() as work:
    root = Path(work)
    (root/'tools').mkdir()
    shutil.copy(Path(__file__).with_name('test_device.sh'), root/'tools')
    shutil.copy(Path(__file__).with_name('device_results.py'),root/'tools')
    for rel in ('debug/app-debug.apk', 'androidTest/debug/app-debug-androidTest.apk'):
        target = root/'app/build/outputs/apk'/rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(b'test fixture only')
    adb = root/'adb'
    adb.write_text("""#!/bin/bash
shift 2
case "$*" in
  "shell getprop ro.build.version.sdk") echo "$API" ;;
  "shell getprop sys.boot_completed") echo "$BOOT" ;;
  "shell pm list packages com.silentpocket.app") echo "$EXISTING" ;;
  "install -t "*) echo "INSTALL_REQUEST" ;;
  "shell am instrument"*)
    cat mock_result ;;
  *) exit 37 ;;
esac
""")
    adb.chmod(0o700)
    for name, serial, overrides, allowed, install in [
        ('physical-device-id', 'R0123456', {}, False, False),
        ('unsupported-SDK', 'emulator-5554', {'API':'32'}, False, False),
        ('boot-pending', 'emulator-5554', {'BOOT':''}, False, False),
        ('existing-package', 'emulator-5554', {'EXISTING':'package:com.silentpocket.app'}, False, False),
        *((mode, 'emulator-5554', {}, False, True) for mode in
          ('incomplete', 'skipped', 'duplicate', 'unexpected', 'reversed', 'interrupted')),
        ('complete-api-33', 'emulator-5554', {}, True, True),
        ('complete-api-35', 'emulator-5556', {'API':'35'}, True, True),
    ]:
        (root/'mock_result').write_text(fixture('all',name))
        env = dict(os.environ, API='33', BOOT='1', EXISTING='', PATH=work+':'+os.environ['PATH'])
        env.update(overrides)
        res = subprocess.run(['bash','tools/test_device.sh',serial], env=env, cwd=root,
                             capture_output=True, text=True, timeout=15)
        assert (res.returncode == 0) == allowed and ('INSTALL_REQUEST' in res.stdout) == install, (name,res)
        print('Runner parser only, mock ADB,', name, 'PASS')

    shutil.copy(Path(__file__).with_name('select.sh'),root/'tools')
    adb.write_text(adb.read_text().replace('  "shell am instrument"*)', '''  "shell pm path "*) echo "package:/data/app/sample/base.apk" ;;
  "shell sha256sum "*) printf %s "$FIXTURE" | sha256sum ;;
  "shell am instrument"*)'''))
    for action, existing, fixture_data, allowed in [
        ('install','', '',True), ('install','occupied','',False), ('fast','','mismatch',False),
        ('fast','','test fixture only',True), ('ui','','test fixture only',True),
        ('typo','','test fixture only',False),
    ]:
        env = dict(os.environ, API='33', BOOT='1', EXISTING=existing, FIXTURE=fixture_data,
                   PATH=work+':'+os.environ['PATH'])
        (root/'mock_result').write_text(fixture(action if action in GROUPS else 'all'))
        res = subprocess.run(['bash','tools/select.sh','emulator-5554',action], env=env, cwd=root,
                             capture_output=True, text=True, timeout=15)
        assert (res.returncode == 0) == allowed, (action,res)
        assert ('INSTALL_REQUEST' in res.stdout) == (action == 'install' and allowed)
        assert len(list((root/'logs').glob('*.log'))) == int(allowed and action != 'install')
        shutil.rmtree(root/'logs', ignore_errors=True)
    print('Group runner, mock ADB, clean install, existing package, APK digest and method selection: PASS')
