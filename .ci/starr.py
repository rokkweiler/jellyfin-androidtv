
import json,time
from http.server import *
from urllib.parse import *
names=["Alpha","Beta","Gamma","Delta","Epsilon","Zeta"]
# film variety: cast in the list / none, no poster, slow people lookup, empty people, missing photos
def film(i): return dict(id=100+i,title=names[i%6]+" film",date="2011-05-0%d"%(1+i%6),overview="Some words about it. "*(30 if i%2 else 3),runtime=100+i,prediction=4.1,vote=7.5,
  poster="/abc%d.jpg"%i if i%3 else None,genres=["Drama"],cast=[] if i%2 else [{"name":"Actor %d"%k} for k in range(8)],inLibrary=False,recommendationOffer="o%d"%i)
class H(BaseHTTPRequestHandler):
  protocol_version="HTTP/1.1"
  def do_GET(s):
    u=urlparse(s.path); p=u.path.replace("/api/jellyfin/v1",""); q=parse_qs(u.query)
    if p=="/discover" or p=="/search": r=dict(films=[film(i) for i in range(20)],total=20,page=0,pageSize=20,libraryAvailable=True,genre=28)
    elif p.endswith("/people"):
      i=int(p.split("/")[2])-100; time.sleep(3 if i%2 else .2)
      r=dict(cast=[] if i==4 else [dict(name="Actor %d"%k,character=None if k%3==0 else "Role %d"%k,photo=None if k%2 else "/p%d.jpg"%k) for k in range(20)],
             crew=[] if i==3 else [dict(name="Crew %d"%k,jobs=["Director"],photo=None) for k in range(12)])
    elif p=="/ratings": r=dict(ratings={},personal={})
    else: r=dict(service="Starr",version=1,tmdb_id=int(p.split("/")[2]) if p.startswith("/movies/") else 0)
    b=json.dumps(r).encode(); s.send_response(200); s.send_header("Content-Length",str(len(b))); s.end_headers(); s.wfile.write(b)
ThreadingHTTPServer(("",8787),H).serve_forever()
