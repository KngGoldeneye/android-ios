package com.liquidos.launcher.core

import java.util.ArrayDeque
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * One small process-wide thread pool for all background work (icons, blur, weather, calendar,
 * contacts search, thumbnails). It replaces a dedicated single-thread executor per class: threads
 * are only created on demand, are daemon threads, and exit after [IDLE_SECONDS] of inactivity, so an
 * idle launcher holds no worker threads (and their stacks) on a 1 GB phone.
 *
 * Use [serial] where tasks of one owner must keep their order (the old single-thread behaviour);
 * serial queues share the same pool instead of owning threads.
 */
object Background {
    private const val IDLE_SECONDS = 20L
    private val ids = AtomicInteger()

    /** 2 threads is plenty for a 4-core phone; bigger devices get a third for parallel decoding. */
    private val threads = if (Runtime.getRuntime().availableProcessors() > 4) 3 else 2

    private val pool = ThreadPoolExecutor(threads, threads, IDLE_SECONDS, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, "liquid-bg-" + ids.incrementAndGet()).apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }.apply { allowCoreThreadTimeOut(true) }

    /** Unordered tasks that may run in parallel. */
    val io: Executor get() = pool

    /** A FIFO queue that runs one task at a time on the shared pool. Cheap: holds no thread of its own. */
    fun serial(): Executor = SerialExecutor(pool)

    /** Drops queued work and stops the pool; only needed when the process is being torn down. */
    fun shutdown() { pool.shutdownNow() }

    private class SerialExecutor(private val pool: Executor) : Executor {
        private val tasks = ArrayDeque<Runnable>()
        private var active: Runnable? = null

        @Synchronized override fun execute(r: Runnable) {
            tasks.add(Runnable { try { r.run() } finally { next() } })
            if (active == null) next()
        }

        @Synchronized private fun next() {
            active = tasks.poll()
            active?.let { pool.execute(it) }
        }
    }
}
