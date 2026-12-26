"""설정(server.json)을 쓰는 순간에 도는 서버가 읽어도 기본값으로 바뀌거나 사용자가 사라지지 않는지 (1.3.1 까지 있던 문제).
  python tests/settings_race.py <SyncPier 폴더> <작업 폴더> <첫 포트>   — 127.0.0.1 에서만, 포터블 데이터"""
import os,sys,subprocess,shutil,time,threading
src,work,base=sys.argv[1],os.path.abspath(sys.argv[2]),int(sys.argv[3]); E=dict(os.environ,SNCNOW_BIND='127.0.0.1',SNCNOW_PASSWORD='',CLIENTNOW_PASSWORD='')
d=work+'/ch'; shutil.rmtree(d,True); shutil.copytree(src,d,ignore=shutil.ignore_patterns('data')); open(d+'/portable.txt','w').close(); x=d+'/SyncPier.exe'
def run(*a): return subprocess.run([x,*a],capture_output=True,env=E,timeout=60).returncode
run('server','user','add','tester','--password','test-pass-1','--path',work,'--write')
for k,v in {'sftp-port':base,'ftp-port':base+1,'dav-port':base+2,'now-port':base+3,'discovery':'off'}.items(): run('server','set',k,str(v))
p=subprocess.Popen([x,'server','serve'],env=E,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL); time.sleep(3); stop=[]
def churn():
    import random
    while not stop: run('server','set','name','N'+str(time.time())[-4:]); time.sleep(random.uniform(.25,.5))
t=threading.Thread(target=churn); t.start(); T=time.time(); r=[]
while time.time()-T<55: r.append(run('ls',f'sftp://tester@127.0.0.1:{base}','-y','--password','test-pass-1'))
stop.append(1); t.join(); time.sleep(1); p.kill(); L=open(d+'/data/activity.log',encoding='utf-8-sig').read(); bad=len(r)-r.count(0)+L.count('포트 22)')+('tester' not in open(d+'/data/server.json',encoding='utf-8').read()); sys.stdout.reconfigure(encoding='utf-8'); print(os.path.basename(src),'접속',len(r),'실패',len(r)-r.count(0),'· 기본 포트(22)로 켜짐',L.count('포트 22)'),'· 사용자 남음','tester' in open(d+'/data/server.json',encoding='utf-8').read(),'· 남은 임시',[f for f in os.listdir(d+'/data') if 'tmp' in f]); sys.exit(bad>0)
