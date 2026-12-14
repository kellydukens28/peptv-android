#!/usr/bin/env python3
"""Voye APK siyen an sou serveur PèpTV (oswa make build la echwe)."""
import glob, os, sys
import requests

SERVER = os.environ['ZC_SERVER'].rstrip('/')
H = {'X-Build-Token': os.environ.get('ZC_BUILD_TOKEN', ''), 'User-Agent': 'Mozilla/5.0 (PepTVBuilder; GitHub Actions)'}
BUILD = os.environ.get('ZC_BUILD_ID', '0')
API = SERVER + '/api/app/build.php'

def summary():
    """Rale liy erè ki enpòtan yo nan jounal yo (prepare, gradle, upload)."""
    out = []
    for name in ('prep.log', 'build.log', 'upload.log'):
        if not os.path.exists(name):
            continue
        lines = open(name, encoding='utf-8', errors='replace').read().splitlines()
        keep = []
        for i, l in enumerate(lines):
            t = l.strip()
            if (': error:' in t or t.startswith('e: ') or 'ERROR:' in t or 'Traceback' in t or t.startswith('SystemExit')
                    or 'Preparasyon echwe' in t or 'Sèvè a' in t or 'HTTP ' in t and 'error' in t.lower()):
                keep.append(t)
            if t.startswith('* What went wrong'):
                keep.extend(x.strip() for x in lines[i + 1:i + 8] if x.strip() and not x.startswith('* Try'))
        if not keep and lines:
            keep = [x.strip() for x in lines[-6:] if x.strip()]
        if keep:
            out.append('[%s] ' % name + ' | '.join(dict.fromkeys(keep))[:900])
    names = {'mask': 'Kache token', 'checkout': 'Telechaje kòd la', 'java': 'Enstale Java 17', 'python': 'Enstale Python',
             'sdkcheck': 'Tcheke Android SDK', 'sdk': 'Enstale Android SDK', 'gradle': 'Enstale Gradle 8.7',
             'prepare': 'Prepare resous (koneksyon ak sèvè a)', 'build': 'Konpile APK', 'upload': 'Voye APK sou sèvè a'}
    try:
        import json
        steps = json.loads(os.environ.get('ZC_STEPS', '{}') or '{}')
        bad = [k for k, v in steps.items() if (v or {}).get('outcome') == 'failure']
        if bad:
            out.insert(0, 'Etap ki echwe: ' + ', '.join(names.get(k, k) for k in bad))
    except Exception:
        pass
    if os.path.exists('pip.log') and not os.path.exists('prep.log'):
        out.append('[pip] ' + open('pip.log', errors='replace').read()[-600:])
    return '\n'.join(out) or 'Build la echwe nan yon etap enstalasyon GitHub (pa nan code PèpTV).'


if len(sys.argv) > 1 and sys.argv[1] == 'fail':
    msg = summary()
    for line in msg.splitlines():
        print('::error title=PepTV build::' + line.replace('%', '%25').replace('\r', '').replace('\n', ' '))
    try:
        requests.post(API, headers=H, data={'action': 'status', 'build': BUILD, 'status': 'failed', 'message': msg[-1500:]}, timeout=30)
    except Exception as e:
        print('status error', e)
    sys.exit(0)

apks = glob.glob('app/build/outputs/apk/**/*.apk', recursive=True) or glob.glob('**/build/outputs/**/*.apk', recursive=True)
apks = [a for a in apks if 'unsigned' not in a] or apks
if not apks:
    msg = 'Pa jwenn APK la apre build la (konpilasyon an pa fini).\n' + summary()
    for line in msg.splitlines():
        print('::error title=PepTV build::' + line.replace('%', '%25').replace('\r', ''))
    requests.post(API, headers=H, data={'action': 'status', 'build': BUILD, 'status': 'failed', 'message': msg[-1500:]}, timeout=30)
    sys.exit(1)
apk = sorted(apks, key=lambda a: ('release' not in a, a))[0]
CHUNK = 900 * 1024   # moso piti: pa depann de upload_max_filesize sèvè a


def send(path, kind):
    """Voye yon fichye an moso. Retounen (ok, mesaj)."""
    size = os.path.getsize(path)
    print('Voye', kind, path, size, 'bytes')
    upload_id = ''
    last = ''
    with open(path, 'rb') as f:
        i = 0
        while True:
            part = f.read(CHUNK)
            if not part:
                break
            ok = False
            for attempt in range(4):
                try:
                    r = requests.post(API, headers=H, data={'action': 'chunk', 'kind': kind, 'build': BUILD, 'index': str(i), 'upload': upload_id},
                                      files={'part': ('part.bin', part, 'application/octet-stream')}, timeout=120)
                    last = r.text[:300]
                    if r.status_code == 200 and r.json().get('success'):
                        upload_id = r.json().get('upload', upload_id)
                        ok = True
                        break
                    print('chunk', kind, i, r.status_code, last)
                except Exception as e:
                    last = str(e)
                    print('chunk', kind, i, 'error', e)
            if not ok:
                return False, 'Sèvè a refize %s la (moso %d): %s' % (kind.upper(), i, last)
            i += 1
    r = requests.post(API, headers=H, data={'action': 'finish', 'kind': kind, 'build': BUILD, 'upload': upload_id, 'parts': str(i), 'size': str(size),
                      'run_url': os.environ.get('RUN_URL', '')}, timeout=120)
    print(kind, 'finish', r.status_code, r.text[:300])
    try:
        if r.status_code == 200 and r.json().get('success'):
            return True, ''
    except Exception:
        pass
    return False, 'Sèvè a refize %s la: %s' % (kind.upper(), r.text[:300])


# 1. AAB (Google Play) ak mapping.txt (R8) — si yo echwe, APK la toujou voye
aabs = glob.glob('app/build/outputs/bundle/**/*.aab', recursive=True)
if aabs:
    ok, m = send(sorted(aabs, key=lambda a: ('release' not in a, a))[0], 'aab')
    if not ok:
        print('::warning title=PepTV build::' + m)
maps = glob.glob('app/build/outputs/mapping/**/mapping.txt', recursive=True)
if maps:
    ok, m = send(maps[0], 'map')
    if not ok:
        print('::warning title=PepTV build::' + m)
# 2. APK la (li fèmen build la nan admin)
ok, m = send(apk, 'apk')
if not ok:
    requests.post(API, headers=H, data={'action': 'status', 'build': BUILD, 'status': 'failed', 'message': m}, timeout=30)
    sys.exit(1)
