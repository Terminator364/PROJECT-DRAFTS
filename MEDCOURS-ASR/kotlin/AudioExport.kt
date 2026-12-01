package medcours.core

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object AudioExport {
    private const val MAX_FRAMES_EXPORT = 8L * 3600 * RATE
    private fun checked(s: Segment): Chunk {
        val c = ChunkCodec.read(s.file)
        val h = MessageDigest.getInstance("SHA-256").digest(ChunkCodec.encode(c)).joinToString("") { "%02x".format(it.toInt() and 255) }
        check(h == s.fingerprint && c.start == s.span.a && c.frames.toLong() == s.span.b - s.span.a) { "Source audio modifiée" }
        return c
    }
    fun header(frames: Long): ByteArray {
        require(frames in 1..MAX_FRAMES_EXPORT)
        val size = (frames * 2).toInt()
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(size+36)
            .put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16).putShort(1).putShort(1)
            .putInt(RATE).putInt(RATE*2).putShort(2).putShort(16)
            .put("data".toByteArray(Charsets.US_ASCII)).putInt(size).array()
    }
    fun wav(i: Inspection, out: OutputStream, cancelled: () -> Boolean = { false }) {
        require(i.issues.isEmpty() && i.segments.isNotEmpty()) { "Audio incomplet : utiliser l'archive de récupération" }
        var end=0L
        for(s in i.segments) { require(s.span.a==end); end=s.span.b }
        val h=header(end)
        for(s in i.segments) { check(!cancelled()); checked(s) } // preflight before first output byte
        out.write(h)
        for(s in i.segments) { check(!cancelled()); out.write(checked(s).pcm) }
        out.flush()
    }
    // Valid chunks only, each WAV starts at the original frame offset recorded in its name.
    // Missing/corrupt chunks are never replaced with invented silence.
    fun recoveryZip(i: Inspection, out: OutputStream, cancelled: () -> Boolean = { false }) {
        require(i.segments.isNotEmpty()) { "Aucun audio valide" }
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("RECOVERY.txt"))
            val report = buildString {
                appendLine("MedCours — fragments audio vérifiés, positions en échantillons à 16000 Hz.")
                appendLine("Les lacunes ne sont pas remplacées par du silence. L'archive peut être incomplète.")
                i.issues.forEach { appendLine(it) }
            }
            zip.write(report.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            for(s in i.segments) {
                check(!cancelled()); val c=checked(s)
                zip.putNextEntry(ZipEntry("audio/${s.span.a}-${s.span.b}.wav")); zip.write(header(c.frames.toLong())); zip.write(c.pcm); zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("COMPLETE.txt")); zip.write("Export terminé\n".toByteArray()); zip.closeEntry()
        }
    }
}
