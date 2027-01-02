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
for _ in range(40):
    films=api('/Items?recursive=true&includeItemTypes=Movie')['Items']
    if len(films)>=15 and len(api(f"/Items/{films[0]['Id']}/RemoteImages?type=Primary&limit=3")['Images']): break
    time.sleep(6)
time.sleep(20)
films=api('/Items?recursive=true&includeItemTypes=Movie&fields=People,Chapters')['Items']
print([(f['Name'],len(f.get('People',[])),len(f.get('Chapters',[]))) for f in films])
paths=[]
for f in films:
    try: paths+=[x['Url'].rsplit('/',1)[1] for x in api(f"/Items/{f['Id']}/RemoteImages?type=Primary&limit=3")['Images'] if 'tmdb' in x['Url']]
    except Exception as e: print(e)
json.dump([ '/'+x for x in paths],open('/tmp/posters.json','w')); print('posters',len(paths))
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
import base64
def foc(): return [(n.get('resource-id','').split('/')[-1],n.get('class','').split('.')[-1],n.get('text'),n['bounds']) for n in nodes() if n.get('focused')=='true']
def shot(name):
    sh('adb exec-out screencap -p > /tmp/s.png'); sh('ffmpeg -loglevel error -y -i /tmp/s.png -vf scale=1280:-1 -q:v 5 /tmp/s.jpg')
    b=base64.b64encode(open('/tmp/s.jpg','rb').read()).decode(); print('@@SHOT',name)
    for i in range(0,len(b),4000): print('@@',b[i:i+4000])
def run(tag,keys,gap=.8):
    for n,k in enumerate(keys):
        key(k,gap=gap)
        if crashed(f'{tag} key#{n} {k}'): print('RESULT',tag,'CRASH'); shot(tag+' crash'); home(); return
    print('RESULT',tag,'ok',foc())
sh(f'adb shell pm grant {P} android.permission.RECORD_AUDIO')
def dbg(): print(chr(10).join('DBG '+l.split('PGDBG')[1][:900] for l in sh('adb logcat -d -s PGDBG').splitlines() if 'PGDBG' in l))
def tab(n):
    key(4); 
    for _ in range(6): key(21,gap=.3)
    for _ in range(n): key(22,gap=.3)
    key(23); time.sleep(5)
adb('settings put global animator_duration_scale 1'); adb('settings put global transition_animation_scale 1')
home(); tap('^Films$'); time.sleep(6); key(22); key(22); time.sleep(1); shot('1 films'); adb('input keyevent --longpress 22 22'); shot('2 border')
key(23); time.sleep(5); print('FILM',foc()); shot('3 film page'); run('down',[20,20]); shot('4 cast'); run('up',[19,19,19,19]); print('UPTABS',foc()); shot('5 up in tabs')
key(4); time.sleep(3); print('BACK1',foc()); shot('6 back')
tap('^Discover$'); time.sleep(5); run('disc',[22,20,23]); time.sleep(6); print('LIB via discover',foc()); shot('7 discover in library'); key(4); time.sleep(3); print('BACK2',foc())
run('disc2',[22,23]); time.sleep(5); print('DISCFILM',foc()); shot('8 discover film'); run('dd',[20,19]); key(4); time.sleep(3)
tap('^Downloads$'); time.sleep(5); run('dl',[20,22]); time.sleep(1); shot('9 downloads')
