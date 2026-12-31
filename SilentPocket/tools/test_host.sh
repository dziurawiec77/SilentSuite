#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 tools/sync_privacy.py --check
python3 tools/verify_project.py
python3 tools/verify_storage_migration.py
python3 tools/verify_release.py
python3 tools/verify_stream.py
java tools/CryptoProviderSmoke.java
bash -n tools/build_release.sh
bash -n tools/test_device.sh
bash -n tools/select.sh
python3 tools/test_device_guard.py
python3 - <<'PYTEST'
from pathlib import Path
import ast
for script in Path('tools').glob('*.py'):
    ast.parse(script.read_text(), filename=str(script))
print('Syntax of Python and shell tools: PASS')
PYTEST
