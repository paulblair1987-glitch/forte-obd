"""Build GT Theme offline from the project's verified icon and installer archive."""
import hashlib,json,subprocess,sys
from pathlib import Path
from zipfile import ZipFile,ZipInfo,ZIP_DEFLATED
out=Path('out')
src=Path(sys.argv[1])
assert hashlib.sha256(src.read_bytes()).hexdigest()=='fc800f8e60211dc190b90c0bf33ffe9c50640687c17b39bb17890ebc1774bcfd'
with ZipFile(src) as z:
    assert not z.testzip()
    data={n:z.read(n) for n in z.namelist() if n.startswith(('scripts/', 'files/theme/icons/')) or n=='UPSTREAM-LICENSE.md'}
assert sum(n.startswith('scripts/') for n in data)==4
theme='gt-theme'
def run(*args):
    subprocess.run(args,check=True)
def encoded(obj):
    return (json.dumps(obj,indent=2)+chr(10)).encode()
def save(name,entries):
    with ZipFile(out/name,'w') as z:
        for key,value in entries.items():
            info=ZipInfo(key,(2026,12,16,0,0,0))
            info.create_system=3
            info.external_attr=(0o100755 if key.endswith('.sh') else 0o100644)<<16
            z.writestr(info,value,compress_type=ZIP_DEFLATED)
    with ZipFile(out/name) as z:
        assert not z.testzip() and all(z.read(k)==v for k,v in entries.items())
data['files/PACK_ID']=theme.encode()
data['NEMESIS.data']=b"""[nemesis]
version=1.1
id=ccnc.theme.gt-theme
name=GT Theme
type=application
package-version=1.0.0
short-desc="GT emblem, graphite wallpaper and matching video."
detailed-desc="Select GT Theme in ccNC Setup > Screen Theme > ccNC Theme. Uses icons from Jacob Pantuso's pack."
os=any
models=any
preinstall=scripts/pre.sh
postinstall=scripts/post.sh
preuninstall=scripts/preun.sh
"""
data['ATTRIBUTION.txt']=b"""GT Theme uses the icons and installer from the local Neon Drive Dusk pack,
based on Neon Drive by Jacob Pantuso. Original license in UPSTREAM-LICENSE.md.
https://creativecommons.org/licenses/by/4.0/
New wallpaper, clips, colors and branding for personal use. No claim to OEM marks.
"""
data['files/theme/theme.json']=encoded(dict(id=theme,name='GT Theme',author='GT remix / Jacob Pantuso',version='1.0.0',
    description='Red GT badge on graphite with matching startup and shutdown clips.',
    brands=['kia'],light=False,colors=dict(background=['#05060C','#0F111B','#181B23','#070811'],
    glow1='#30BB1734',glow2='#32272A39',shade='#A0030409',card='#CD151721',subtext='#EDECF8',accent='#FF7178'),
    wallpaper='wallpaper.jpg',icons='icons',boot_video='boot.mp4',shutdown_video='shutdown.mp4'))
data['files/theme/wallpaper.jpg']=(out/'GT-1920.jpg').read_bytes()
for clip,duration,fade in [('boot',4,'fade=t=in:st=0:d=0.65'),('shutdown',3,'fade=t=out:st=1.55:d=1.35')]:
    f=out/(clip+'.mp4')
    run('ffmpeg','-v','error','-y','-loop','1','-framerate','30','-i',out/'GT-1920.png','-t',str(duration),
        '-vf',fade,'-c:v','libx264','-crf','16','-pix_fmt','yuv420p','-profile:v','baseline','-level:v','4.0','-an','-movflags','+faststart',f)
    run('ffmpeg','-v','error','-xerror','-i',f,'-f','null','-')
    data['files/theme/'+clip+'.mp4']=f.read_bytes()
for name,content in data.items():
    if name.startswith('files/theme/'):
        p=out/theme/name[len('files/theme/'):]
        p.parent.mkdir(parents=True,exist_ok=True)
        p.write_bytes(content)
run(sys.executable,sys.argv[2],out/theme)
save('ccnc.theme.gt-theme.zip',data)
boot=dict(formatVersion=1,id=theme,name='GT Theme',author='GT Performance',version='1.0.0',revision=1,
    category='Fantasy / Art',description='GT emblem on graphite.',hasOnBoot=True,hasPowerOff=False,
    hasWelcomeVideo=False,resolution='1920x720',minAppVersion='1.0.1',compatibleVersions=['1.0.1+'],tags=['gt','boot'])
save('GT-Theme-Boot.zip',{'boottheme.json':encoded(boot),'preview_onboot.jpg':data['files/theme/wallpaper.jpg'],
    **{f'onboot/splash_{w}x720.jpg':(out/f'GT-{w}.jpg').read_bytes() for w in (1280,1920)}})
print('Checked GT Theme archives, clips and',sum('/icons/' in k for k in data),'icons')
