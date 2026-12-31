package com.nexofiles.app.core

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nexofiles.app.service.OperationService
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A copy or move that the system stopped halfway. */
data class Interrupted(val pending: List<String>, val destination: String, val move: Boolean)

/**
 * Runs one disk operation at a time, for the whole process instead of one screen, so that leaving
 * the app does not stop it. State is written on the main thread only.
 */
object OperationHub {
    private const val NOTIFY_AFTER_MS = 800L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var app: Application
    private var job: Job? = null
    @Volatile private var pausedFlag = false

    var status by mutableStateOf<TaskStatus?>(null); private set
    var paused by mutableStateOf(false); private set
    var interrupted by mutableStateOf<Interrupted?>(null); private set
    /** Called on the main thread when any operation ends; set by the visible screen. */
    var listener: ((String) -> Unit)? = null

    private val journal: File get() = File(app.filesDir, "operation.json")
    private val counter: File get() = File(app.filesDir, "operation.done")

    fun attach(application: Application) {
        if (::app.isInitialized && app === application) return
        app = application
        scope.launch {
            interrupted = withContext(Dispatchers.IO) {
                runCatching {
                    val row = JSONObject(journal.readText())
                    val paths = row.getJSONArray("pending")
                    // Items are handled in order, so a counter says which ones are left.
                    val done = runCatching { counter.readText().toInt() }.getOrDefault(0)
                    Interrupted(List(paths.length()) { paths.getString(it) }.drop(done), row.getString("destination"), row.getBoolean("move"))
                }.getOrNull()?.takeIf { it.pending.isNotEmpty() }
            }.takeIf { status == null }
        }
    }
    /** Remember the items of a copy or move before starting it. Call from the operation's own thread. */
    fun record(pending: List<String>, destination: String, move: Boolean) {
        val temp = File(app.filesDir, "operation.json.tmp")
        temp.writeText(JSONObject().put("pending", JSONArray(pending)).put("destination", destination).put("move", move).toString())
        journal.delete(); counter.delete()
        temp.renameTo(journal)
    }
    fun recordDone(count: Int) = counter.writeText(count.toString())
    /** Take an interrupted operation to continue it; its journal stays until the new one replaces it. */
    fun takeInterrupted(): Interrupted? = interrupted.also { interrupted = null }
    fun discardInterrupted() { interrupted = null; if (status == null) journal.delete() }

    fun togglePause() {
        val current = status ?: return
        if (!current.cancellable) return
        paused = !paused; pausedFlag = paused
    }
    fun cancel() { if (status?.cancellable == true) job?.cancel() }

    /** Returns false when another operation is running. */
    fun run(
        label: String, total: Int, cancellable: Boolean = true,
        onEnd: () -> Unit = {}, onFailure: (Exception) -> Boolean = { false },
        success: () -> String = { "Operación completada" },
        action: suspend CoroutineScope.(FileEngine.Progress, () -> Unit) -> Unit
    ): Boolean {
        if (status != null) return false
        status = TaskStatus(label, total = total, cancellable = cancellable)
        paused = false; pausedFlag = false
        val notifier = scope.launch { delay(NOTIFY_AFTER_MS); OperationService.start(app) }
        job = scope.launch {
            var outcome: String? = null
            try {
                withContext(Dispatchers.IO) {
                    val worker = this
                    var bytes = 0L; var count = 0; var last = 0L; var current = ""
                    fun publish(force: Boolean) {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (!force && now - last < 150) return
                        last = now
                        val value = TaskStatus(label, current, bytes, count, total, cancellable)
                        // Child of this operation: a late update can never appear after it ends.
                        worker.launch(Dispatchers.Main) { status = value }
                    }
                    val progress = object : FileEngine.Progress {
                        override fun check() {
                            worker.ensureActive()
                            while (pausedFlag) { Thread.sleep(80); worker.ensureActive() }
                        }
                        override fun advance(n: Long, name: String) { bytes += n; current = name; publish(false) }
                    }
                    action(progress) { count++; publish(true) }
                }
                outcome = success()
            } catch (_: CancellationException) { outcome = "Operación cancelada; los elementos ya completados se conservaron" }
            catch (e: Exception) { if (!onFailure(e)) outcome = "Operación interrumpida: " + (e.message ?: "Error de almacenamiento") }
            finally {
                notifier.cancel()
                withContext(NonCancellable + Dispatchers.IO) { journal.delete() }
                status = null; paused = false; pausedFlag = false
                onEnd()
                listener?.invoke(outcome.orEmpty())
            }
        }
        return true
    }
}
