set -euo pipefail
sudo apt-get -qq install -y ffmpeg >/dev/null 2>&1 || true
M=$RUNNER_TEMP/media; mkdir -p $M
printf ';FFMETADATA1\n[CHAPTER]\nTIMEBASE=1/1\nSTART=0\nEND=30\ntitle=One\n[CHAPTER]\nTIMEBASE=1/1\nSTART=30\nEND=60\ntitle=Two\n' > /tmp/ch.txt
ffmpeg -loglevel error -y -f lavfi -i testsrc=s=320x180:r=5:d=60 -pix_fmt yuv420p /tmp/a.mp4
ffmpeg -loglevel error -y -i /tmp/a.mp4 -i /tmp/ch.txt -map_metadata 1 -codec copy /tmp/b.mp4
i=0
while read -r n; do i=$((i+1)); mkdir -p "$M/$n"; if [ $((i%2)) = 0 ]; then cp /tmp/b.mp4 "$M/$n/$n.mp4"; else cp /tmp/a.mp4 "$M/$n/$n.mp4"; fi; done <<'L'
Inception (2010)
The Matrix (1999)
Alien (1979)
Heat (1995)
Paddington 2 (2017)
My Octopus Teacher (2020)
12 Angry Men (1957)
Koyaanisqatsi (1982)
The Godfather (1972)
Toy Story (1995)
The Fall (2006)
Free Solo (2018)
Senna (2010)
Shrek (2001)
Zzz Unknown Home Video (2020)
L
mkdir -p "$M/Heat (1995)/behind the scenes"; cp /tmp/a.mp4 "$M/Heat (1995)/behind the scenes/Making of.mp4"
docker run -d --name jf -p 8096:8096 -v $M:/media jellyfin/jellyfin:latest
for k in $(seq 60); do curl -fs localhost:8096/Startup/Configuration >/dev/null 2>&1 && break; sleep 2; done
H='Content-Type: application/json'; U=http://localhost:8096
curl -fsS -XPOST $U/Startup/Configuration -H "$H" -d '{"UICulture":"en-GB","MetadataCountryCode":"GB","PreferredMetadataLanguage":"en"}'
curl -fsS $U/Startup/User; curl -fsS -XPOST $U/Startup/User -H "$H" -d '{"Name":"test","Password":"test"}'
curl -fsS -XPOST $U/Startup/Complete
TOK=$(curl -fsS -XPOST $U/Users/AuthenticateByName -H "$H" -H 'Authorization: MediaBrowser Client="ci", Device="ci", DeviceId="ci", Version="1"' -d '{"Username":"test","Pw":"test"}' | jq -r .AccessToken)
echo "$TOK" > /tmp/tok
curl -fsS -XPOST "$U/Library/VirtualFolders?name=Movies&collectionType=movies&refreshLibrary=true" -H "$H" -H "Authorization: MediaBrowser Token=\"$TOK\"" -d '{"LibraryOptions":{"EnableChapterImageExtraction":false,"PathInfos":[{"Path":"/media"}]}}'
