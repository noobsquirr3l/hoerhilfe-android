package playground.hoerhilfe

import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Rechnet eine Hälfte der Arbeit auf einem zweiten Kern: begin() übergibt ein Häppchen, await() holt es fertig ab. Dazwischen
 * hat der Ton-Thread Zeit für die andere Hälfte. Kostet ein Häppchen Verzögerung, dafür darf jede Hälfte fast 10 ms dauern.
 */
class SecondCore(prepare: () -> Unit = {}, private val work: () -> Unit) : AutoCloseable {
    private val handedOver = Semaphore(0)
    private val finished = Semaphore(0)
    @Volatile private var running = true
    @Volatile private var problem: Throwable? = null
    /** Rechenzeit der letzten Übergabe in Nanosekunden. */
    @Volatile var nanoseconds = 0L
        private set

    private val worker = thread(name = "Hörhilfe-Ton-2") {
        prepare()
        while (true) {
            handedOver.acquireUninterruptibly()
            if (!running) break
            val start = System.nanoTime()
            try {
                work()
            } catch (thrown: Throwable) {
                problem = thrown
            }
            nanoseconds = System.nanoTime() - start
            finished.release()
        }
    }

    fun begin() = handedOver.release()

    fun await() {
        check(finished.tryAcquire(2, TimeUnit.SECONDS)) { "Der zweite Kern antwortet nicht" }
        problem?.let { throw IllegalStateException("Rauschfilter ausgefallen", it) }
    }

    override fun close() {
        running = false
        handedOver.release()
        worker.join(2000)
    }
}
