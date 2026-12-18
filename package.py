from io import BytesIO
import os
import re
from pathlib import Path
import subprocess
import sys
from zipfile import ZIP_DEFLATED, ZipFile

PACKAGE = 'com.fortegt.obd-0.5.19.zip'
INNER = '''[nemesis]
version=1.1
id=com.fortegt.obd
name=GT Performance
type=application
package-version=0.5.19
short-desc=GT Performance 0.5.19
os=any
models=any

[app.0]
kind=apk
path=app/Forte-OBD.apk
package=com.fortegt.obd
component=com.fortegt.obd/.DashboardActivity
'''
OUTER = f'''[nemesis]
version=1.1
type=list

[package.0]
path=packages/{PACKAGE}
name=GT Performance
short-desc=GT Performance 0.5.19
'''

def check_version(manifest):
    versions=[line.split('=',1)[1] for line in manifest.splitlines() if line.startswith('package-version=')]
    if len(versions)!=1 or not re.fullmatch(r'[0-9]+(?:\.[0-9]+)+',versions[0]):
        raise ValueError('NEMESIS package-version must be dotted numbers')

def package(apk):
    check_version(INNER)
    # Presence check only. Run apksigner verify --min-sdk-version 19 --print-certs first.
    with ZipFile(apk) as z:
        names = z.namelist()
        if not ('AndroidManifest.xml' in names and 'classes.dex' in names and any(n.startswith('META-INF/') and n.upper().endswith(('.RSA','.DSA','.EC')) for n in names)):
            raise SystemExit('Expected a built APK with v1 signature. Sign with original key first.')
    sdk = os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
    if not sdk:
        raise SystemExit('Set ANDROID_HOME to verify the signed APK version.')
    aapt = Path(sdk) / 'build-tools' / '36.0.0' / ('aapt2.exe' if os.name == 'nt' else 'aapt2')
    metadata = subprocess.check_output([str(aapt), 'dump', 'badging', str(apk)], text=True, encoding='utf-8')
    expected = "package: name='com.fortegt.obd' versionCode='34' versionName='0.5.19'"
    if not metadata.startswith(expected):
        raise SystemExit('Expected com.fortegt.obd version 0.5.19 (versionCode 34).')
    nested=BytesIO()
    with ZipFile(nested,'w',ZIP_DEFLATED) as z:
        z.writestr('NEMESIS.data',INNER); z.write(apk,'app/Forte-OBD.apk')
    dest=apk.with_name(f'{apk.stem}-NEMESIS-USB.zip')
    with ZipFile(dest,'w',ZIP_DEFLATED) as z:
        z.writestr('NEMESIS.data',OUTER); z.writestr(f'packages/{PACKAGE}',nested.getvalue())
    with ZipFile(dest) as z:
        assert z.testzip() is None
        with ZipFile(BytesIO(z.read(f'packages/{PACKAGE}'))) as inner:
            check_version(inner.read('NEMESIS.data').decode('utf-8'))
            assert inner.testzip() is None and inner.read('app/Forte-OBD.apk')==apk.read_bytes()
    print(dest)

def layout(dest):
    # Directory form is deliberately not an installable USB archive.
    dest.mkdir(parents=True,exist_ok=True)
    (dest/'NEMESIS.data').write_text(OUTER,encoding='utf-8')
    inner=dest/'packages'/'com.fortegt.obd.zip.contents'; (inner/'app').mkdir(parents=True,exist_ok=True)
    (inner/'NEMESIS.data').write_text(INNER,encoding='utf-8')
    (inner/'app'/'PLACE_SIGNED_APK_HERE.txt').write_text('Not installable. Build/sign locally, then use package.py on signed APK. Expected name inside nested ZIP: Forte-OBD.apk.\n',encoding='utf-8')
    (dest/'NOT-INSTALLABLE.txt').write_text('Layout example only. Do not copy to USB. package.py produces the actual nested NEMESIS archive after local signing.\n',encoding='utf-8')

if __name__=='__main__':
    if len(sys.argv)==3 and sys.argv[1]=='--layout': layout(Path(sys.argv[2]))
    elif len(sys.argv)==2: package(Path(sys.argv[1]))
    else: raise SystemExit('Usage: python package.py SIGNED.apk | --layout DIRECTORY')
