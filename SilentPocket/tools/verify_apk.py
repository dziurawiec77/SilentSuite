#!/usr/bin/env python3
"""Check the actual, signed release against this checkout. Android Build Tools 37."""
from pathlib import Path
import hashlib
import os
import re
import shutil
import struct
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = 'com.silentpocket.app'

def require(condition, message):
    if not condition:
        raise SystemExit(message)

def run(name, *args):
    path = os.environ.get(name.upper()) or shutil.which(name)
    if not path:
        path = Path(os.environ['ANDROID_HOME']) / 'build-tools/37.0.0' / name
    return subprocess.check_output([path, *args], text=True, stderr=subprocess.STDOUT)

def check_elf(name, data):
    require(data[:4] == b'\x7fELF' and data[5] == 1, name + ': not a little-endian ELF')
    is64 = data[4] == 2
    start, = struct.unpack_from('<Q' if is64 else '<I', data, 32 if is64 else 28)
    step, count = struct.unpack_from('<HH', data, 54 if is64 else 42)
    loads = 0
    for index in range(count):
        entry = struct.unpack_from('<IIQQQQQQ' if is64 else '<IIIIIIII', data, start + step * index)
        if entry[0] != 1:
            continue
        loads += 1
        offset, vaddr = entry[2:4] if is64 else entry[1:3]
        require(entry[-1] >= 16384 and (vaddr - offset) % 16384 == 0, name + ': segment alignment')
    require(loads > 0, name + ': missing PT_LOAD')

def check(apk):
    config = (ROOT / 'app/build.gradle.kts').read_text()
    version = re.search(r'versionName = "([^"]+)"', config)[1]
    code = re.search(r'versionCode = (\d+)', config)[1]
    expected = (ROOT / 'signer.sha256').read_text().strip().lower()
    require(re.fullmatch('[0-9a-f]{64}', expected), 'Invalid certificate fingerprint file')
    # Probe both signature formats. The APK still requires API 33.
    schemes = run('apksigner', 'verify', '--verbose', '--min-sdk-version', '24',
                  '--max-sdk-version', '37', apk)
    for version_number in (2, 3):
        require(re.search(rf'Verified using v{version_number} scheme [^\n]+: true', schemes),
                'Missing signature scheme v' + str(version_number))
    print('APK v2 + v3 signature checks: PASS')
    for api in (33, 35, 37):
        certs = run('apksigner', 'verify', '--print-certs', '--min-sdk-version', str(api),
                    '--max-sdk-version', str(api), apk)
        digests = re.findall(r'certificate SHA-256 digest: ([0-9a-fA-F]+)', certs)
        require({s.lower() for s in digests} == {expected}, 'Wrong signer at API ' + str(api))
        print(f'API {api} signature and certificate: PASS')
    manifest = run('aapt2', 'dump', 'badging', apk)
    require(f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'" in manifest, 'Release identity mismatch')
    require("minSdkVersion:'33'" in manifest and "targetSdkVersion:'37'" in manifest, 'Unexpected SDK')
    require('application-debuggable' not in manifest, 'Debug APK')
    permissions = set(re.findall(r"uses-permission[^:]*: name='([^']+)'", manifest))
    expected_perms = {'android.permission.' + p for p in
                      ('CAMERA', 'POST_NOTIFICATIONS', 'RECEIVE_BOOT_COMPLETED', 'USE_BIOMETRIC', 'USE_FINGERPRINT')}
    expected_perms.add(PACKAGE + '.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION')
    require(permissions == expected_perms, 'Unexpected permissions: ' + str(permissions))
    tree = run('aapt2', 'dump', 'xmltree', apk, '--file', 'AndroidManifest.xml')
    for attr, val in [('allowBackup','false'), ('usesCleartextTraffic','false'), ('isolatedProcess','true')]:
        require(re.search(r':' + attr + r'\(0x\w+\)=' + val, tree), 'Check ' + attr)
    require(len(re.findall(r':exported\(0x\w+\)=true', tree)) == 1, 'Unexpected exported components')
    print(f'{PACKAGE} {version} ({code}), SDK 33..target 37, permissions and manifest: PASS')
    run('zipalign', '-c', '-P', '16', '4', apk)
    with zipfile.ZipFile(apk) as z:
        require(z.testzip() is None, 'ZIP integrity failure')
        names = z.namelist()
        require(len(names) == len(set(names)), 'Repeated entry')
        require(not any(re.search(r'(?i)\.(p12|pfx|jks|keystore|pk8|key|pem)$|MAXI-ONLY', n) for n in names), 'Private material in APK')
        libs = [n for n in names if n.startswith('lib/') and n.endswith('.so')]
        abis = {n.split('/')[1] for n in libs}
        require(abis == {'arm64-v8a', 'armeabi-v7a', 'x86', 'x86_64'}, 'Review native ABIs')
        for name in libs:
            check_elf(name, z.read(name))
        print(f'ZIP and ELF 16 KiB alignment ({len(libs)} native files, {len(abis)} ABIs): PASS')
    print('Signer SHA-256:', expected)
    print('APK SHA-256:', hashlib.sha256(apk.read_bytes()).hexdigest())

if __name__ == '__main__':
    if len(sys.argv) != 2:
        raise SystemExit('Usage: python3 tools/verify_apk.py RELEASE.apk')
    check(Path(sys.argv[1]).resolve())
