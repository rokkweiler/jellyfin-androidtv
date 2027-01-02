
import json,time
from http.server import *
from urllib.parse import *
names=["Alpha","Beta","Gamma","Delta","Epsilon","Zeta"]
# film variety: cast in the list / none, no poster, slow people lookup, empty people, missing photos
def poster(i):
  try: l=json.load(open("/tmp/posters.json")); return l[i%len(l)] if i%9!=8 else None
  except Exception: return None
def dl(i):
  f=film(i); return dict(hash="%040x"%i,group="%040x"%i,title=f["title"],name="Some.File.Name.2011.1080p.x264-GRP",film=f,progress=(i*13%100)/100,speed=3400000*(i%3),size=8700000000+i*10**9,left=3200000000,status=["downloading","stopped","queued"][i%3],paused=i%3==1,quality="1080p")
def film(i): return dict(id=27205 if i==1 else 100+i,title=names[i%6]+" film",date="2011-05-0%d"%(1+i%6),overview="Some words about it. "*(30 if i%2 else 3),runtime=100+i,prediction=4.1,vote=7.5,
  poster=poster(i),genres=["Drama"],cast=[] if i%2 else [{"name":"Actor %d"%k} for k in range(8)],inLibrary=i==1,recommendationOffer="o%d"%i)
class H(BaseHTTPRequestHandler):
  protocol_version="HTTP/1.1"
  def do_GET(s):
    u=urlparse(s.path); p=u.path.replace("/api/jellyfin/v1",""); q=parse_qs(u.query)
    if p=="/discover" or p=="/search": r=dict(films=[film(i) for i in range(20)],total=20,page=0,pageSize=20,libraryAvailable=True,genre=28)
    elif p.endswith("/people"):
      i=int(p.split("/")[2])%100; time.sleep(3 if i%2 else .2)
      r=dict(cast=[] if i==4 else [dict(name="Actor %d"%k,character=None if k%3==0 else "Role %d"%k,photo=None if k%2 else "/p%d.jpg"%k) for k in range(20)],
             crew=[] if i==3 else [dict(name="Crew %d"%k,jobs=["Director"],photo=None) for k in range(12)])
    elif p=="/queue": r=dict(items=[dl(i) for i in range(11)],speed=9300000,free=812*10**9,count=11,controls=True,deletion=True)
    elif p=="/ratings": ids=q.get("ids",[""])[0].split(","); r=dict(ratings={k:4.1 for k in ids},personal={k:4.5 for k in ids})
    else: r=dict(service="Starr",version=1,tmdb_id=int(p.split("/")[2]) if p.startswith("/movies/") else 0)
    b=json.dumps(r).encode(); s.send_response(200); s.send_header("Content-Length",str(len(b))); s.end_headers(); s.wfile.write(b)
ThreadingHTTPServer(("",8787),H).serve_forever()
