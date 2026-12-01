package org.medcours.asr

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

private val required = listOf("encoder.int8.onnx","decoder.int8.onnx","tokens.txt")
private val modelIdPattern=Regex("[0-9a-f]{64}")
private fun hex(b:ByteArray)=b.joinToString("") { "%02x".format(it.toInt() and 255) }
private fun hash(f:File):String {
    val md=MessageDigest.getInstance("SHA-256"); f.inputStream().use { input -> val b=ByteArray(65536); while(true) { val n=input.read(b); if(n<0) break; md.update(b,0,n) } }; return hex(md.digest())
}
data class ModelBundle(val dir:File,val id:String)
object Models {
    private fun root(c:Context)=File(c.filesDir,"canary").also { check(it.isDirectory || it.mkdirs()) }
    private fun manifest(dir:File):String = required.joinToString("\n",postfix="\n") { n ->
        val f=File(dir,n); check(f.isFile && f.length() in 1..(if(n=="tokens.txt") 8L*1024*1024 else 500L*1024*1024)); "$n ${hash(f)}"
    }
    private fun identity(manifest:String)=hex(MessageDigest.getInstance("SHA-256").digest(("canary-180m-int8|fr-fr|pnc|sherpa-aar=${BuildConfig.SHERPA_SHA256}|threads=adaptive-1-2|window=20s|overlap=1s\n"+manifest).toByteArray()))
    fun active(c:Context):ModelBundle {
        val r=root(c); val marker=File(r,"active"); check(marker.isFile && marker.length()<=65) { "Importer un modèle Canary" }
        val id=marker.readText().trim(); check(modelIdPattern.matches(id)); val dir=File(r,id)
        check(identity(manifest(dir))==id) { "Modèle corrompu" }; return ModelBundle(dir,id)
    }
    fun install(c:Context,tree:Uri):ModelBundle {
        val r=root(c); val stage=File(r,"stage-"+UUID.randomUUID()); check(stage.mkdir())
        try {
            val resolver=c.contentResolver; val parent=DocumentsContract.getTreeDocumentId(tree)
            val children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,parent)
            val cols=arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE)
            val found=mutableMapOf<String,Uri>()
            resolver.query(children,cols,null,null,null)?.use { cur -> while(cur.moveToNext()) {
                val name=cur.getString(1); if(name in required && cur.getString(2)!=DocumentsContract.Document.MIME_TYPE_DIR) {
                    check(name !in found) { "Nom de fichier en double" }; found[name]=DocumentsContract.buildDocumentUriUsingTree(tree,cur.getString(0))
                }
            } } ?: error("Dossier inaccessible")
            check(found.keys.containsAll(required)) { "Trois fichiers Canary requis" }
            for(n in required) {
                val max=if(n=="tokens.txt") 8L*1024*1024 else 500L*1024*1024
                val f=File(stage,n); val input=resolver.openInputStream(found.getValue(n)) ?: error("Fichier inaccessible")
                input.use { src -> FileOutputStream(f).use { dst -> val b=ByteArray(65536); var total=0L; while(true) {
                    val count=src.read(b); if(count<0) break; total+=count; check(total<=max && stage.usableSpace>256L*1024*1024) { "Taille ou stockage insuffisant" }; dst.write(b,0,count)
                }; check(total>0); dst.fd.sync() } }
            }
            val man=manifest(stage); val id=identity(man); val dest=File(r,id)
            syncDirectory(stage)
            if(!dest.exists()) { Files.move(stage.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE); syncDirectory(r) }
            check(identity(manifest(dest))==id) { "Modèle existant invalide" }
            val tmp=File(r,"active.part"); FileOutputStream(tmp).use { it.write(id.toByteArray()); it.fd.sync() }
            Files.move(tmp.toPath(),File(r,"active").toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); syncDirectory(r)
            return ModelBundle(dest,id)
        } finally { if(stage.exists()) stage.deleteRecursively() }
    }
}
