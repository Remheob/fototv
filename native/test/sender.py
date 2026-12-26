import ctypes, hashlib, plistlib, socket, struct, subprocess, sys, time, os
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey, X25519PublicKey
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
H=os.path.dirname(os.path.abspath(__file__))
def raw(k): return k.public_key().public_bytes_raw()
def ctr(k,iv): return Cipher(algorithms.AES(k),modes.CTR(iv)).encryptor()
class S:
    def __init__(s): s.c=socket.create_connection(("127.0.0.1",7000),5); s.c.settimeout(5); s.n=0
    def rq(s,m,url,body=b"",ct="application/octet-stream"):
        s.n+=1
        s.c.sendall((f"{m} {url} RTSP/1.0\r\nCSeq: {s.n}\r\nUser-Agent: AirPlay/800.1\r\n"+(f"Content-Type: {ct}\r\nContent-Length: {len(body)}\r\n" if body else "")+"\r\n").encode()+body)
        b=b""
        while b"\r\n\r\n" not in b:
            d=s.c.recv(65536)
            assert d,(m,url,"Verbindung zu"); b+=d
        h,b=b.split(b"\r\n\r\n",1)
        l=[int(x.split(b":")[1]) for x in h.split(b"\r\n") if x.lower().startswith(b"content-length")]
        while l and len(b)<l[0]: b+=s.c.recv(65536)
        assert b" 200 " in h.split(b"\r\n")[0]+b" ",(m,url,h)
        return b
def units(p):
    d=open(p,"rb").read(); r=[x.lstrip(b"\0") for x in d.replace(b"\0\0\0\1",b"\0\0\1").split(b"\0\0\1")]
    return [x for x in r if x]
def mirror():
    s=S(); pl="application/x-apple-binary-plist"
    info=plistlib.loads(s.rq("GET","/info")); d=(info.get("displays") or [{}])[0]
    print("INFO",info["name"],d.get("widthPixels"),d.get("heightPixels"),d.get("maxFPS"),hex(info["features"]))
    ed=Ed25519PrivateKey.generate(); ec=X25519PrivateKey.generate()
    assert len(s.rq("POST","/pair-setup",raw(ed)))==32
    r=s.rq("POST","/pair-verify",b"\1\0\0\0"+raw(ec)+raw(ed))
    sec=ec.exchange(X25519PublicKey.from_public_bytes(r[:32]))
    k=lambda n: hashlib.sha512(n+sec).digest()[:16]
    c=ctr(k(b"Pair-Verify-AES-Key"),k(b"Pair-Verify-AES-IV")); c.update(bytes(64))
    s.rq("POST","/pair-verify",b"\0\0\0\0"+c.update(ed.sign(raw(ec)+r[:32])))
    fp=b"FPLY\3\1"
    assert len(s.rq("POST","/fp-setup",fp+b"\1\0\0\0\0\4\2\0\1\xbb"))==142
    msg=fp+b"\3\0\0\0\0\x98\1"+bytes(range(151)); assert len(msg)==164
    assert len(s.rq("POST","/fp-setup",msg))==32
    ek=b"FPLY\1\2\1\0\0\0\0\x3c\0\0\0\0"+bytes(range(56)); out=ctypes.create_string_buffer(16)
    ctypes.CDLL(H+"/out/libplayfair.so").playfair_decrypt(ctypes.create_string_buffer(msg,164),ctypes.create_string_buffer(ek,72),out)
    key=hashlib.sha512(out.raw+sec).digest()[:16]
    u=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); u.bind(("127.0.0.1",0))
    s.rq("SETUP","rtsp://x/1",plistlib.dumps(dict(ekey=ek,eiv=bytes(16),deviceID="AA:BB:CC:00:11:22",model="iPhone15,2",name="Test",timingProtocol="NTP",timingPort=u.getsockname()[1]),fmt=plistlib.FMT_BINARY),pl)
    sid=1234567890123
    r=plistlib.loads(s.rq("SETUP","rtsp://x/1",plistlib.dumps(dict(streams=[dict(type=110,streamConnectionID=sid)]),fmt=plistlib.FMT_BINARY),pl))
    r2=plistlib.loads(s.rq("SETUP","rtsp://x/1",plistlib.dumps(dict(streams=[dict(type=96,ct=8,spf=480,audioFormat=0x1000000,controlPort=u.getsockname()[1],usingScreen=True)]),fmt=plistlib.FMT_BINARY),pl))
    s.rq("RECORD","rtsp://x/1")
    s.rq("SET_PARAMETER","rtsp://x/1",b"volume: -10.0\r\n","text/parameters")
    v=socket.create_connection(("127.0.0.1",r["streams"][0]["dataPort"]),5)
    h=lambda n: hashlib.sha512(f"{n}{sid}".encode()+key).digest()[:16]
    e=ctr(h("AirPlayStreamKey"),h("AirPlayStreamIV"))
    us=units(H+"/src.h264"); sps=[x for x in us if x[0]&31==7][0]; pps=[x for x in us if x[0]&31==8][0]
    ts=lambda i: struct.pack("<Q",(1000<<32)+i*(1<<32)//30)
    size=struct.pack("<2f",886,1920)
    hd=lambda n,t,i: struct.pack("<I",n)+t+ts(i)
    cfg=b"\1"+sps[1:4]+b"\xff\xe1"+struct.pack(">H",len(sps))+sps+b"\1"+struct.pack(">H",len(pps))+pps
    v.sendall((hd(len(cfg),b"\1\0\x16\1",0)+size+bytes(16)+size+bytes(8)+size).ljust(128,b"\0")+cfg)
    i=0
    for x in us:
        if x[0]&31 not in (1,5): continue
        p=e.update(struct.pack(">I",len(x))+x)
        v.sendall(hd(len(p),b"\0\x10\0\0" if x[0]&31==5 else b"\0\0\0\0",i).ljust(128,b"\0")+p); i+=1; time.sleep(.01)
    time.sleep(.5); print("GESENDET",i)
    return s,v
if __name__=="__main__":
    env={k:w for k,w in os.environ.items() if "JAVA" not in k}
    p=subprocess.Popen(["java","-Djava.library.path="+H+"/out","-cp",sys.argv[1]+":"+H+"/cls","de.fototv.Probe",H+"/empfangen.h264",H+"/k.pem"],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=open(H+"/native.log","w"),text=True,env=env)
    import threading; lines=[]
    threading.Thread(target=lambda:[lines.append(l.strip()) for l in p.stdout],daemon=True).start()
    try:
        for rnd in (1,2):
            t=time.time()
            while sum(l=="BEREIT" for l in lines)<rnd: assert p.poll() is None and time.time()-t<20,lines; time.sleep(.05)
            c=mirror()
            if rnd==1:
                c[1].close(); c[0].c.close(); time.sleep(.5)   # iPhone beendet
            p.stdin.write("\n"); p.stdin.flush()               # Runde 2: Fernseher trennt bei laufender Verbindung
        p.wait(20)
    finally:
        p.kill(); print("\n".join(l for l in lines if not l.startswith("BILD") or " 1 " in l or "BILD 80" in l))
