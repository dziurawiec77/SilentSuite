"""Validate the individual cases and the overall AndroidJUnitRunner result."""
from pathlib import Path
import re
import sys

S = 'StorageInstrumentedTest'
V = 'VaultInstrumentedTest'
GROUPS = {
    'fast': [(S, 'installedPackageDoesNotAskForNetworkOrAdvertisingPermissions'),
             (V, 'migratesVersionOneWithoutRewritingNotes')],
    'ui': [('NotebookUiTest', 'firstRunNotesLockThemesAndNavigation')],
    'media': [(V, 'offlineScanProducesTwoPdfPagesAndImagePreview'),
              (V, 'exifOrientationAndDamagedPdfDoNotPreventNextPreview')],
    'data': [(V, 'largeImportCancellationCopyExportAndDamagedBlob'),
             (V, 'multiSelectIsAtomicAndTrashClearsAssociatedReminders')],
    'storage': [(S, 'protectedNotebookSurvivesNewKeysSessionAndDetectsDamage'),
                (S, 'threeFailedAttemptsStartCredentialCooldown')],
    'restore': [(V, 'portableRestoreWithNewKeystoreAndCancelledReplace')],
}


def cases(group):
    items = sum(GROUPS.values(), []) if group == 'all' else GROUPS[group]
    return [f'com.silentpocket.app.{cls}#{name}' for cls, name in items]


def check(text, group):
    expected = cases(group)
    text = text.replace('\r', '')
    if ('FAILURES' in text or 'INSTRUMENTATION_FAILED' in text
            or re.findall(r'^INSTRUMENTATION_CODE: (.*)$', text, re.M) != ['-1']
            or re.findall(r'^OK \((\d+) tests?\)$', text, re.M) != [str(len(expected))]):
        raise ValueError('Missing successful instrumentation summary')
    parts = re.split(r'^INSTRUMENTATION_STATUS_CODE: (.*)$', text, flags=re.M)
    actual = {}
    for block, status in zip(parts[::2], parts[1::2]):
        cls = re.findall(r'^INSTRUMENTATION_STATUS: class=(.*)$', block, re.M)
        test = re.findall(r'^INSTRUMENTATION_STATUS: test=(.*)$', block, re.M)
        if len(cls) != 1 or len(test) != 1:
            raise ValueError('Ambiguous instrumentation result')
        actual.setdefault(cls[0] + '#' + test[0], []).append(status)
    if actual != {case: ['1','0'] for case in expected}:
        raise ValueError('Missing, duplicate, skipped, failed or unexpected method result')
    return len(expected)


if __name__ == '__main__':
    group = sys.argv[1]
    if group not in (*GROUPS, 'all'):
        raise SystemExit('Unknown group')
    if len(sys.argv) == 2:
        print(','.join(cases(group)))
    else:
        try:
            n = check(Path(sys.argv[2]).read_text(errors='replace'), group)
        except ValueError as error:
            raise SystemExit(str(error))
        print(f'API {sys.argv[3]} {group} {n}/{n} instrumented tests: PASS')
