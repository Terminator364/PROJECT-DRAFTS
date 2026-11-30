package medcours.core

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption

fun main() {
    var n = 0
    fun test(name: String, fn: () -> Unit) { fn(); n++; println("PASS $name") }
    fun rejected(fn: () -> Unit) { check(runCatching(fn).isFailure) }
    val dir = Files.createTempDirectory("medcours-test").toFile()
    val pcm = byteArrayOf(1,0,2,0)
    val sync: (File) -> Unit = { FileChannel.open(it.toPath(), StandardOpenOption.READ).use { channel -> channel.force(true) } }
    try {
        test("roundtrip") { val c = ChunkCodec.publish(dir,0,Chunk(0,pcm),sync); check(ChunkCodec.read(c).pcm.contentEquals(pcm)) }
        test("idempotent") { check(ChunkCodec.publish(dir,0,Chunk(0,pcm),sync).exists()) }
        test("conflict") { rejected { ChunkCodec.publish(dir,0,Chunk(1,pcm),sync) } }
        test("orphan not overwritten") { File(dir,"1.tmp").writeBytes(pcm); rejected { ChunkCodec.publish(dir,1,Chunk(2,pcm),sync) }; check(File(dir,"1.tmp").readBytes().contentEquals(pcm)) }
        test("trailing data") { val f=File(dir,"trailing"); f.writeBytes(ChunkCodec.encode(Chunk(0,pcm))+1.toByte()); rejected { ChunkCodec.read(f) } }
        test("truncated") { val f=File(dir,"truncated"); f.writeBytes(ChunkCodec.encode(Chunk(0,pcm)).dropLast(1).toByteArray()); rejected { ChunkCodec.read(f) } }
        test("checksum") { val f=File(dir,"corrupt"); val b=ChunkCodec.encode(Chunk(0,pcm)); b[b.lastIndex]=99; f.writeBytes(b); rejected { ChunkCodec.read(f) } }
        test("header tamper") { val f=File(dir,"header"); val b=ChunkCodec.encode(Chunk(0,pcm)); b[4]=1; f.writeBytes(b); rejected { ChunkCodec.read(f) } }
        test("retry directory sync") { var count=0; val retry: (File)->Unit = { count++; if(count==1) error("sync failed") else sync(it) }; rejected { ChunkCodec.publish(dir,2,Chunk(2,pcm),retry) }; ChunkCodec.publish(dir,2,Chunk(2,pcm),retry); check(count==2) }
        test("python wire format") { val expected = "4d433032" + "0000000000000000" + "0200000000000000" + "c8bdfaa11bef3bbfa4960fa02ed895708282e00e5063dfe21ac07bb4e65e873a" + "01000200"; check(ChunkCodec.encode(Chunk(0,pcm)).joinToString("") { "%02x".format(it.toInt() and 255) }==expected) }
        test("oversize") { rejected { Chunk(0,ByteArray(MAX_FRAMES*2+2)) } }
        test("overflow") { rejected { Chunk(Long.MAX_VALUE,pcm) } }
        test("negative") { rejected { Chunk(-1,pcm) } }
        test("odd pcm") { rejected { Chunk(0,byteArrayOf(1)) } }
        test("gap split") { check(windows(listOf(Span(0,10),Span(20,30)),20,1)==listOf(Span(0,10),Span(20,30))) }
        test("contiguous") { check(windows(listOf(Span(0,10),Span(10,30)),20,1)==listOf(Span(0,20),Span(19,30))) }
        test("overlap rejected") { rejected { windows(listOf(Span(0,10),Span(9,30))) } }
        test("empty") { check(windows(emptyList()).isEmpty()) }
        test("eight hours") { val w=windows(listOf(Span(0,8L*3600*RATE))); check(w.first().a==0L && w.last().b==8L*3600*RATE && w.all { it.b-it.a<=20L*RATE }) }
        val good=Resources(1800,false,80,0,false,true,0,true)
        test("hysteresis") { val g=Governor(); check(g.decide(good)==Mode.CAPTURE_ONLY); check(g.decide(good)==Mode.CAPTURE_ONLY); check(g.decide(good)==Mode.ASR); check(g.decide(good.copy(lowMemory=true))==Mode.CAPTURE_ONLY); check(g.decide(good)==Mode.CAPTURE_ONLY) }
        test("unknown telemetry") { check(Governor(1).decide(good.copy(freeMiB=null))==Mode.CAPTURE_ONLY); check(Governor(1).decide(good.copy(thermal=null))==Mode.CAPTURE_ONLY) }
        test("thermal") { check(Governor(1).decide(good.copy(thermal=2))==Mode.CAPTURE_ONLY) }
        test("battery and backlog") { check(Governor(1).decide(good.copy(battery=34))==Mode.CAPTURE_ONLY); check(Governor(1).decide(good.copy(backlogSec=121))==Mode.CAPTURE_ONLY); check(Governor(1).decide(good.copy(calibrated=false))==Mode.CAPTURE_ONLY) }
        test("deferred") { check(Governor(1).decide(good.copy(recording=false,battery=24))==Mode.PAUSE); check(Governor(1).decide(good.copy(recording=false,charging=true,battery=24))==Mode.ASR) }
    } finally { dir.deleteRecursively() }
    println("$n tests PASS")
    journalTests()
}
