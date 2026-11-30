package org.medcours.asr

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.*
import android.view.ViewGroup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import medcours.core.AudioExport

class MainActivity : Activity() {
    private lateinit var status:TextView; private lateinit var courses:Spinner; private lateinit var record:Button
    private lateinit var stop:Button; private lateinit var model:Button; private lateinit var transcribe:Button; private lateinit var export:Button
    private lateinit var wav:Button; private lateinit var recovery:Button; private lateinit var pause:Button
    private val handler=Handler(Looper.getMainLooper()); private var ids=emptyList<String>(); private var exportId:String?=null
    private val refresh=object:Runnable { override fun run() { update(); handler.postDelayed(this,1000) } }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState); exportId=savedInstanceState?.getString("exportId")
        val layout=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,24,24,24) }
        val title=TextView(this).apply { text="MedCours"; textSize=28f }; layout.addView(title)
        layout.addView(TextView(this).apply { text="Cours hors ligne • audio original conservé • transcription après le cours"; textSize=16f })
        status=TextView(this).apply { textSize=18f; setPadding(0,24,0,24) }; layout.addView(status)
        fun button(label:String, action:()->Unit):Button = Button(this).apply { text=label; isAllCaps=false; setOnClickListener { action() }; layout.addView(this,ViewGroup.LayoutParams(-1,-2)) }
        record=button("Enregistrer le cours") { permissionsAndStart() }; stop=button("Arrêter et sauvegarder") { startService(Intent(this,RecorderService::class.java).setAction("stop")) }
        layout.addView(TextView(this).apply { text="Cours sauvegardés"; textSize=18f; setPadding(0,20,0,8) })
        courses=Spinner(this); layout.addView(courses,ViewGroup.LayoutParams(-1,-2))
        model=button("Importer le dossier Canary INT8") { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),31) }
        transcribe=button("Transcrire le cours sélectionné") { selected()?.let { id -> val c=applicationContext; job("asr") { Transcriber.transcribe(c,id) } } }
        export=button("Exporter le texte horodaté") { selected()?.let { id -> exportId=id; startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"medcours-${id.take(8)}.txt"),32) } }
        wav=button("Exporter l'audio WAV vérifié") { requestExport(33,"audio/wav","wav") }
        recovery=button("Récupérer les fragments audio (ZIP)") { requestExport(34,"application/zip","zip") }
        pause=button("Mettre la transcription en pause") { RuntimeState.cancel.set(true); RuntimeState.message="Pause demandée après le segment courant" }
        layout.addView(TextView(this).apply { text="Prototype : vérifiez les termes médicaux et les passages incertains. Enregistrement avec autorisation de l’enseignant."; textSize=13f })
        setContentView(ScrollView(this).apply { addView(layout) }); update()
    }
    override fun onStart() { super.onStart(); handler.post(refresh) }
    override fun onStop() { handler.removeCallbacks(refresh); super.onStop() }
    override fun onSaveInstanceState(out:Bundle) { super.onSaveInstanceState(out); out.putString("exportId",exportId) }
    private fun selected()=ids.getOrNull(courses.selectedItemPosition)
    private fun update() {
        val mode=RuntimeState.mode.get(); val idle=mode=="idle"
        status.text=RuntimeState.message+if(mode=="recording") "\nAudio sauvegardé : ${RuntimeState.durationSec/60} min ${RuntimeState.durationSec%60} s" else ""
        record.isEnabled=idle; stop.isEnabled=mode=="recording"; model.isEnabled=idle
        if(idle) {
            val j=journal(this); val next=j.ids().sortedByDescending { j.session(it).lastModified() }
            if(next!=ids) { val old=selected(); ids=next; val fmt=SimpleDateFormat("dd/MM HH:mm",Locale.FRANCE)
                courses.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,ids.map { "${fmt.format(Date(j.session(it).lastModified()))} · ${it.take(8)} · ${j.state(it)}" })
                old?.let { val i=ids.indexOf(it); if(i>=0) courses.setSelection(i) }
            }
        }
        transcribe.isEnabled=idle && ids.isNotEmpty(); export.isEnabled=idle && ids.isNotEmpty(); courses.isEnabled=idle
        wav.isEnabled=idle && ids.isNotEmpty(); recovery.isEnabled=wav.isEnabled; pause.isEnabled=mode=="asr" && !RuntimeState.cancel.get()
    }
    private fun requestExport(code:Int,mime:String,ext:String) {
        selected()?.let { id -> exportId=id; startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"medcours-${id.take(8)}.$ext"),code) }
    }
    private fun permissionsAndStart() {
        val perms=mutableListOf(Manifest.permission.RECORD_AUDIO)
        if(Build.VERSION.SDK_INT>=33) perms+=Manifest.permission.POST_NOTIFICATIONS
        val missing=perms.filter { checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED }
        if(missing.isNotEmpty()) requestPermissions(missing.toTypedArray(),21) else startCapture()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        if(code==21 && results.isNotEmpty() && results.all { it==PackageManager.PERMISSION_GRANTED }) startCapture()
        else if(code==21) RuntimeState.message="Permissions micro/notification nécessaires pour enregistrer"
    }
    private fun startCapture() {
        if(!RuntimeState.mode.compareAndSet("idle","starting")) return
        try { RuntimeState.message="Démarrage demandé"; startForegroundService(Intent(this,RecorderService::class.java)) }
        catch(e:Exception) { RuntimeState.mode.compareAndSet("starting","idle"); RuntimeState.message="Démarrage refusé : ${e.javaClass.simpleName}" }
    }
    private fun job(mode:String, action:()->Unit) {
        if(!RuntimeState.mode.compareAndSet("idle",mode)) return
        RuntimeState.cancel.set(false); RuntimeState.message="Préparation"
        Thread({ try { action() } catch(t:Throwable) { RuntimeState.message="Action interrompue : ${t.message ?: t.javaClass.simpleName}" } finally { RuntimeState.mode.set("idle") } },"medcours-$mode").start()
    }
    @Deprecated("Platform activity results for minimal candidate")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data); if(resultCode!=RESULT_OK) return
        val uri=data?.data ?: return; val c=applicationContext
        when(requestCode) {
            31 -> job("model") { Models.install(c,uri); RuntimeState.message="Modèle importé ; provenance et performance à vérifier" }
            32 -> exportId?.let { id -> job("export") { val out=c.contentResolver.openOutputStream(uri,"w") ?: error("Destination inaccessible"); out.use { Transcriber.export(c,id,it) } } }
            33,34 -> exportId?.let { id -> job("export") {
                val j=journal(c); val i=j.recover(id)
                val out=c.contentResolver.openOutputStream(uri,"wt") ?: error("Destination inaccessible")
                out.use { if(requestCode==33) AudioExport.wav(i,it) else AudioExport.recoveryZip(i,it) }
                RuntimeState.message="Audio vérifié exporté ; conserver les originaux. État du cours : ${j.state(id)}"
            } }
        }
    }
}
