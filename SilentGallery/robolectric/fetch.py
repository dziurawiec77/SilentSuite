import concurrent.futures, subprocess, zipfile
from pathlib import Path
import hashlib
def get(lib):
    g,n,v=lib.split()
    google=g.startswith('androidx.')
    base='https://dl.google.com/dl/android/maven2/' if google else 'https://repo.maven.apache.org/maven2/'
    name=n+'-'+v+('.aar' if google else '.jar')
    url=base+g.replace('.','/')+'/'+n+'/'+v+'/'+name
    path=Path(name)
    if not path.exists():
        temp=path.with_suffix('.part')
        subprocess.run(['curl','-fsSL','--retry','2',url,'-o',str(temp)],check=True)
        temp.replace(path)
    if Path('dependencies.sha256').is_file():
        expected={line.split()[1]:line.split()[0] for line in Path('dependencies.sha256').read_text().splitlines()}
        with path.open('rb') as f:
            if hashlib.file_digest(f,'sha256').hexdigest()!=expected[name]: raise ValueError(name)
    if google:Path(n+'.jar').write_bytes(zipfile.ZipFile(name).read('classes.jar'))
    print('OK', name,flush=True)
with concurrent.futures.ThreadPoolExecutor(8) as pool:
    list(pool.map(get,Path('deps.txt').read_text().splitlines()))
