package medcours.core

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption

fun journalTests() {
    val root=Files.createTempDirectory("journal-test").toFile(); var n=0
    fun test(name:String, body:()->Unit) { body(); n++; println("PASS $name") }
    fun rejected(body:()->Unit) { check(runCatching(body).isFailure) }
    val sync: (File)->Unit = { FileChannel.open(it.toPath(),StandardOpenOption.READ).use { c -> c.force(true) } }
    try {
        val j=Journal(root,sync); val id=j.create(); val model="a".repeat(64); val pcm=byteArrayOf(0,0,0,64,0,-64,0,0)
        test("session creation") { check(j.ids()==listOf(id)); check(j.state(id)=="recording"); rejected { j.session("../outside") } }
        test("capture and read") { j.append(id,0,Chunk(0,pcm)); val x=j.readWindow(j.inspect(id),Span(0,4)); check(x.samples.contentEquals(floatArrayOf(0f,.5f,-.5f,0f))) }
        test("append ordering") { rejected { j.append(id,2,Chunk(8,pcm)) }; rejected { j.append(id,1,Chunk(3,pcm)) }; check(j.inspect(id).segments.size==1) }
        test("complete temporary chunk recovery") { File(j.session(id),"1.tmp").writeBytes(ChunkCodec.encode(Chunk(4,pcm))); check(j.recover(id).segments.size==2); check(j.state(id)=="interrupted"); check(j.recover(id).segments.size==2) }
        test("no append after interruption") { rejected { j.append(id,2,Chunk(8,pcm)) } }
        test("bounded slices across segments") { val x=j.readWindow(j.inspect(id),Span(2,6)); check(x.samples.contentEquals(floatArrayOf(-.5f,0f,0f,.5f))) }
        test("damaged temporary retained") { File(j.session(id),"2.tmp").writeBytes(byteArrayOf(1)); val x=j.recover(id); check(x.issues.any { it.startsWith("pending_or_damaged") }); check(File(j.session(id),"2.tmp").exists()) }
        test("save and replay result") { val i=j.inspect(id); val a=j.readWindow(i,Span(0,4)); j.saveResult(id,model,i,a,"texte"); j.saveResult(id,model,i,a,"texte"); check(j.readResult(id,model,a)=="texte"); rejected { j.saveResult(id,model,i,a,"other") } }
        test("empty valid result") { val i=j.inspect(id); val a=j.readWindow(i,Span(4,8)); j.saveResult(id,model,i,a,""); check(j.readResult(id,model,a)=="") }
        test("replace after scan rejected") { val i=j.inspect(id); val f=File(j.session(id),"0.pcm"); f.writeBytes(ChunkCodec.encode(Chunk(0,byteArrayOf(1,0,0,64,0,-64,0,0)))); rejected { j.readWindow(i,Span(0,4)) }; val a=j.readWindow(j.inspect(id),Span(0,4)); check(j.readResult(id,model,a)==null) }
        test("indexed window search") { val another=j.create(); for(n in 0L..99L) j.append(another,n,Chunk(n*4,pcm)); val i=j.inspect(another); check(j.readWindow(i,Span(396,400)).samples.contentEquals(floatArrayOf(0f,.5f,-.5f,0f))) }
        test("gap never decoded") { File(j.session(id),"0.pcm").delete(); val i=j.inspect(id); check(i.issues.any { it.startsWith("audio_gap") }); rejected { j.readWindow(i,Span(0,8)) } }
    } finally { root.deleteRecursively() }
    println("$n journal tests PASS")
}
