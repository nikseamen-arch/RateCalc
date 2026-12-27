package app.ratecal.work

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs the same work one at a time. Calls that were waiting while a newer run started are covered by it
 * and return at once, so a burst of signals costs one or two runs and the last one always sees fresh state.
 */
class Latest {
    private val lock = Mutex()
    private val requested = AtomicLong()
    private var covered = 0L

    suspend fun run(block: suspend () -> Unit) {
        val ticket = requested.incrementAndGet()
        lock.withLock {
            if (covered >= ticket) return
            val upTo = requested.get()
            block()
            covered = upTo
        }
    }

    /** Different work that must not overlap with [run]. */
    suspend fun alone(block: suspend () -> Unit) = lock.withLock { block() }
}
