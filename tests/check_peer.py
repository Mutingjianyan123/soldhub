import subprocess,os,base64,time,threading
p=subprocess.Popen(['.build/peer21/jre/bin/java.exe','-cp','.build/peer21/lib/*','cn.jianlian.net.DesktopChannel','43739'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,creationflags=0x08000000)
p.stdin.write(base64.b64encode(os.urandom(32)).decode()+'\n')
p.stdin.flush()
online=False
def dump():
 global online
 for line in p.stdout:
  if line.startswith("LINK|"):
   l=line.strip().split("|")
   print('network status: id len',len(l[1]),'relay',l[2],'lan hint',bool(l[3]),flush=True)
   online=bool(l[2])
  else:print(line.strip(),flush=True)
t=threading.Thread(target=dump)
t.start()
for n in range(30):
 if p.poll()!=None or online:break
 time.sleep(1)
if p.poll()==None:p.stdin.close()
try:p.wait(10)
except subprocess.TimeoutExpired:p.terminate()
t.join(2)
print("Exit",p.returncode)
