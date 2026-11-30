package medcours.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipInputStream

fun exportTests(fixture: File? = null) {
    val root=Files.createTempDirectory("export-test").toFile(); val j=Journal(root){}; var n=0
    fun test(name:String,body:()->Unit){body(); n++; println("PASS $name")}
    fun rejected(body:()->Unit){check(runCatching(body).isFailure)}
    val id=j.create(); val a=byteArrayOf(0,0,0,64); val b=byteArrayOf(0,-64,-1,127)
    j.append(id,0,Chunk(0,a)); j.append(id,1,Chunk(2,b)); j.setState(id,"finished")
    val i=j.inspect(id); val output=ByteArrayOutputStream()
    try {
        test("exact PCM WAV") {AudioExport.wav(i,output); val v=output.toByteArray(); check(v.size==52 && v.copyOfRange(44,52).contentEquals(a+b)); val h=ByteBuffer.wrap(v).order(ByteOrder.LITTLE_ENDIAN); check(h.getInt(4)==44 && h.getInt(24)==16000 && h.getInt(40)==8); fixture?.writeBytes(v)}
        test("header bounds") {rejected{AudioExport.header(0)}; rejected{AudioExport.header(Long.MAX_VALUE)}}
        test("gap refusal before output") {val x=ByteArrayOutputStream(); rejected{AudioExport.wav(i.copy(issues=listOf("gap")),x)}; check(x.size()==0)}
        test("forged inspection gap") {val x=ByteArrayOutputStream(); rejected{AudioExport.wav(i.copy(segments=i.segments.drop(1)),x)}; check(x.size()==0)}
        test("nonseekable destination") {val x=ByteArrayOutputStream(); AudioExport.wav(i,object:OutputStream(){override fun write(v:Int){x.write(v)}}); check(x.toByteArray().contentEquals(output.toByteArray()))}
        test("cancel preflight") {val x=ByteArrayOutputStream(); rejected{AudioExport.wav(i,x){true}}; check(x.size()==0)}
        test("I/O failure") {rejected{AudioExport.wav(i,object:OutputStream(){override fun write(v:Int){error("disk")}})}}
        test("changed source rejected before output") {val file=i.segments[1].file; file.writeBytes(ChunkCodec.encode(Chunk(2,a))); val x=ByteArrayOutputStream(); rejected{AudioExport.wav(i,x)}; check(x.size()==0); file.writeBytes(ChunkCodec.encode(Chunk(2,b)))}
        test("recovery ZIP gap and offsets") {i.segments[0].file.delete(); val x=ByteArrayOutputStream(); val g=j.inspect(id); AudioExport.recoveryZip(g,x); val entries=mutableMapOf<String,ByteArray>(); ZipInputStream(x.toByteArray().inputStream()).use { z -> while(true){val e=z.nextEntry?:break; entries[e.name]=z.readBytes()} }; check(entries.keys==setOf("RECOVERY.txt","audio/2-4.wav","COMPLETE.txt")); check(entries.getValue("audio/2-4.wav").drop(44).toByteArray().contentEquals(b)); check(entries.getValue("RECOVERY.txt").decodeToString().contains("audio_gap"))}
        test("empty archive refused") {rejected{AudioExport.recoveryZip(Inspection(emptyList(),listOf("empty")),ByteArrayOutputStream())}}
    } finally { root.deleteRecursively() }
    println("$n audio export tests PASS")
}
fun main(args:Array<String>){exportTests(args.firstOrNull()?.let(::File))}
