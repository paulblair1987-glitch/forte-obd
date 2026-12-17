"""Local only. Normalize saved capture formats into a temporary event stream."""
import csv, hashlib, io, json, re, sys, zipfile, zlib, math
from pathlib import Path
from collections import Counter, defaultdict

dest=Path(sys.argv[1])
dest.mkdir(exist_ok=True, parents=True)
out=(dest/'events.tsv').open('w',encoding='utf8',newline='')
stats=Counter()
sessions=defaultdict(dict)
sources=defaultdict(dict)
index=[]
def emit(*args):
    line='\t'.join(map(str,args))
    if '\n' in line or '\r' in line: raise ValueError('invalid event')
    print(line,file=out)
def sha(b):return hashlib.sha256(b).hexdigest()
def keep(items,key,b):
    if key in items:
        old=items[key]
        if old==b:stats['exact copies']+=1;return
        if old.startswith(b) or b.startswith(old):
            stats['prefix copies']+=1
            if len(old)>len(b):return
        else:raise ValueError('conflicting journal segment '+key)
    items[key]=b
def classify(name,b):
    n=Path(name).name
    if n.startswith('Relay-') and n.endswith('.csv'):kind='legacy'
    elif n.startswith('Forte-OBD-'):kind='radio'
    elif n.startswith('Forte-Performance-'):kind='performance'
    elif n.endswith('.cds'):kind='xtool'
    elif n.startswith('NDash-gear-'):kind='gear'
    elif n.startswith('NDash-drive-'):kind='factory'
    elif b.startswith(b'event,unix_ms,elapsed_realtime_ms,dropped,detail'):
        first=next(csv.reader([b.split(b'\n',2)[1].decode()]))
        assert first[0]=='drive' and re.fullmatch('[0-9a-f-]{36}',first[4])
        keep(sessions[first[4]],n,b)
        return
    else:return
    keep(sources[kind],sha(b),b)
def readzip(data):
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        for name in z.namelist():
            if name.endswith('.csv'):classify(name,z.read(name))
            elif name.endswith('.zip') and name.count('/')<3:
                with zipfile.ZipFile(io.BytesIO(z.read(name))) as sub:
                    for item in sub.namelist():
                        if item.endswith('.csv'):classify(item,sub.read(item))
seen=set()
for folder in sys.argv[2:]:
    root=Path(folder)
    if not root.is_dir():continue
    paths=root.glob('*') if root.name.lower() in ('download','downloads') else root.rglob('*')
    for p in sorted(paths):
        n=p.name
        if re.match(r'(GT-Performance-(?:20|All)|Forte-Relay-).*\.zip$',n,re.I):
            b=p.read_bytes()
            if sha(b) in seen:stats['duplicate phone archives']+=1;continue
            seen.add(sha(b));readzip(b)
        elif re.match(r'(?:Forte-(?:Performance|OBD)-20.*\.csv|NDash-drive-.*\.csv|NDash-gear-.*\.txt|KIA .*\.cds|Relay-\d+.*\.csv)$',n,re.I):
            classify(n,p.read_bytes())
def rows(b):
    return csv.reader(io.TextIOWrapper(io.BytesIO(b),encoding='utf-8-sig',newline=''))
def number(v):
    try:return math.isfinite(float(v))
    except ValueError:return False
def sample(stamp,pid,v):
    if 0<pid<256 and (number(v) or v=='NA'):
        emit('S',stamp,pid,v);return 1
    stats['unusable samples']+=1;return 0
def reply(cmd,raw,delay):
    if cmd.startswith('01') or cmd in ('2201A4','STPX H:7E1,D:2201A4,R:1'):
        emit('R',cmd,raw.replace('\\r','|').replace('\\n','|').replace('\r','|').replace('\n','|').replace('\t',' '),delay)
def start(kind,key):
    label=kind+'-'+sha(key.encode())[:12]
    emit('B',label)
    return label
for key,parts in sorted(sessions.items()):
    label=start('phone',key)
    base=dest/label;base.mkdir(exist_ok=True)
    count=0;version='unknown';end=False;moving=False
    for name,b in sorted(parts.items()):
        assert re.fullmatch(r'\d+\.csv',name)
        (base/name).write_bytes(b)
        stats['motion rows']+=b.count(b'\nmotion,')
        reader=csv.reader(line.decode('utf8') for line in io.BytesIO(b) if not line.startswith(b'motion,'))
        for r in reader:
            if len(r)!=5:stats['partial journal rows']+=1;continue
            k,u,t,d,v=r
            if k=='config':version=v.split(';')[0]
            if k=='end':end=True
            if k=='sample':
                seq,p,x,stamp=v.split(';')
                count+=sample(stamp,int(p),x)
                if p=='13' and number(x) and float(x)>0:moving=True
            if k=='reply':
                cmd,a,e,raw=v.split(';',3)
                reply(cmd,raw,round((int(e)-int(a))/1e6))
            if k=='dct':emit('D',*v.split(';')[:6])
    stats['phone drives']+=1
    stats['phone with samples']+=int(count>0)
    stats['moving phone drives']+=int(moving)
    stats['open journals']+=int(not end)
    index.append([label,version,count,moving,end])
for kind,items in sorted(sources.items()):
    prefix=set()
    if kind in ('radio','performance','legacy'):
        ordered=sorted(items.values())
        prefix={sha(a) for a,b in zip(ordered,ordered[1:]) if b.startswith(a)}
        stats['prefix copies']+=len(prefix)
    for key,b in sorted(items.items()):
        if key in prefix:continue
        stats[kind+' files']+=1
        label=start(kind,key)
        if kind=='xtool':
            if not b.startswith(b'LXH-DATASTREAM'):stats['unknown cds']+=1;continue
            pos=46
            for _ in range(int.from_bytes(b[14:18],'big')):
                size=int.from_bytes(b[pos-4:pos],'big')
                t=int.from_bytes(b[pos-28:pos-20],'big')
                j=json.loads(zlib.decompress(b[pos:pos+size],31));pos+=size+28
                stats['xtool frames']+=1
                for item in j['items'][j['winLeftIndex']:j['winRightIndex']+1]:
                    v=item.get('value','')
                    name=item['name'].lower()
                    if name in ('engine rpm','actual engine speed','engine speed') and item['unit'].lower()=='rpm' and number(v):sample(t,12,v)
                    elif name=='vehicle speed' and item['unit']=='mph' and number(v):sample(t,13,v)
            continue
        reader=rows(b)
        if kind=='gear':
            for r in reader:
                if r and r[0]=='poll':
                    stats['ndash polls']+=1
                    emit('F',0,float(r[4])/10)
                    for i,k in [(2,4),(3,5)]:
                        if number(r[i]):emit('F',k,r[i])
            continue
        head=next(reader,[])
        for r in reader:
            if len(r)!=len(head):stats[kind+' short rows']+=1;continue
            if kind=='radio':
                t,k,p,v=r[1:5]
                if k=='sample' and re.fullmatch('[0-9A-Fa-f]{1,2}',p):sample(t,int(p,16),v or 'NA')
                if k=='reply':reply(p,r[6],0)
                if k=='drive' and v in sessions:stats['linked radio sessions']+=1
            elif kind=='legacy' and r[0]=='reply' and number(r[5]):reply(r[3],'',round(float(r[5])/1000))
            elif kind=='performance' and r[0]=='sample':
                stats['performance rows']+=1
                for field,p in [('rpm',12),('map_psi_abs',11),('speed_mph',13),('baro_psi_abs',51)]:
                    if field in head and number(r[head.index(field)]):sample(r[2],p,r[head.index(field)])
            elif kind=='factory':
                for i,k in [(1,0),(8,6),(10,3),(11,2),(12,4)]:
                    if number(r[i]):emit('F',k,r[i])
out.close()
assert sessions and stats['phone with samples'] and stats['radio files']
with (dest/'sessions.csv').open('w',newline='') as f:
    w=csv.writer(f);w.writerow(['ID','version','samples','moving','closed']);w.writerows(index)
print(dict(stats))
(dest/'coverage.json').write_text(json.dumps(stats,indent=2))

