package org.medcours.asr

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import medcours.core.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class RecorderService : Service() {
    private val stopping = AtomicBoolean(false)
    private var worker: Thread? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { stopping.set(true); if(worker==null) stopSelf(); return START_NOT_STICKY }
        if (worker != null) return START_NOT_STICKY
        if (!RuntimeState.mode.compareAndSet("starting","recording")) { stopSelf(); return START_NOT_STICKY }
        try {
            check(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
            val manager=requireNotNull(getSystemService(NotificationManager::class.java))
            manager.createNotificationChannel(NotificationChannel("capture","Enregistrement des cours",NotificationManager.IMPORTANCE_LOW))
            val stop=PendingIntent.getService(this,0,Intent(this,RecorderService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
            val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
            val notification=Notification.Builder(this,"capture").setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("MedCours — enregistrement").setContentText("Le microphone est actif").setOngoing(true)
                .setContentIntent(open).addAction(Notification.Action.Builder(null,"Arrêter",stop).build()).build()
            if(Build.VERSION.SDK_INT>=29) startForeground(11,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(11,notification)
            stopping.set(false); RuntimeState.durationSec=0; RuntimeState.message="Préparation du microphone"
            worker=Thread({
                try { capture() } catch(t:Throwable) { finish("Cours interrompu : ${t.javaClass.simpleName}") }
            },"capture")
            worker!!.start()
        } catch (e: Exception) { RuntimeState.message="Démarrage impossible : ${e.javaClass.simpleName}"; RuntimeState.mode.set("idle"); stopSelf() }
        return START_NOT_STICKY
    }
    private data class Packet(val seq: Long,val chunk: Chunk)
    private fun capture() {
        var rec:AudioRecord?=null; var id:String?=null; var writer:Thread?=null
        val queue=ArrayBlockingQueue<Packet>(3); val done=AtomicBoolean(false); val failure=AtomicReference<Throwable?>(null)
        val store=journal(this); val pm=requireNotNull(getSystemService(PowerManager::class.java))
        val lock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"medcours:capture")
        var reason:String?=null; var pending:Packet?=null; var expectedFrames=0L; var expectedChunks=0L
        try {
            lock.acquire(9L*3600*1000); val sid=store.create(); id=sid
            val min=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
            check(min>0); check(store.session(sid).usableSpace>256L*1024*1024)
            val audio=AudioRecord(MediaRecorder.AudioSource.MIC,RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min*2,RATE*4))
            rec=audio; check(audio.state==AudioRecord.STATE_INITIALIZED); audio.startRecording(); check(audio.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            writer=Thread({
                try { while(!done.get() || queue.isNotEmpty()) {
                    val p=queue.poll(200,TimeUnit.MILLISECONDS) ?: continue
                    check(store.session(sid).usableSpace>256L*1024*1024) { "Stockage faible" }
                    store.append(sid,p.seq,p.chunk); RuntimeState.durationSec=(p.chunk.start+p.chunk.frames)/RATE
                } } catch(t:Throwable) { failure.set(t); stopping.set(true) }
            },"audio-disk").also { it.start() }
            RuntimeState.message="Enregistrement en cours"
            val buffer=ShortArray(1024); var block=ByteArray(MAX_FRAMES*2); var used=0; var start=0L; var seq=0L; var zeros=0
            fun enqueue() {
                if(used==0) return
                val p=Packet(seq++,Chunk(start,block.copyOf(used))); pending=p
                check(queue.offer(p)) { "Écriture trop lente ; cours interrompu" }; pending=null
                start+=used/2; used=0; block=ByteArray(MAX_FRAMES*2)
            }
            while(!stopping.get() && start+used/2 < 8L*3600*RATE) {
                check(failure.get()==null)
                if(Build.VERSION.SDK_INT>=29) check(audio.activeRecordingConfiguration?.isClientSilenced != true) { "Microphone désactivé par le système" }
                val n=audio.read(buffer,0,buffer.size,AudioRecord.READ_BLOCKING)
                check(n>=0) { "Microphone interrompu ($n)" }
                if(n==0) { check(++zeros<20); continue }; zeros=0
                for(i in 0 until n) {
                    val s=buffer[i].toInt(); block[used++]=s.toByte(); block[used++]=(s shr 8).toByte()
                    if(used==block.size) enqueue()
                    if(start+used/2>=8L*3600*RATE) break
                }
            }
            enqueue(); expectedFrames=start; expectedChunks=seq
            check(expectedFrames>0) { "Aucun audio capturé" }
        } catch(t:Throwable) { reason=t.message ?: t.javaClass.simpleName }
        finally {
            try { rec?.stop() } catch(_:Exception) {} ; try { rec?.release() } catch(_:Exception) {}
            try { pending?.let { if(failure.get()==null && !queue.offer(it,2,TimeUnit.SECONDS)) reason="Dernier bloc non sauvegardé" } } catch(_:InterruptedException) { reason="Interruption" }
            done.set(true)
            while(writer?.isAlive==true) {
                RuntimeState.message="Finalisation de la sauvegarde"
                try { writer.join(1000) } catch(_:InterruptedException) { reason="Interruption" }
            }
            if(failure.get()!=null) reason="Erreur de sauvegarde"
            try { id?.let { if(reason==null) store.finish(it,expectedFrames,expectedChunks) else store.setState(it,"failed") } } catch(_:Exception) { reason="État final non sauvegardé" }
            if(lock.isHeld) lock.release()
            finish(reason?.let { "Cours interrompu : $it" } ?: "Cours sauvegardé")
        }
    }
    private fun finish(message:String) {
        Handler(Looper.getMainLooper()).post {
            RuntimeState.message=message; worker=null
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); RuntimeState.mode.compareAndSet("recording","idle")
        }
    }
    override fun onDestroy() { stopping.set(true); super.onDestroy() }
}
