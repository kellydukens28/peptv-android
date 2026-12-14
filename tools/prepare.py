#!/usr/bin/env python3
"""
PèpTV — prépare le build APK depuis l’admin.
1. Pran konfigirasyon app la (non, koulè, splash, ikòn, vèsyon...) sou serveur PèpTV.
2. Kreye resous Android yo (ikòn, splash, ikòn notifikasyon, tèks, koulè).
3. Prepare kle siyati a (keystore). Si pa gen youn, li kreye l epi li voye l sou sèvè a pou sove l.
Varyab anviwònman: ZC_SERVER, ZC_BUILD_TOKEN, ZC_BUILD_ID
"""
import base64, json, os, secrets, subprocess, sys
from xml.sax.saxutils import escape
import requests
import icons

SERVER = os.environ['ZC_SERVER'].rstrip('/')
TOKEN = os.environ['ZC_BUILD_TOKEN']
BUILD = os.environ.get('ZC_BUILD_ID', '0')
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')
H = {'X-Build-Token': TOKEN, 'User-Agent': 'Mozilla/5.0 (PepTVBuilder; GitHub Actions)', 'Accept': 'application/json, */*'}
API = SERVER + '/api/app/build.php'


def status(st, msg=''):
    try:
        requests.post(API, headers=H, data={'action': 'status', 'build': BUILD, 'status': st, 'message': msg[-1500:]}, timeout=30)
    except Exception as e:
        print('status error', e)


def download(url, dest):
    r = requests.get(url, headers=H, timeout=60)
    if r.status_code != 200:
        raise SystemExit('Pa ka telechaje imaj %s (HTTP %d)' % (url, r.status_code))
    with open(dest, 'wb') as f:
        f.write(r.content)
    return dest


def main():
    status('running', 'Preparasyon resous yo')
    r = requests.get(API, headers=H, params={'action': 'config', 'build': BUILD}, timeout=60)
    if r.status_code != 200:
        raise SystemExit('Sèvè a reponn HTTP %d pou %s: %s' % (r.status_code, API, r.text[:300]))
    try:
        data = r.json()
    except ValueError:
        raise SystemExit('Sèvè a pa voye JSON (pare-feu/ModSecurity ka bloke GitHub): ' + r.text[:300])
    if not data.get('success'):
        raise SystemExit('Konfigirasyon refize: ' + str(data))
    c = data['config']

    # Tèks ak koulè
    def s(k):
        return escape(str(c.get(k, ''))).replace("'", "\\'").replace('"', '\\"')
    xml = ['<?xml version="1.0" encoding="utf-8"?>', '<resources>']
    for k in ['app_name', 'base_url', 'start_path', 'splash_text', 'channel_name', 'realtime_text', 'offline_text', 'retry']:
        xml.append('    <string name="%s">%s</string>' % (k, s(k)))
    for k in ['splash_bg', 'splash_text', 'brand', 'notif_color']:
        key = 'splash_text_color' if k == 'splash_text' else k
        xml.append('    <color name="%s">%s</color>' % (k, c.get(key, '#0B1430')))
    xml.append('    <integer name="splash_ms">%d</integer>' % int(c.get('splash_ms', 1500)))
    xml.append('</resources>')
    with open(os.path.join(RES, 'values', 'config.xml'), 'w', encoding='utf-8') as f:
        f.write('\n'.join(xml) + '\n')

    with open(os.path.join(ROOT, 'app', 'build-info.properties'), 'w') as f:
        f.write('applicationId=%s\nversionCode=%d\nversionName=%s\n' % (c['package_id'], int(c['version_code']), c['version_name']))

    # Imaj yo
    tmp = os.path.join(ROOT, 'build-assets')
    os.makedirs(tmp, exist_ok=True)
    a = data.get('assets', {})
    icon = download(a['icon'], os.path.join(tmp, 'icon')) if a.get('icon') else None
    if icon:
        icons.launcher(icon, RES, bg=c.get('icon_bg', '#FFFFFF'))
    sp = download(a['splash'], os.path.join(tmp, 'splash')) if a.get('splash') else icon
    if sp:
        icons.splash(sp, RES)
    if a.get('notif'):
        icons.notification(download(a['notif'], os.path.join(tmp, 'notif')), RES)

    # Kle siyati
    ks = data.get('keystore') or {}
    ks_path = os.path.join(ROOT, 'release.keystore')
    if ks.get('b64'):
        with open(ks_path, 'wb') as f:
            f.write(base64.b64decode(ks['b64']))
        alias, sp_, kp = (ks.get('alias') or '').strip(), ks.get('store_pass') or '', ks.get('key_pass') or ''
        alias, sp_, kp = check_keystore(ks_path, alias, sp_, kp)
    else:
        alias, sp_ = 'peptv', secrets.token_urlsafe(18)
        kp = sp_
        dname = 'CN=%s, O=%s, C=HT' % (c.get('app_name', 'PepTV'), c.get('app_name', 'PepTV'))
        subprocess.check_call(['keytool', '-genkeypair', '-v', '-keystore', ks_path, '-alias', alias, '-keyalg', 'RSA', '-keysize', '2048',
                               '-validity', '10000', '-storepass', sp_, '-keypass', kp, '-dname', dname, '-storetype', 'PKCS12'])
        with open(ks_path, 'rb') as f:
            up = requests.post(API, headers=H, data={'action': 'keystore', 'build': BUILD, 'alias': alias, 'store_pass': sp_, 'key_pass': kp,
                                                      'b64': base64.b64encode(f.read()).decode()}, timeout=60)
        print('keystore saved on server:', up.status_code)
        if up.status_code != 200:
            raise SystemExit('Sèvè a pa sove kle siyati a (HTTP %d): %s' % (up.status_code, up.text[:200]))

    env = os.environ.get('GITHUB_ENV')
    lines = ['KS_PATH=' + ks_path, 'KS_PASS=' + sp_, 'KEY_ALIAS=' + alias, 'KEY_PASS=' + kp]
    if env:
        with open(env, 'a') as f:
            f.write('\n'.join(lines) + '\n')
    for secret in (sp_, kp):
        print('::add-mask::' + secret)
    status('running', 'Konpilasyon APK la (%s %s)' % (c['package_id'], c['version_name']))


def check_keystore(path, alias, sp_, kp):
    """Verifye kle siyati a: modpas, alias ki egziste vre, kalite (PKCS12/JKS)."""
    def ls(pw):
        return subprocess.run(['keytool', '-list', '-keystore', path, '-storepass', pw], capture_output=True, text=True)
    r = ls(sp_)
    if r.returncode != 0 and kp and kp != sp_:
        r2 = ls(kp)
        if r2.returncode == 0:
            print('Modpas keystore a se te modpas kle a; nou itilize l.')
            r, sp_ = r2, kp
    if r.returncode != 0:
        raise SystemExit('Preparasyon echwe: modpas kle siyati a (store password) pa bon oswa fichye keystore la domaje. '
                         'Ale nan Admin > Application mobile > Signature pou verifye modpas la oswa efase kle a pou nou kreye yon lòt.')
    out = r.stdout
    aliases = []
    for line in out.splitlines():
        if 'PrivateKeyEntry' in line or 'keyEntry' in line:
            aliases.append(line.split(',')[0].strip())
    if not aliases:
        raise SystemExit('Preparasyon echwe: keystore la pa gen okenn kle prive ladan l.')
    found = next((a for a in aliases if a == alias), None) or next((a for a in aliases if a.lower() == alias.lower()), None)
    if not found:
        print('Alias "%s" pa nan keystore la. Alias ki ladan l: %s. Nou itilize "%s".' % (alias, ', '.join(aliases), aliases[0]))
        found = aliases[0]
    def key_ok(pw):
        t = subprocess.run(['keytool', '-certreq', '-alias', found, '-keystore', path, '-storepass', sp_, '-keypass', pw,
                            '-file', os.devnull], capture_output=True, text=True)
        return t.returncode == 0
    if 'PKCS12' in out.upper() and key_ok(sp_):
        kp = sp_   # PKCS12: modpas kle a menm ak modpas keystore la
    elif not kp or not key_ok(kp):
        if key_ok(sp_):
            kp = sp_
        else:
            raise SystemExit('Preparasyon echwe: modpas kle a (key password) pa bon pou alias "%s".' % found)
    return found, sp_, kp


if __name__ == '__main__':
    try:
        main()
    except SystemExit as e:
        status('failed', 'Preparasyon echwe: %s' % e)
        raise
    except Exception as e:
        status('failed', 'Preparasyon echwe: %s' % e)
        raise
