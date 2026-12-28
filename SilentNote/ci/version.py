"""Read the same release version as the Android Gradle project."""
from pathlib import Path
import re

NAME = (Path(__file__).resolve().parents[1] / 'VERSION').read_text('ascii').strip()
if not re.fullmatch(r'[1-9][0-9]{0,4}\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)', NAME):
    raise ValueError('VERSION must contain major.minor.patch with minor and patch in 0..99')
major, minor, patch = map(int, NAME.split('.'))
CODE = major * 10000 + minor * 100 + patch

if __name__ == '__main__':
    print(NAME, CODE)
