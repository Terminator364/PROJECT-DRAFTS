package medcours.core

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlin.system.measureTimeMillis

// Synthetic PCM; not 8 hours of live recording, no ASR model and no phone benchmark.
fun stress(minutes:Int = 30) {
    require(minutes in 1..480)
    val root=Files.createTempDirectory("medcours-stress").toFile()
    val sync: (File)->Unit={ FileChannel.open(it.toPath(),StandardOpenOption.READ).use { c -> c.force(true) } }
    try {
        val j=Journal(root,sync); val sid=j.create(); val pcm=ByteArray(MAX_FRAMES*2); val count=minutes*60/5
        val writeMs=measureTimeMillis { for(seq in 0 until count) { pcm[0]=(seq and 255).toByte(); j.append(sid,seq.toLong(),Chunk(seq.toLong()*MAX_FRAMES,pcm)) }; j.finish(sid,count.toLong()*MAX_FRAMES,count.toLong()) }
        println("WRITE_COMPLETE chunks=$count write_ms=$writeMs")
        val t=System.nanoTime(); val i=j.inspect(sid); val inspectMs=(System.nanoTime()-t)/1000000
        check(i.issues.isEmpty() && i.segments.size==count)
        println("INSPECT_COMPLETE segments=${i.segments.size} inspect_ms=$inspectMs issues=${i.issues.size}")
        val jobs=windows(i.segments.map { it.span }); var samples=0L
        val readMs=measureTimeMillis { for(span in jobs) { val audio=j.readWindow(i,span); samples+=audio.samples.size } }
        check(jobs.first().a==0L && jobs.last().b==minutes.toLong()*60*RATE)
        val bytes=j.session(sid).listFiles().orEmpty().sumOf { it.length() }
        println("SYNTHETIC duration_min=$minutes chunks=$count windows=${jobs.size} read_samples=$samples bytes=$bytes write_ms=$writeMs inspect_ms=$inspectMs read_ms=$readMs issues=${i.issues.size}")
    } finally { root.deleteRecursively() }
}

fun main(args:Array<String>) = stress(args.firstOrNull()?.toInt() ?: 30)
