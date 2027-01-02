import subprocess as s,re,time,json,urllib.request,os,glob
P='org.jellyfin.androidtv.audiosync'
def sh(c,t=60):
    try: return s.run(c,shell=True,capture_output=True,text=True,timeout=t,errors='replace').stdout
    except s.TimeoutExpired: return ''
def adb(c,t=60): return sh("adb shell '"+c+"'",t)
def key(*ks,gap=.7):
    for k in ks: adb(f'input keyevent {k}'); time.sleep(gap)
def dump():
    for _ in range(4):
        adb('uiautomator dump /sdcard/u.xml'); x=adb('cat /sdcard/u.xml')
        if '<node' in x: return x
        time.sleep(1)
    return ''
def nodes(): return [dict(re.findall(r'([\w-]+)="([^"]*)"',n)) for n in re.findall(r'<node [^>]*>',dump())]
def show(tag):
    print('UI',tag,[(n.get('text') or n.get('content-desc') or n.get('resource-id','').split('/')[-1])+('*' if n.get('focused')=='true' else '') for n in nodes() if n.get('text') or n.get('content-desc') or n.get('focused')=='true'][:45])
def tap(rx,tries=10):
    for _ in range(tries):
        for n in nodes():
            if any(re.search(rx,n.get(a,'')) for a in('resource-id','text','content-desc')):
                a=list(map(int,re.findall(r'\d+',n['bounds']))); adb(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); time.sleep(1.5); return True
        time.sleep(1.5)
    print('NOT FOUND',rx); show('missing'); return False
def pid(): return adb('pidof '+P).strip()
mapping=glob.glob('app/build/outputs/mapping/audioSync/mapping.txt')
RT=sh('ls $ANDROID_HOME/cmdline-tools/*/bin/retrace | tail -1').strip()
def crashed(tag):
    log=sh('adb logcat -d -b crash,main',60)
    i=log.find('FATAL EXCEPTION')
    if i<0: return False
    txt='\n'.join(re.sub(r'^.*?E AndroidRuntime: ?','',l) for l in log[i:].splitlines() if 'AndroidRuntime' in l or l.startswith('FATAL'))[:9000]
    open('/tmp/t','w').write(txt)
    out=sh(f'{RT} {mapping[0]} /tmp/t',120) if RT and mapping else ''
    print('#### CRASH at',tag,'\n'+(out or txt)[:7000]); return True
def clear(): sh('adb logcat -b all -c')
apk=glob.glob('app/build/outputs/apk/audioSync/*.apk')[0]
print(sh('adb install -r '+apk,300)); tok=open('/tmp/tok').read().strip()
def api(p): return json.load(urllib.request.urlopen(urllib.request.Request('http://localhost:8096'+p,headers={'Authorization':f'MediaBrowser Token="{tok}"'})))
films=api('/Items?recursive=true&includeItemTypes=Movie&fields=People,Chapters')['Items']
print([(f['Name'],len(f.get('People',[])),len(f.get('Chapters',[]))) for f in films])
clear(); adb(f'monkey -p {P} -c android.intent.category.LEANBACK_LAUNCHER 1'); time.sleep(12)
tap('enter_server_address'); tap('id/address$'); adb('input text http://10.0.2.2:8096'); key(66); time.sleep(8)
show('after connect')
tap('add_user_button'); 
if not tap('id/username$',3): tap('use_credentials'); tap('id/username$')
adb('input text test'); key(61); adb('input text test'); key(66); time.sleep(2)
if any('id/password' in n.get('resource-id','') for n in nodes()): tap('id/confirm')
time.sleep(12); show('home'); crashed('login')
def home():
    clear(); adb(f'am force-stop {P}'); adb(f'monkey -p {P} -c android.intent.category.LEANBACK_LAUNCHER 1'); time.sleep(16)
for idx in range(5):
    home(); key(20,gap=1.5)
    for _ in range(idx): key(22)
    if idx==0: show('home discover row')
    key(23); time.sleep(2 if idx%2 else 7); show('starr details %d'%idx)
    hit=False
    for n,k in enumerate([20,20,22,22,21,20,19,19]):
        key(k,gap=1.2)
        if crashed(f'starr film {idx} key#{n} {k}'): hit=True; break
    print('RESULT starr',idx,'CRASH' if hit else 'ok')
    if not hit: show('starr after')
for f in films:
    clear(); adb(f'am force-stop {P}'); u=f['Id']; u='-'.join([u[:8],u[8:12],u[12:16],u[16:20],u[20:]])
    adb(f'am start -n {P}/org.jellyfin.androidtv.ui.startup.StartupActivity --es ItemId {u}'); time.sleep(11)
    if f is films[0]: show('details')
    hit=False
    for n,k in enumerate([20,20,20,20,22,22,19,19]):
        key(k,gap=1)
        if crashed(f"{f['Name']} key#{n} {k}"): hit=True; break
    print('RESULT',f['Name'],'CRASH' if hit else 'ok'); 
    if not hit and f is films[0]: show('after keys')
clear(); adb(f'am force-stop {P}'); adb(f'monkey -p {P} -c android.intent.category.LEANBACK_LAUNCHER 1'); time.sleep(14)
tap('^Search$'); time.sleep(3); show('search'); tap('EditText|search',2)
adb('input text the'); key(66); time.sleep(5); show('results')
for n,k in enumerate([20,22,22,21,21,21,21]):
    key(k,gap=1.5)
    if crashed(f'search key#{n} {k}'): break
    show(f'search key#{n} {k}')
key(4,4); show('end')
