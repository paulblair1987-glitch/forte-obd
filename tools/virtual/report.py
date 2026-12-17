import csv, sys, json, statistics
from pathlib import Path
p=Path(sys.argv[1])
def read(name):
    with (p/name).open() as f:return list(csv.DictReader(f))
old,new=map(read,['timing-baseline.csv','timing-candidate.csv'])
s=json.loads((p/'coverage.json').read_text())
assert len(old)==len(new)>0
lines=['# GT Performance • offline vehicle replay', '',
       f"{s['phone drives']} phone sessions, {s['phone with samples']} with telemetry, {s['moving phone drives']} with positive speed, {s['open journals']} incomplete.",
       f"{s['radio files']} radio diagnostics, {s['performance files']} performance segments, {s['xtool files']} XTOOL captures and {s['ndash polls']} nDash polls. Files can describe the same drive.",
       '', '## Scheduling under recorded link delays','',
       f"{len(new)//6} delay histories × 3 profiles × 2 DCT settings = {len(new)} paired trials. Medians across trials, baseline → candidate. Rates in Hz. RPM p95 is the median of each trial’s 95th percentile gap in milliseconds.",
       '', '| Profile | DCT | RPM | Measured lambda | Target lambda | Ignition timing | TCM | RPM p95 |','|---|---|---|---|---|---|---|---|']
with (p/'tradeoffs.csv').open('w',newline='') as file:
    out=csv.writer(file);out.writerow(['trace','profile','dct','metric','baseline','candidate'])
    for a,b in zip(old,new):
        assert all(a[k]==b[k] for k in ['trace','delays','profile','dct'])
        for key in ['rpm','speed','map','timing','measured']+(['target','rail'] if b['profile']!='Performance' else [])+(['tcm'] if b['dct']=='true' else []):
            if float(b[key])<=0:raise ValueError('starved '+key+' '+str(b))
        for key in ['rpm','map','speed','measured','target','rail','timing','tcm','p95','max']:
            x,y=float(a[key]),float(b[key])
            if (y>1.2*x if key in ['p95','max'] else y<.9*x):out.writerow([a['trace'],a['profile'],a['dct'],key,x,y])
for k in range(6):
    row=[new[k]['profile'],new[k]['dct']]
    for key in ['rpm','measured','target','timing','tcm','p95']:
        vs=[statistics.median(float(x[key]) for x in data[k::6]) for data in [old,new]]
        row.append(' → '.join(f'{v:.2f}' for v in vs) if max(vs) else '—')
    lines.append('| '+' | '.join(row)+' |')
lines+=['','Each trial uses successful synthetic responses, simulated idle and a fixed DCT timing fixture. After 12 s of warmup the scheduler runs for 120 simulated seconds. Each pair uses the same ordered engine delays, repeated as necessary. Long stalls are retained as stress inputs even if a real adapter would time out.','',
        'tradeoffs.csv flags rates down over 10% or gaps up over 20%. Check ignition timing in Fueling and the slowest traces before drawing conclusions from the medians.',
        '', '## Replay findings', '', *['- '+x for x in (p/'replay.txt').read_text().splitlines()], '',
        'Saved phone values provide regression references. Checks include missing values, expiry, boost, AFR conversion, gear and shaft readings and journal exports. Virtual relay delivery uses 40 ms round trips, one frame per sample. Startup uses the first complete TCM block at simulated idle with zero speed and repeats mismatches.',
        '', 'Radio and performance samples exercise the cache separately. XTOOL uses selected in-window RPM and mph plus validated gear and shaft fixtures in portable.txt. nDash exercises factory bounds only. Motion rows are preserved in journal exports. OS logs, vendor trace binaries and unrelated calibration files are outside this replay. Bluetooth, real sensors, UI latency, storage permissions and physical gear confirmation require hardware.']
(p/'RESULTS.md').write_text('\n'.join(lines)+'\n',encoding='utf8')
print('PASS',len(new),'paired cases and no required channel starvation. Inspect tradeoffs.csv.')

