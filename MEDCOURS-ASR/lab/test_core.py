import unittest,tempfile,subprocess,sys,os,random
from pathlib import Path
from core import *
class Test(unittest.TestCase):
 def setUp(self): self.t=tempfile.TemporaryDirectory(); self.s=Store(self.t.name); self.sid=self.s.new(); self.pcm=b'\x01\x00'*100
 def tearDown(self): self.s.close(); self.t.cleanup()
 def count(self,t): return self.s.db.execute('SELECT count(*) FROM '+t).fetchone()[0]
 def test01_pcm(self): self.s.write(self.sid,0,0,self.pcm); self.assertEqual(self.s.read_file(self.s.path(self.sid,0))[3],self.pcm)
 def test02_invalid(self):
  for p in [b'',b'x',b'x'*(MAX_FRAMES*2+2)]:
   with self.assertRaises(ValueError): self.s.write(self.sid,0,0,p)
 def test03_duplicate(self): self.s.write(self.sid,0,0,self.pcm); self.s.write(self.sid,0,0,self.pcm); self.assertEqual(self.count('chunk'),1)
 def test04_conflict(self):
  self.s.write(self.sid,0,0,self.pcm)
  with self.assertRaises(ValueError): self.s.write(self.sid,0,0,b'\0\0'*100)
 def test05_overlap(self):
  self.s.write(self.sid,0,0,self.pcm)
  with self.assertRaises(ValueError): self.s.write(self.sid,1,99,self.pcm)
 def test06_gap(self): self.s.write(self.sid,0,10,self.pcm); self.assertEqual(self.s.db.execute('SELECT a,b FROM gap').fetchone(),(0,10))
 def crash(self,stage,code):
  r=subprocess.run([sys.executable,'-c','from core import *;import sys;Store(sys.argv[1]).write(sys.argv[2],0,0,b"\\x01\\x00"*100,sys.argv[3])',self.t.name,self.sid,stage],cwd=Path(__file__).parent)
  self.assertEqual(r.returncode,code); self.s.recover(); self.s.recover(); self.assertEqual(self.count('chunk'),1); self.assertEqual(self.s.read_file(self.s.path(self.sid,0))[3],self.pcm)
 def test07_crash_tmp(self): self.crash('tmp',71)
 def test08_crash_rename(self): self.crash('rename',72)
 def test09_crash_commit(self): self.crash('commit',73)
 def test10_missing(self): self.s.write(self.sid,0,0,self.pcm); self.s.path(self.sid,0).unlink(); self.s.recover(); self.assertEqual(self.count('gap'),1); self.assertEqual(self.s.db.execute('SELECT state FROM chunk').fetchone()[0],'corrupt')
 def test11_corrupt(self): self.s.write(self.sid,0,0,self.pcm); p=self.s.path(self.sid,0); p.write_bytes(p.read_bytes()[:-1]); self.s.recover(); self.assertEqual(self.count('gap'),1)
 def test12_queue(self): self.s.write(self.sid,0,0,self.pcm); self.s.queue(self.sid,0,100,'model@1'); self.s.queue(self.sid,0,100,'model@1'); self.assertEqual(self.count('job'),1)
 def test13_reclaim(self): self.s.write(self.sid,0,0,self.pcm); self.s.queue(self.sid,0,100,'m'); j=self.s.claim(); self.s.recover(); self.assertEqual(j,self.s.claim()); self.s.complete(j,'texte test'); self.assertIsNone(self.s.claim())
 def test14_versions(self):
  self.s.write(self.sid,0,0,self.pcm)
  for m in ['m@1','m@2']: self.s.queue(self.sid,0,100,m); j=self.s.claim(); self.s.complete(j,m)
  self.assertEqual(self.count('job'),2)
 def test15_low_ram(self): self.assertEqual(policy(1000,False,80,0,False,True,0,True),'capture_only'); self.assertEqual(policy(2000,True,80,0,False,True,0,True),'capture_only')
 def test16_thermal(self): self.assertEqual(policy(2000,False,80,3,True,True,0,True),'capture_only')
 def test17_battery_backlog(self):
  self.assertEqual(policy(2000,False,14,0,False,True,0,True),'capture_only'); self.assertEqual(policy(2000,False,80,0,False,True,121,True),'capture_only'); self.assertEqual(policy(2000,False,80,0,False,True,0,False),'capture_only'); self.assertEqual(policy(2000,False,80,0,False,True,0,True),'asr')
 def test18_windows(self):
  for total in [0,1,20*RATE,20*RATE+1,8*3600*RATE]+[random.Random(i).randint(1,10000000) for i in range(100)]:
   w=list(windows(total)); self.assertEqual(bool(w),bool(total))
   if w:
    self.assertEqual(w[0][0],0); self.assertEqual(w[-1][1],total); self.assertTrue(all(0<b-a<=30*RATE for a,b in w)); self.assertTrue(all(a2<=b and a2>a for (a,b),(a2,b2) in zip(w,w[1:])))
 def test19_wer(self): self.assertEqual(wer('pas de fièvre','de fièvre'),(1,3)); self.assertEqual(wer('','hallucination'),(1,0)); self.assertEqual(wer('a b','a b'),(0,2))
 def test20_path_and_incomplete(self):
  with self.assertRaises(ValueError): self.s.path('../foo',0)
  p=self.s.path(self.sid,0).with_suffix('.tmp'); p.write_bytes(b'partial'); self.s.recover(); self.assertTrue(p.exists()); self.assertEqual(self.count('chunk'),0)
 def test21_missing_window(self):
  with self.assertRaises(ValueError): self.s.queue(self.sid,0,100,'m')
  self.s.write(self.sid,0,0,self.pcm); self.s.write(self.sid,1,200,self.pcm)
  with self.assertRaises(ValueError): self.s.queue(self.sid,0,300,'m')
 def test22_stale_result(self):
  self.s.write(self.sid,0,0,self.pcm); self.s.queue(self.sid,0,100,'m'); self.s.complete(self.s.claim(),'result'); self.s.path(self.sid,0).unlink(); self.s.recover()
  self.assertEqual(self.s.db.execute('SELECT status FROM job').fetchone()[0],'invalid_audio')
 def test23_two_sessions(self):
  sid2=self.s.new(); self.s.write(self.sid,0,0,self.pcm); self.s.write(sid2,0,0,self.pcm); self.assertEqual(self.count('chunk'),2)
 def test24_no_write_after_recover(self):
  self.s.recover()
  with self.assertRaises(ValueError): self.s.write(self.sid,0,0,self.pcm)
 def test25_oversized_corruption(self):
  self.s.write(self.sid,0,0,self.pcm); p=self.s.path(self.sid,0)
  with p.open('ab') as f: f.write(b'x'*(MAX_FRAMES*2+100))
  self.s.recover(); self.assertEqual(self.count('gap'),1)
 def test26_multichunk(self):
  self.s.write(self.sid,0,0,self.pcm); self.s.write(self.sid,1,100,self.pcm); self.s.queue(self.sid,50,150,'m'); self.assertEqual(self.count('job'),1)
 def test27_delete_before_queue(self):
  self.s.write(self.sid,0,0,self.pcm); self.s.path(self.sid,0).unlink()
  with self.assertRaises(ValueError): self.s.queue(self.sid,0,100,'m')
  self.assertEqual(self.count('gap'),1); self.assertEqual(self.count('job'),0)
 def test28_delete_before_claim(self):
  self.s.write(self.sid,0,0,self.pcm); self.s.queue(self.sid,0,100,'m'); self.s.path(self.sid,0).unlink()
  self.assertIsNone(self.s.claim()); self.assertEqual(self.s.db.execute('SELECT status FROM job').fetchone()[0],'invalid_audio')
 def test29_delete_before_complete(self):
  self.s.write(self.sid,0,0,self.pcm); self.s.queue(self.sid,0,100,'m'); j=self.s.claim(); self.s.path(self.sid,0).unlink()
  with self.assertRaises(ValueError): self.s.complete(j,'text')
  self.assertEqual(self.s.db.execute('SELECT status FROM job').fetchone()[0],'invalid_audio')
 def test30_finish(self):
  self.s.write(self.sid,0,0,self.pcm); self.s.finish(self.sid); self.s.recover()
  self.assertEqual(self.s.db.execute('SELECT status FROM session').fetchone()[0],'finished')
  with self.assertRaises(ValueError): self.s.write(self.sid,1,100,self.pcm)
  self.s.queue(self.sid,0,100,'m'); self.assertIsNotNone(self.s.claim())
 def test31_skip_bad_job(self):
  self.s.write(self.sid,0,0,self.pcm); self.s.write(self.sid,1,100,self.pcm)
  self.s.queue(self.sid,0,100,'m'); self.s.queue(self.sid,100,200,'m'); self.s.path(self.sid,0).unlink()
  self.assertEqual(self.s.claim()[1:3],(100,200))
 def test32_header_tamper(self):
  self.s.write(self.sid,0,0,self.pcm); p=self.s.path(self.sid,0); b=bytearray(p.read_bytes()); b[4]=1; p.write_bytes(b)
  with self.assertRaises(ValueError): self.s.read_file(p)
  self.s.recover(); self.assertEqual(self.count('gap'),1)
 def test33_sample_overflow(self):
  with self.assertRaises(ValueError): self.s.write(self.sid,0,2**63-1,self.pcm)
if __name__=='__main__': unittest.main(verbosity=2)
