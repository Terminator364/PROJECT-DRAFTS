package org.medcours.asr

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import medcours.core.*
import java.io.File
import java.io.OutputStream
import java.io.OutputStreamWriter

private fun resources(c:Context):Resources {
    val m=ActivityManager.MemoryInfo(); requireNotNull(c.getSystemService(ActivityManager::class.java)).getMemoryInfo(m)
    val bm=requireNotNull(c.getSystemService(BatteryManager::class.java)); val battery=bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    val thermal=if(Build.VERSION.SDK_INT>=29) requireNotNull(c.getSystemService(PowerManager::class.java)).currentThermalStatus else null
    return Resources(m.availMem/1048576,m.lowMemory,battery,thermal,bm.isCharging,false,0,true)
}
private fun permitted(c:Context)=Governor(1).decide(resources(c))==Mode.ASR
private fun plan(i:Inspection)=windows(i.segments.map { it.span })
class CanaryEngine(bundle:ModelBundle): AutoCloseable {
    private val recognizer=OfflineRecognizer(null,OfflineRecognizerConfig(modelConfig=OfflineModelConfig(
        canary=OfflineCanaryModelConfig(encoder=File(bundle.dir,"encoder.int8.onnx").absolutePath,decoder=File(bundle.dir,"decoder.int8.onnx").absolutePath,srcLang="fr",tgtLang="fr",usePnc=true),
        tokens=File(bundle.dir,"tokens.txt").absolutePath,numThreads=2,provider="cpu")))
    fun decode(audio:AudioWindow):String {
        val stream=recognizer.createStream()
        try { stream.acceptWaveform(audio.samples,RATE); recognizer.decode(stream); return recognizer.getResult(stream).text }
        finally { stream.release() }
    }
    override fun close()=recognizer.release()
}
object Transcriber {
    fun transcribe(c:Context,id:String) {
        check(permitted(c)) { "RAM, batterie ou température insuffisante ; réessayer après charge/refroidissement" }
        val j=journal(c); val bundle=Models.active(c); val i=j.recover(id); val jobs=plan(i); check(jobs.isNotEmpty()) { "Aucun audio valide" }
        CanaryEngine(bundle).use { engine ->
            for((n,span) in jobs.withIndex()) {
                if(RuntimeState.cancel.get()) { RuntimeState.message="Transcription mise en pause ; reprise possible"; return }
                check(permitted(c)) { "Transcription suspendue ; segments sauvegardés" }
                RuntimeState.message="Transcription ${n+1}/${jobs.size}"
                val audio=j.readWindow(i,span)
                if(j.readResult(id,bundle.id,audio)==null) j.saveResult(id,bundle.id,i,audio,engine.decode(audio))
            }
        }
        RuntimeState.message="Segments terminés ; ${i.issues.size} anomalie(s) audio signalée(s)"
    }
    fun export(c:Context,id:String,out:OutputStream) {
        val j=journal(c); val b=Models.active(c); val i=j.recover(id)
        OutputStreamWriter(out,Charsets.UTF_8).buffered().use { w ->
            w.appendLine("MEDCOURS — Transcription brute par fenêtres ; chevauchement possible, pas de correction médicale")
            w.appendLine("Modèle : ${b.id}")
            for(issue in i.issues) w.appendLine("[ANOMALIE AUDIO] $issue")
            for(span in plan(i)) {
                val a=j.readWindow(i,span); val text=j.readResult(id,b.id,a)
                w.appendLine("[${span.a.toDouble()/RATE}s – ${span.b.toDouble()/RATE}s]")
                w.appendLine(text?.takeIf { it.isNotBlank() } ?: if(text==null) "[NON TRANSCRIT]" else "[AUCUN TEXTE ÉMIS PAR LE MODÈLE]")
            }
        }
        RuntimeState.message="Export TXT terminé"
    }
}
