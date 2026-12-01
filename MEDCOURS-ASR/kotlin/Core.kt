package medcours.core

import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

const val RATE = 16000
const val MAX_FRAMES = RATE * 5
private const val HEADER = 52
private val MAGIC = byteArrayOf(77, 67, 48, 50)
private fun sha(start: Long, frames: Long, pcm: ByteArray): ByteArray {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putLong(start).putLong(frames).array())
    return digest.digest(pcm)
}

class Chunk(val start: Long, val pcm: ByteArray) {
    val frames: Int get() = pcm.size / 2
    init { require(start >= 0 && pcm.isNotEmpty() && pcm.size % 2 == 0 && frames <= MAX_FRAMES && start <= Long.MAX_VALUE - frames) }
}

object ChunkCodec {
    fun encode(c: Chunk): ByteArray {
        val pcm = c.pcm.copyOf(); val frames = pcm.size.toLong() / 2
        return ByteBuffer.allocate(HEADER + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
            .put(MAGIC).putLong(c.start).putLong(frames).put(sha(c.start, frames, pcm)).put(pcm).array()
    }
    fun read(file: File): Chunk {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val header = ByteArray(HEADER); input.readFully(header)
            val b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(4); b.get(magic); require(magic.contentEquals(MAGIC))
            val start = b.long; val frames = b.long; val hash = ByteArray(32); b.get(hash)
            require(frames in 1..MAX_FRAMES.toLong())
            val pcm = ByteArray(frames.toInt() * 2); input.readFully(pcm)
            require(input.read() == -1 && MessageDigest.isEqual(hash, sha(start, frames, pcm)))
            return Chunk(start, pcm)
        }
    }
    // Contract: one writer per session; caller must recover any existing .tmp first.
    // syncDirectory is mandatory: Android must supply android.system.Os fsync adapter.
    fun publish(dir: File, seq: Long, chunk: Chunk, syncDirectory: (File) -> Unit): File {
        require(seq >= 0 && dir.isDirectory)
        val dest = File(dir, "$seq.pcm"); val temp = File(dir, "$seq.tmp")
        if (dest.exists()) {
            val old = read(dest); require(old.start == chunk.start && old.pcm.contentEquals(chunk.pcm)); syncDirectory(dir); return dest
        }
        check(temp.createNewFile()) { "recovery required" }
        FileOutputStream(temp).use { it.write(encode(chunk)); it.fd.sync() }
        Files.move(temp.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE)
        syncDirectory(dir)
        return dest
    }
}

data class Span(val a: Long, val b: Long) { init { require(a >= 0 && b > a) } }
// Separate runs whenever audio is missing. Never synthesize missing frames.
fun windows(spans: List<Span>, width: Long = 20L * RATE, overlap: Long = RATE.toLong()): List<Span> {
    require(width in 1..30L * RATE && overlap in 0 until width)
    val out = mutableListOf<Span>(); var start: Long? = null; var end = 0L
    fun flush() {
        var a = start ?: return
        while (a < end) {
            val b = a + minOf(width, end - a); out += Span(a,b)
            if (b == end) break
            a = b - overlap
        }
    }
    for (s in spans) {
        require(start == null || s.a >= end) { "unordered or overlapping source" }
        if (start == null || s.a > end) { flush(); start = s.a }
        end = s.b
    }
    flush(); return out
}

enum class Mode { CAPTURE_ONLY, PAUSE, ASR }
data class Resources(val freeMiB: Long?, val lowMemory: Boolean, val battery: Int?, val thermal: Int?, val charging: Boolean,
    val recording: Boolean, val backlogSec: Long, val calibrated: Boolean)
// Unknown telemetry is conservative. Severe pressure pauses ASR, never stops capture by itself.
class Governor(private val healthySamples: Int = 3) {
    private var good = 0
    init { require(healthySamples > 0) }
    fun decide(r: Resources): Mode {
        val fallback = if (r.recording) Mode.CAPTURE_ONLY else Mode.PAUSE
        val blocked = r.lowMemory || r.freeMiB == null || r.freeMiB < 1100 || r.thermal == null || r.thermal !in 0..1 ||
            r.battery == null || r.battery !in 0..100 || (!r.charging && r.battery <= 15) || r.backlogSec < 0 ||
            (r.recording && (!r.calibrated || r.backlogSec > 120 || (!r.charging && r.battery < 35))) ||
            (!r.recording && !r.charging && r.battery < 25)
        if (blocked) { good = 0; return fallback }
        good = minOf(healthySamples, good + 1)
        return if (good >= healthySamples) Mode.ASR else fallback
    }
}

enum class AsrPressure { NORMAL, ECONOMY, WAIT }
fun asrPressure(r: Resources): AsrPressure {
    // Moderate thermal throttling, low charge, and unknown telemetry are not failures.
    if ((r.thermal ?: 0) >= 4 || (!r.charging && (r.battery ?: 100) <= 3) ||
        (r.freeMiB != null && r.freeMiB < 250)) return AsrPressure.WAIT
    if (r.lowMemory || r.freeMiB == null || r.freeMiB < 1400 || r.thermal == null ||
        r.thermal >= 2 || r.battery == null || (!r.charging && r.battery < 35)) return AsrPressure.ECONOMY
    return AsrPressure.NORMAL
}
