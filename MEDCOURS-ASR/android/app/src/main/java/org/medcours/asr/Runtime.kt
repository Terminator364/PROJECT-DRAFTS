package org.medcours.asr

import android.content.Context
import android.system.Os
import android.system.OsConstants
import medcours.core.Journal
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean

object RuntimeState {
    val mode = AtomicReference("idle")
    val cancel = AtomicBoolean(false)
    @Volatile var message = "Prêt"
    @Volatile var durationSec = 0L
}
fun syncDirectory(dir: File) {
    val fd = Os.open(dir.absolutePath, OsConstants.O_RDONLY or OsConstants.O_DIRECTORY, 0)
    try { Os.fsync(fd) } finally { Os.close(fd) }
}
fun journal(context: Context) = Journal(File(context.filesDir,"courses"),::syncDirectory)
