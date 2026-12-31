"""Generate offline About text from the two reviewed policies. --check never writes."""
from pathlib import Path
from xml.sax.saxutils import escape
import re
import sys
ROOT = Path(__file__).resolve().parents[1]
for lang, folder in [('PL','values-pl'),('EN','values')]:
    parts = (ROOT/f'PRIVACY_POLICY_{lang}.md').read_text().strip().split('\n\n')
    title = parts.pop(0).removeprefix('# ')
    body = '\\n\\n'.join(parts).replace('**','')
    target = ROOT/'app/src/main/res'/folder/'strings.xml'
    s = target.read_text()
    clean = re.sub(r'    <string name="privacy_(?:title|body)">.*?</string>\n', '', s)
    new = clean.replace('</resources>',f'    <string name="privacy_title">{escape(title)}</string>\n'
                        f'    <string name="privacy_body">{escape(body)}</string>\n</resources>')
    if '--check' in sys.argv:
        assert new == s, f'Outdated policy {lang}'
    else:
        target.write_text(new)
print('Offline privacy text matches both policies: PASS')
