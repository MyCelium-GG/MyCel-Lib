#!/usr/bin/env python3
"""Launches one Christmas Pack combination in a real client and opens a world."""
import json,os,shutil,signal,subprocess,sys,time,urllib.parse,urllib.request,zipfile,glob
loader,mc=sys.argv[1],sys.argv[2]
key=f"{loader}/{mc}"; here=os.path.dirname(os.path.abspath(__file__))
main=os.path.abspath("run"); game=main; mods=game+"/mods"; os.makedirs(mods,exist_ok=True)
UA={"User-Agent":"mycelium-pack-test"}
def dl(u,p):
    for a in range(5):
        try:
            with urllib.request.urlopen(urllib.request.Request(u,headers=UA),timeout=180) as r, open(p,"wb") as o: shutil.copyfileobj(r,o)
            return
        except Exception as e:
            print("retry",u,e); time.sleep(5*(a+1))
    sys.exit("download failed: "+u)
for f in json.load(open(here+"/files.json"))[key]:
    if os.environ.get("SKIP") and f["name"].lower().startswith(os.environ["SKIP"]): continue
    fid=str(f["id"]); dl(f"https://edge.forgecdn.net/files/{int(fid)//1000}/{int(fid)%1000}/{urllib.parse.quote(f['name'])}",f"{mods}/{f['name']}")
print(len(os.listdir(mods)),"mods")
z=zipfile.ZipFile(f"{here}/Christmas-Pack-1.6.0-{mc}-{loader}.zip"); man=json.load(z.open("manifest.json"))
for n in z.namelist():
    if n.startswith("overrides/") and not n.endswith("/"):
        p=game+"/"+n[len("overrides/"):]; os.makedirs(os.path.dirname(p),exist_ok=True); open(p,"wb").write(z.read(n))
lid=man["minecraft"]["modLoaders"][0]["id"].split("-",1)[1]
spec={"NeoForge":f"neoforge::{lid}","Fabric":f"fabric:{mc}:{lid}","Forge":f"forge::{mc}-{lid}"}[loader]
# a vanilla world so the client has something to join
idx=json.load(urllib.request.urlopen(urllib.request.Request("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json",headers=UA)))
url=[v["url"] for v in idx["versions"] if v["id"]==mc][0]
sv=json.load(urllib.request.urlopen(urllib.request.Request(url,headers=UA)))["downloads"]["server"]["url"]
os.makedirs("srv",exist_ok=True); dl(sv,"srv/server.jar"); open("srv/eula.txt","w").write("eula=true\n")
open("srv/server.properties","w").write("online-mode=false\nlevel-name=smoke\n")
s=subprocess.Popen(["java","-Xmx2G","-jar","server.jar","nogui"],cwd="srv",stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
for line in s.stdout:
    if "Done (" in line: s.stdin.write("stop\n"); s.stdin.flush(); break
s.wait(120)
os.makedirs(game+"/saves",exist_ok=True); shutil.copytree("srv/smoke",game+"/saves/smoke")
open(game+"/options.txt","w").write("onboardAccessibility:false\npauseOnLostFocus:false\nnarrator:0\nskipMultiplayerWarning:true\ntutorialStep:none\n")
log=open("client.log","w")
cmd=["portablemc","--main-dir",main,"start",spec,"-u","PackTest","--join-world","smoke","--jvm-arg=-Xmx6G"]
print(" ".join(cmd),flush=True)
g=subprocess.Popen(cmd,stdout=log,stderr=subprocess.STDOUT,start_new_session=True)
start=time.time(); result=None; joined=None; latest=game+"/logs/latest.log"
def text(p):
    try: return open(p,errors="replace").read()
    except OSError: return ""
while time.time()-start<1100:
    time.sleep(5)
    t=text(latest)
    if glob.glob(game+"/crash-reports/*"): result="FAIL: crash report"; break
    if g.poll() is not None: result=f"FAIL: game exited with {g.returncode}"; break
    if joined is None and any(x in t for x in ("logged in with entity id","joined the game","Started serving on")):
        joined=time.time(); print("joined after",int(joined-start),"s",flush=True)
    if joined and time.time()-joined>60:
        subprocess.run("import -window root shot.png",shell=True)
        result="PASS"; break
if result is None:
    subprocess.run("import -window root shot.png",shell=True)
    result="FAIL: no world within the time limit"
try: os.killpg(g.pid,signal.SIGKILL)
except OSError: pass
t=text(latest)
print("RESULT",key,result)
print("title screen reached:", any(x in t for x in ("Created:","Sound engine started")))
print("seasons config:",text(game+"/config/sereneseasons/seasons.toml").split("starting_sub_season")[-1][:12].strip() if os.path.exists(game+"/config/sereneseasons/seasons.toml") else "absent")
print("--- errors"); print("\n".join([l[:220] for l in t.splitlines() if "ERROR" in l or "Exception" in l][-25:]))
for p in glob.glob(game+"/crash-reports/*"): print("--- crash",p); print(text(p)[:5000])
if not result=="PASS":
    print("--- launcher tail"); print(text("client.log")[-3000:])
    sys.exit(1)
