package medcours.core
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import kotlin.system.measureTimeMillis
fun main(args:Array<String>) {
 val root=File(args[0]); val j=Journal(root){ FileChannel.open(it.toPath(),StandardOpenOption.READ).use { ch->ch.force(true) } }; val id=j.ids().single(); check(j.state(id)=="finished")
 val t=System.nanoTime(); val i=j.inspect(id); println("INSPECT segments=${i.segments.size} issues=${i.issues.size} ms=${(System.nanoTime()-t)/1000000}"); check(i.segments.size==5760 && i.issues.isEmpty())
 val jobs=windows(i.segments.map{it.span}); var n=0L; val readMs=measureTimeMillis{for(s in jobs){n+=j.readWindow(i,s).samples.size}}
 check(jobs.first().a==0L && jobs.last().b==8L*3600*RATE); println("SYNTHETIC_READ_COMPLETE duration_h=8 windows=${jobs.size} read_samples=$n ms=$readMs issues=${i.issues.size}")
}
