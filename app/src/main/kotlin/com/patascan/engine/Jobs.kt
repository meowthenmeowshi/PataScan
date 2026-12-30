package com.patascan.engine

import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.io.File

/** Files that were made for the person: ready to share, to save on the phone or to open. */
class Outcome(val title: String, val files: List<File>, val mime: String, val note: String? = null, val locked: Boolean = false) {
    val bytes: Long get() = files.sumOf { it.length() }

    /** The phone's printing service takes a single PDF, and none that needs a password. */
    val printable: Boolean get() = mime == "application/pdf" && files.size == 1 && !locked
}

class Message(val text: String, val action: String? = null, val onAction: () -> Unit = {})

/** Runs one long task at a time, shows how far it is, and turns failures into plain words. */
class Jobs(private val scope: CoroutineScope) {

    data class Running(val title: String, val note: String? = null, val fraction: Float? = null)

    /** Handed to the task so that it can report progress. */
    inner class Step internal constructor(private val title: String) {
        fun at(fraction: Float?, note: String? = null) {
            state.value = Running(title, note, fraction?.coerceIn(0f, 1f))
        }
    }

    private val state = MutableStateFlow<Running?>(null)
    val running: StateFlow<Running?> = state

    private val inbox = Channel<Message>(Channel.BUFFERED)
    val messages = inbox.receiveAsFlow()

    val outcome = MutableStateFlow<Outcome?>(null)

    private var job: Job? = null
    private var latest = ""

    /** Waits for the job before it. Asking for the same one twice, as a double tap does, runs it once. */
    fun start(title: String, work: suspend Step.() -> Unit) {
        val before = job?.takeIf { it.isActive }
        if (before != null && latest == title) return
        latest = title
        job = scope.launch(Dispatchers.Main.immediate) {
            before?.join()
            state.value = Running(title)
            try {
                Step(title).work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e("Jobs", title, e)
                say(explain(e))
            } finally {
                state.value = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun say(text: String, action: String? = null, onAction: () -> Unit = {}) {
        inbox.trySend(Message(text, action, onAction))
    }

    companion object {
        fun explain(e: Throwable): String = when {
            e is UserError -> e.message!!
            e is OutOfMemoryError -> "The phone is low on memory. Close other apps and try again."
            generateSequence(e) { it.cause }.any { it is ErrnoException && it.errno == OsConstants.ENOSPC } ->
                "The phone's storage is full. Free some space and try again."
            else -> "That did not work: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}
