package medcours.core

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

private fun fingerprint(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
private val ID = Regex("[0-9a-f]{32}")
private val MODEL = Regex("[0-9a-f]{64}")
private val CHUNK = Regex("(0|[1-9][0-9]*)\\.pcm")
private val TEMP = Regex("(0|[1-9][0-9]*)\\.tmp")
private val STATES = setOf("recording", "finished", "interrupted", "failed")

data class Segment(val seq: Long, val span: Span, val file: File, val fingerprint: String)
data class Inspection(val segments: List<Segment>, val issues: List<String>)
data class AudioWindow(val span: Span, val samples: FloatArray, val sourceHash: String)

// One recorder and one offline worker per session; recover only when no active writer.
class Journal(private val root: File, private val sync: (File) -> Unit) {
    init { check(root.isDirectory || root.mkdirs()) }
    fun session(id: String): File { require(ID.matches(id)); return File(root,id) }
    fun create(): String {
        val id = UUID.randomUUID().toString().replace("-", "")
        val dir = session(id); check(dir.mkdir()); sync(root); setState(id,"recording"); return id
    }
    fun ids(): List<String> = root.listFiles()?.filter { it.isDirectory && ID.matches(it.name) }?.map { it.name }?.sorted() ?: emptyList()
    private fun atomic(dest: File, data: ByteArray) {
        val tmp = File(dest.parentFile, dest.name + ".part")
        FileOutputStream(tmp).use { it.write(data); it.fd.sync() }
        Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        sync(dest.parentFile!!)
    }
    fun state(id: String): String {
        val f = File(session(id),"state"); if (!f.isFile || f.length() > 32) return "interrupted"
        return f.readText().trim().takeIf { it in STATES } ?: "interrupted"
    }
    fun setState(id: String, state: String) { require(state in STATES); check(session(id).isDirectory); atomic(File(session(id),"state"),state.toByteArray()) }
    // Seal is an independently persisted expectation from the recorder, not inferred at recovery.
    fun finish(id: String, frames: Long, chunks: Long) {
        check(state(id)=="recording"); require(frames in 1..8L*3600*RATE && chunks in 1..frames)
        val dir=session(id); val last=ChunkCodec.read(File(dir,"${chunks-1}.pcm"))
        check(last.start+last.frames==frames && !File(dir,"$chunks.pcm").exists()) { "Incomplete final audio" }
        val payload="$frames:$chunks"
        atomic(File(dir,"seal"),(payload+":"+fingerprint(payload.toByteArray())).toByteArray())
        setState(id,"finished")
    }
    fun append(id: String, seq: Long, chunk: Chunk): File {
        check(state(id)=="recording" && !File(session(id),"seal").exists()); require(seq in 0 until Long.MAX_VALUE)
        val dir=session(id)
        if(seq>0) {
            val previous=ChunkCodec.read(File(dir,"${seq-1}.pcm"))
            require(chunk.start>=previous.start+previous.frames) { "overlapping audio" }
        }
        check(!File(dir,"${seq+1}.pcm").exists() || File(dir,"$seq.pcm").exists()) { "insertion into published sequence" }
        return ChunkCodec.publish(dir,seq,chunk,sync)
    }
    fun recover(id: String): Inspection {
        val dir=session(id); check(dir.isDirectory)
        if (state(id)=="recording" || !File(dir,"state").exists()) setState(id,"interrupted")
        for (file in dir.listFiles().orEmpty()) {
            val m=TEMP.matchEntire(file.name) ?: continue
            val dest=File(dir,m.groupValues[1]+".pcm")
            if (dest.exists()) continue
            if (runCatching { ChunkCodec.read(file) }.isSuccess) {
                Files.move(file.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE); sync(dir)
            }
        }
        return inspect(id)
    }
    fun inspect(id: String): Inspection {
        val dir=session(id); check(dir.isDirectory)
        val issues=mutableListOf<String>(); val segments=mutableListOf<Segment>(); var end=0L; var expected=0L
        val files=dir.listFiles().orEmpty()
        for (f in files) if (f.name.endsWith(".tmp")) issues += "pending_or_damaged:${f.name}"
        val candidates=files.mapNotNull { f -> CHUNK.matchEntire(f.name)?.groupValues?.get(1)?.toLongOrNull()?.let { it to f } }.sortedBy { it.first }
        for ((seq,f) in candidates) {
            if (seq != expected) issues += "sequence_gap:$expected:$seq"
            expected=if (seq==Long.MAX_VALUE) seq else seq+1
            val c=runCatching { ChunkCodec.read(f) }.getOrNull()
            if (c==null) { issues += "damaged:$seq"; continue }
            if (c.start < end) { issues += "overlap:$seq"; continue }
            if (c.start > end) issues += "audio_gap:$end:${c.start}"
            end=c.start+c.frames; segments += Segment(seq,Span(c.start,end),f,fingerprint(ChunkCodec.encode(c)))
        }
        val seal=File(dir,"seal")
        if(seal.exists()) {
            val fields=runCatching { require(seal.length() in 1..160); seal.readText().split(':') }.getOrNull()
            val frames=fields?.getOrNull(0)?.toLongOrNull(); val chunks=fields?.getOrNull(1)?.toLongOrNull()
            if(fields?.size!=3 || frames==null || chunks==null || frames !in 1..8L*3600*RATE || chunks !in 1..frames ||
                fields[2]!=fingerprint("$frames:$chunks".toByteArray())) issues += "invalid_seal"
            else if(end!=frames || segments.size.toLong()!=chunks || segments.lastOrNull()?.seq!=chunks-1)
                issues += "sealed_length_mismatch:expected_frames=$frames:actual_frames=$end:expected_chunks=$chunks:actual_chunks=${segments.size}"
        } else if(state(id)=="finished") issues += "unsealed_legacy_session"
        if (segments.isEmpty()) issues += "no_valid_audio"
        return Inspection(segments,issues)
    }
    fun readWindow(inspection: Inspection, span: Span): AudioWindow {
        require(span.b-span.a<=30L*RATE)
        val bytes=ByteArray(((span.b-span.a)*2).toInt()); var cursor=span.a
        val segments=inspection.segments
        var lo=0; var hi=segments.size
        while(lo<hi) { val mid=lo+(hi-lo)/2; if(segments[mid].span.b<=span.a) lo=mid+1 else hi=mid }
        for (index in lo until segments.size) {
            val s=segments[index]
            if(s.span.a>=span.b) break
            val a=maxOf(span.a,s.span.a); val b=minOf(span.b,s.span.b); check(a==cursor) { "gap" }
            val c=ChunkCodec.read(s.file); check(fingerprint(ChunkCodec.encode(c))==s.fingerprint) { "source changed" }
            c.pcm.copyInto(bytes,((a-span.a)*2).toInt(),((a-s.span.a)*2).toInt(),((b-s.span.a)*2).toInt()); cursor=b
        }
        check(cursor==span.b) { "missing audio" }
        val buf=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val samples=FloatArray(bytes.size/2) { buf.short.toFloat()/32768f }
        return AudioWindow(span,samples,fingerprint(bytes))
    }
    private fun resultFile(id: String, model: String, span: Span): File {
        require(MODEL.matches(model)); val dir=File(session(id),"text/$model")
        return File(dir,"${span.a}-${span.b}.txt")
    }
    fun readResult(id: String, model: String, audio: AudioWindow): String? {
        val f=resultFile(id,model,audio.span)
        if (!f.isFile || f.length()>262144) return null
        val raw=f.inputStream().use { input ->
            val bytes=ByteArray(262145); var n=0
            while(n<bytes.size) { val count=input.read(bytes,n,bytes.size-n); if(count<0) break; if(count==0) return null; n+=count }
            if(n==bytes.size) return null
            bytes.copyOf(n)
        }
        // TR02 covers the transcript as well as its source identity; legacy files are unverified.
        val prefix=("TR02\n"+audio.sourceHash+"\n").toByteArray(Charsets.UTF_8)
        if(raw.size<prefix.size+65 || !raw.copyOfRange(0,prefix.size).contentEquals(prefix) || raw[prefix.size+64]!=10.toByte()) return null
        val hash=raw.copyOfRange(prefix.size,prefix.size+64).toString(Charsets.US_ASCII)
        val bytes=raw.copyOfRange(prefix.size+65,raw.size)
        if(hash!=fingerprint(bytes)) return null
        val text=bytes.toString(Charsets.UTF_8)
        return text.takeIf { it.toByteArray(Charsets.UTF_8).contentEquals(bytes) }
    }
    fun saveResult(id: String, model: String, inspection: Inspection, audio: AudioWindow, text: String) {
        require(text.toByteArray().size<=262000)
        check(readWindow(inspection,audio.span).sourceHash==audio.sourceHash) { "source changed" }
        val f=resultFile(id,model,audio.span); val dir=f.parentFile!!
        if (!dir.isDirectory) { check(dir.mkdirs()); sync(dir.parentFile!!); sync(session(id)) }
        val old=readResult(id,model,audio); if (old!=null) { check(old==text) { "conflicting result" }; return }
        if(f.exists()) {
            val quarantine=File(dir,f.name+".invalid-"+UUID.randomUUID())
            Files.move(f.toPath(),quarantine.toPath(),StandardCopyOption.ATOMIC_MOVE); sync(dir)
        }
        val bytes=text.toByteArray(Charsets.UTF_8)
        atomic(f,("TR02\n"+audio.sourceHash+"\n"+fingerprint(bytes)+"\n").toByteArray(Charsets.UTF_8)+bytes)
    }
}
