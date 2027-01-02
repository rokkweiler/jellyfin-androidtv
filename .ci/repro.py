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
home(); shot('home'); run('home row',[22,22]); shot('home highlighted'); run('home down',[20,22,22]); shot('home discover')
tap('^Films$'); time.sleep(6); print('FILMS',foc()); run('films',[22,22,20],1); shot('films'); b=foc()
run('films open back',[23]); time.sleep(4); key(4); time.sleep(4); print('RETURN films',b,foc())
run('films up',[19,19,19]); print('UP',foc()); run('films down',[20]); print('DOWN',foc()); run('films edge',[21]*5); print('EDGE',foc())
key(4); print('BACK',foc())
tap('^Discover$'); time.sleep(6); print('DISC',foc()); run('disc',[22,22,22,20,22],1); shot('discover'); b=foc()
run('disc open',[23]); time.sleep(4); shot('film page'); run('film down',[20,20,19]); key(4); time.sleep(4); print('RETURN disc',b,foc()); shot('discover returned')
adb('input keyevent --longpress 22 22 22 22 22 22 22 22'); time.sleep(2); run('disc fast',[22]*8,.05); shot('discover end')
key(4,gap=1); print('BACK',foc()); tap('Best match'); time.sleep(1); shot('modes'); run('mode',[20,23]); time.sleep(4); print('MODE',foc())
tap('^Downloads$'); time.sleep(6); print('DL',foc()); shot('downloads'); run('dl buttons',[22,22],1.2); shot('downloads bin'); run('dl next',[22,20],1.2); print('DLNEXT',foc()); shot('downloads next')
run('dl open',[23]); time.sleep(4); show('dl info'); key(4); time.sleep(4); print('RETURN dl',foc())
key(4); tap('^Search$'); time.sleep(3); print('SEARCH',foc()); adb('input text the'); key(66); time.sleep(5); run('search',[20,22,21]); shot('search')
run('search open',[23]); time.sleep(4); run('search film',[20,20]); shot('film cast'); key(4); time.sleep(4); print('RETURN search',foc())
