import subprocess,re,time,sys,os,xml.etree.ElementTree as ET
P='com.corejbh.pocketcore'; A=P+'.MainActivity'; D=f'/data/data/{P}/files/node/data'; L=f'{D}/debug.log'
def sh(*a,t=180):
    r=subprocess.run(['adb',*a],capture_output=True,text=True,timeout=t,errors='replace'); return (r.stdout+r.stderr).strip()
def dump():
    for _ in range(6):
        sh('shell','uiautomator','dump','/sdcard/u.xml'); x=sh('shell','cat','/sdcard/u.xml'); i=x.find('<?xml')
        try: return [n.attrib for n in ET.fromstring(x[i:]).iter('node')]
        except Exception: time.sleep(1)
    return []
def texts(): return [n['text'] or n['content-desc'] for n in dump() if n['text'] or n['content-desc']]
t0=time.time()
def say(*x): print(f'[{time.time()-t0:6.0f}s]',*x,flush=True)
n=[0]
def shot(name):
    n[0]+=1; os.makedirs('shots',exist_ok=True)
    open(f'shots/{n[0]:02d}-{name}.png','wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
def tap(pat,tries=8):
    for i in range(tries):
        for a in dump():
            if re.fullmatch(pat,a['text'] or a['content-desc'] or '',re.I):
                x1,y1,x2,y2=map(int,re.findall(r'\d+',a['bounds'])); sh('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2)); time.sleep(1); return True
        time.sleep(1)
    say('!! not found',pat,texts()[:30]); shot('missing'); return False
def pid(x): return sh('shell',f'pidof {x}')
core=lambda: pid('libbitcoind.so')
def tip():
    m=re.search(r'height=(\d+)',sh('shell',f'grep -a UpdateTip {L} | tail -1')); return int(m[1]) if m else 0
def size(): return int(sh('shell',f'stat -c %s {L}') or 0)
def bindat():
    m=re.findall(r'^(\d+):',sh('shell',f'grep -ab "Binding RPC on address 127.0.0.1" {L} | tail -1'),re.M); return int(m[-1]) if m else 0
def until(f,s,label):
    e=time.time()+s
    while time.time()<e:
        if f(): return True
        time.sleep(3)
    say('!! took too long:',label); return False
def stop(label,during=None):
    sh('logcat','-c'); h=tip(); s0=size(); b=bindat(); say(label,'STOP at tip',h,'log bytes after the bind line',s0-b,'core',core())
    tap('STOP'); t=time.time(); 
    if during: during()
    until(lambda:not core(),240,'core ends'); took=time.time()-t; time.sleep(4); shot(label+'-stopped')
    tail=sh('shell',f'tail -5 {L}'); clean='Shutdown done' in tail; h=tip()
    say(label,'last block in its log',h,'core gone after %.0fs'%took,'clean shutdown:',clean); print(tail[-700:]); print(sh('logcat','-d','-s','PocketCore:*')[-900:]); print([x for x in texts()[:12]])
    return h,clean
def start(label):
    mark=size(); sh('logcat','-c'); tap('START'); ok=until(lambda:core(),60,'core starts')
    until(lambda:re.search('height=',sh('shell',f'grep -a "Loaded best chain" {L} | tail -1')) and bindat(),60,'loads'); time.sleep(12)
    line=sh('shell',f'grep -a "Loaded best chain" {L} | tail -1'); m=re.search(r'height=(\d+)',line); h=int(m[1]) if m else 0
    say(label,'started, goes on from height',h); return h
res={}
def trial(name,apk):
    sh('uninstall',P); print(sh('install','-r',apk)); sh('shell','am','start','-W','-n',f'{P}/{A}'); time.sleep(6)
    for _ in range(3):
        if 'START' in texts(): break
        tap('Allow',2)
    tap('NODE',3); shot(name+'-first'); tap('START'); until(lambda:tip()>3000,400,'first blocks'); shot(name+'-running')
    h1,c1=stop(name+' short log'); 
    # an older node: its log is over 11 MB, so Core shortens it at the next start
    sh('shell',f'''u=$(stat -c %u {L}); yes "2026-12-01T00:00:00Z UpdateTip: new best=filler of a longer log tx=1 date=x progress=0.000001 cache=0.1MiB" | head -c 12000000 >> {L}; echo >> {L}; chown $u:$u {L}'''); say('log is now',size())
    g1=start(name); say('log after the start',size()); 
    until(lambda:size()-bindat()>1_400_000 and tip()>h1+3000,900,'the log grows'); shot(name+'-synced')
    h2,c2=stop(name+' long log'); g2=start(name+' again')
    res[name]=dict(short=(h1,c1,g1),long=(h2,c2,g2),repeated=h2-g2); say('RESULT',name,res[name])
    return h2
def io():
    m=re.search(r'write_bytes: (\d+)',sh('shell',f'cat /proc/{core()}/io')); return int(m[1])//1000000 if m else 0
def loaded():
    m=re.findall(r'height=(\d+)',sh('shell',f'grep -a "Loaded best chain" {L} | tail -1')); return int(m[-1]) if m else 0
def loads(): return sh('shell',f'grep -a "Loaded best chain" {L} | tail -1')
def log(): return sh('logcat','-d','-s','PocketCore:*')[-1500:]
def killed(name):
    # Android ends the app, and the daemon with it, 12 minutes into a sync
    sh('logcat','-c'); e=time.time()+690; k=0
    while time.time()<e:
        if k%4==0: say(name,'tip',tip(),'MB written by core',io(),sh('shell',f'grep -a UpdateTip {L} | tail -1 | grep -o "cache=.*"'))
        k+=1; time.sleep(15)
    print(log()); n0=loads(); h=tip(); a=pid(P); sh('shell',f'kill -9 {a}'); h=max(h,tip()); say(name,'the app was ended at block',h)
    sh('shell','am','start','-W','-n',f'{P}/{A}'); until(lambda:loads()!=n0 and 'height' in loads(),200,'loads again'); g=loaded(); res[name+' app ended']=(h,g,h-g); say('RESULT',name,res[name+' app ended'])
    res[name+' last stop']=stop(name+' last')
print(sh('root')); time.sleep(3); sh('wait-for-device'); time.sleep(8)
for k in ('window_animation_scale','transition_animation_scale','animator_duration_scale'): sh('shell','settings','put','global',k,'0')
sh('shell','svc wifi enable'); sh('shell','svc','power','stayon','true'); print(sh('shell','getenforce'))
name=sys.argv[1]
try:
    print(sh('install','-r',sys.argv[2])); u=sh('shell','stat','-c','%u',f'/data/data/{P}'); S=f'/data/data/{P}/shared_prefs'
    sh('shell',f"""mkdir -p {S}; echo '<?xml version="1.0" encoding="utf-8"?><map><int name="prune_mb" value="0" /><string name="sync_profile">FULL</string><boolean name="screen_privacy" value="false" /></map>' > {S}/pocketcore_settings.xml; chown -R {u}:{u} {S}; chmod 660 {S}/*; restorecon -R {S}""")
    sh('shell','am','start','-W','-n',f'{P}/{A}'); time.sleep(6)
    for _ in range(3):
        if 'START' in texts(): break
        tap('Allow',2)
    tap('NODE',3); tap('START'); until(lambda:core(),60,'core'); time.sleep(5); print(sh('shell',f'grep -E "prune|dbcache" /data/data/{P}/files/node/bitcoin.conf')); killed(name)
except Exception as e: import traceback; traceback.print_exc()
open('debug.log','w').write(sh('shell',f'tail -300 {L}')); print(sh('logcat','-d','-b','crash')[-3000:]); print('SUMMARY',res)
