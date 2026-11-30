"""Laboratoire de référence, non Android; audio PCM synthétique, aucun ASR inclus."""
import hashlib, os, sqlite3, struct, uuid
from pathlib import Path
RATE=16000
MAX_FRAMES=RATE*5

def digest(b): return hashlib.sha256(b).hexdigest()
def record_digest(start,frames,pcm): return digest(struct.pack('<QQ',start,frames)+pcm)
def syncdir(p):
    fd=os.open(p,os.O_RDONLY); os.fsync(fd); os.close(fd)

class Store:
    def __init__(self, root):
        self.root=Path(root); self.root.mkdir(parents=True,exist_ok=True)
        self.db=sqlite3.connect(self.root/'index.db', timeout=10)
        self.db.execute('PRAGMA journal_mode=WAL'); self.db.execute('PRAGMA synchronous=FULL'); self.db.execute('PRAGMA foreign_keys=ON')
        self.db.executescript('''CREATE TABLE IF NOT EXISTS session(id TEXT PRIMARY KEY, status TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS chunk(sid TEXT REFERENCES session(id), seq INTEGER, start INTEGER, frames INTEGER, sha TEXT, state TEXT NOT NULL, PRIMARY KEY(sid,seq));
        CREATE TABLE IF NOT EXISTS job(sid TEXT REFERENCES session(id), a INTEGER, b INTEGER, model TEXT, status TEXT, text TEXT, PRIMARY KEY(sid,a,b,model));
        CREATE TABLE IF NOT EXISTS gap(sid TEXT REFERENCES session(id), a INTEGER,b INTEGER,reason TEXT,PRIMARY KEY(sid,a,b,reason));''')
    def close(self): self.db.close()
    def new(self):
        sid=uuid.uuid4().hex
        with self.db: self.db.execute('INSERT INTO session VALUES (?,?)',(sid,'recording'))
        return sid
    def path(self,sid,seq):
        if len(sid)!=32 or any(c not in '0123456789abcdef' for c in sid) or type(seq)!=int or seq<0: raise ValueError('id')
        return self.root/f'{sid}-{seq}.pcm'
    def write(self,sid,seq,start,pcm,crash=None):
        if not pcm or len(pcm)%2 or len(pcm)>MAX_FRAMES*2 or not 0<=start<=2**63-1-len(pcm)//2: raise ValueError('invalid pcm')
        p=self.path(sid,seq); frames=len(pcm)//2; h=record_digest(start,frames,pcm)
        # Single recorder per session, enforced by Android service; DB write lock prevents simultaneous publication.
        self.db.execute('BEGIN IMMEDIATE')
        try:
            old=self.db.execute('SELECT start,frames,sha,state FROM chunk WHERE sid=? AND seq=?',(sid,seq)).fetchone()
            if old:
                if old!=(start,frames,h,'ok') or not p.exists() or self.read_file(p)[:3]!=(start,frames,h): raise ValueError('conflicting chunk')
                self.db.commit(); return
            if self.db.execute('SELECT status FROM session WHERE id=?',(sid,)).fetchone()!=('recording',): raise ValueError('not recording')
            end=self.db.execute('SELECT COALESCE(MAX(start+frames),0),COALESCE(MAX(seq),-1) FROM chunk WHERE sid=?',(sid,)).fetchone()
            if seq!=end[1]+1 or start<end[0]: raise ValueError('order/overlap')
            if start>end[0]: self.db.execute('INSERT OR IGNORE INTO gap VALUES (?,?,?,?)',(sid,end[0],start,'capture_gap'))
            # Self-describing header makes orphan recovery possible after rename before DB commit.
            payload=struct.pack('<4sQQ32s',b'MC02',start,frames,bytes.fromhex(h))+pcm
            tmp=p.with_suffix('.tmp')
            with open(tmp,'wb') as f: f.write(payload); f.flush(); os.fsync(f.fileno())
            if crash=='tmp': os._exit(71)
            os.replace(tmp,p); syncdir(self.root)
            if crash=='rename': os._exit(72)
            self.db.execute('INSERT INTO chunk VALUES (?,?,?,?,?,?)',(sid,seq,start,frames,h,'ok'))
            self.db.commit()
            if crash=='commit': os._exit(73)
        except BaseException:
            self.db.rollback(); raise
    def read_file(self,p):
        # Bound corrupt file read; avoid loading entire arbitrary file.
        with open(p,'rb') as f: raw=f.read(MAX_FRAMES*2+53)
        if len(raw)<52: raise ValueError('short')
        magic,start,frames,h=struct.unpack('<4sQQ32s',raw[:52]); pcm=raw[52:]
        if magic!=b'MC02' or not 0<frames<=MAX_FRAMES or start>2**63-1-frames or len(pcm)!=frames*2 or record_digest(start,frames,pcm)!=h.hex(): raise ValueError('corrupt')
        return start,frames,h.hex(),pcm
    def recover(self):
        # Must run only before recorder/worker starts. Preserve suspect files for investigation.
        with self.db:
            self.db.execute("UPDATE session SET status='interrupted' WHERE status='recording'")
            self.db.execute("UPDATE job SET status='pending' WHERE status='running'")
            for p in sorted(self.root.glob('*.tmp')):
                # Never silently remove uncommitted audio: promote complete, leave corrupt as evidence.
                try:
                    self.read_file(p); dest=p.with_suffix('.pcm')
                    if not dest.exists(): os.replace(p,dest); syncdir(self.root)
                except (OSError,ValueError): pass
            for p in sorted(self.root.glob('*.pcm'), key=lambda p:(p.name.split('-')[0],int(p.stem.split('-')[-1]) if p.stem.split('-')[-1].isdigit() else -1)):
                try:
                    sid,seq_s=p.stem.split('-'); seq=int(seq_s)
                    if p!=self.path(sid,seq): continue
                    start,frames,h,_=self.read_file(p)
                    if not self.db.execute('SELECT 1 FROM session WHERE id=?',(sid,)).fetchone(): continue
                    old=self.db.execute('SELECT start,frames,sha FROM chunk WHERE sid=? AND seq=?',(sid,seq)).fetchone()
                    if old is None:
                        end=self.db.execute('SELECT COALESCE(MAX(start+frames),0),COALESCE(MAX(seq),-1) FROM chunk WHERE sid=?',(sid,)).fetchone()
                        if seq!=end[1]+1 or start<end[0]: continue
                        if start>end[0]: self.db.execute('INSERT OR IGNORE INTO gap VALUES (?,?,?,?)',(sid,end[0],start,'capture_gap'))
                        self.db.execute('INSERT INTO chunk VALUES (?,?,?,?,?,?)',(sid,seq,start,frames,h,'ok'))
                except (OSError,ValueError): pass
            for sid,seq,start,frames,h in self.db.execute('SELECT sid,seq,start,frames,sha FROM chunk').fetchall():
                try: valid=self.read_file(self.path(sid,seq))[:3]==(start,frames,h)
                except (OSError,ValueError): valid=False
                if not valid:
                    self.db.execute("UPDATE chunk SET state='corrupt' WHERE sid=? AND seq=?",(sid,seq))
                    self.db.execute('INSERT OR IGNORE INTO gap VALUES (?,?,?,?)',(sid,start,start+frames,'corrupt_or_missing'))
                    self.db.execute("UPDATE job SET status='invalid_audio' WHERE sid=? AND a<? AND b>?",(sid,start+frames,start))
    def _verified_coverage(self,sid,a,b):
        # Bounded window validation at each job transition. Must run inside a write transaction.
        rows=self.db.execute("SELECT seq,start,frames,sha,state FROM chunk WHERE sid=? AND start<? AND start+frames>? ORDER BY start",(sid,b,a)).fetchall()
        covered=a; valid=True
        for seq,start,frames,h,state in rows:
            if state!='ok' or start>covered: valid=False
            if state=='ok':
                try: intact=self.read_file(self.path(sid,seq))[:3]==(start,frames,h)
                except (OSError,ValueError): intact=False
                if not intact:
                    valid=False
                    self.db.execute("UPDATE chunk SET state='corrupt' WHERE sid=? AND seq=?",(sid,seq))
                    self.db.execute('INSERT OR IGNORE INTO gap VALUES (?,?,?,?)',(sid,start,start+frames,'corrupt_or_missing'))
                    self.db.execute("UPDATE job SET status='invalid_audio' WHERE sid=? AND a<? AND b>?",(sid,start+frames,start))
            covered=max(covered,start+frames)
        return valid and covered>=b
    def finish(self,sid):
        with self.db:
            n=self.db.execute("UPDATE session SET status='finished' WHERE id=? AND status='recording'",(sid,)).rowcount
            if n!=1: raise ValueError('not recording')
    def queue(self,sid,a,b,model):
        if not 0<=a<b or b-a>RATE*30 or not model: raise ValueError('window')
        self.db.execute('BEGIN IMMEDIATE')
        with self.db:
            valid=self._verified_coverage(sid,a,b)
            if valid: self.db.execute("INSERT OR IGNORE INTO job VALUES (?,?,?,?, 'pending',NULL)",(sid,a,b,model))
        if not valid: raise ValueError('unavailable audio')
    def claim(self):
        self.db.execute('BEGIN IMMEDIATE')
        with self.db:
            while True:
                j=self.db.execute("SELECT sid,a,b,model FROM job WHERE status='pending' ORDER BY sid,a LIMIT 1").fetchone()
                if not j: return None
                if self._verified_coverage(*j[:3]):
                    self.db.execute("UPDATE job SET status='running' WHERE sid=? AND a=? AND b=? AND model=?",j)
                    return j
                self.db.execute("UPDATE job SET status='invalid_audio' WHERE sid=? AND a=? AND b=? AND model=?",j)
    def complete(self,j,text):
        self.db.execute('BEGIN IMMEDIATE')
        with self.db:
            valid=self._verified_coverage(*j[:3])
            if valid:
                n=self.db.execute("UPDATE job SET status='done',text=? WHERE sid=? AND a=? AND b=? AND model=? AND status='running'",(text,*j)).rowcount
            else:
                self.db.execute("UPDATE job SET status='invalid_audio' WHERE sid=? AND a=? AND b=? AND model=?",j)
                n=0
        if n!=1: raise ValueError('not claimed or invalid audio')

def policy(free_mb, low_memory, battery, thermal, charging, recording, backlog_sec, calibrated=False):
    # Thresholds are initial engineering proposals, not measured hardware properties.
    if low_memory or free_mb<1100 or thermal>=3 or (battery<=15 and not charging): return 'capture_only' if recording else 'pause'
    if recording and (not calibrated or backlog_sec>120 or (battery<35 and not charging)): return 'capture_only'
    if not recording and not charging and battery<25: return 'pause'
    return 'asr'

def windows(total, width=20*RATE, overlap=RATE):
    if total<0 or not 0<=overlap<width<=30*RATE: raise ValueError('window config')
    a=0
    while a<total:
        b=min(a+width,total); yield a,b
        if b==total: break
        a=b-overlap

def wer(ref,hyp):
    a,b=ref.split(),hyp.split(); prev=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        cur=[i]
        for j,y in enumerate(b,1): cur.append(min(cur[-1]+1,prev[j]+1,prev[j-1]+(x!=y)))
        prev=cur
    return prev[-1],len(a)
