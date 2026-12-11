package com.falah.gametranslator

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class LatestOnlyExecutor {
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LatestTranslateWorker").apply { isDaemon = true }
    }
    private val pendingTask = AtomicReference<Runnable?>(null)
    private val workerActive = AtomicBoolean(false)

    fun submitLatest(task: () -> Unit) {
        pendingTask.set(Runnable { task() })
        if (workerActive.compareAndSet(false, true)) {
            worker.execute {
                try {
                    while (true) {
                        val next = pendingTask.getAndSet(null) ?: break
                        next.run()
                    }
                } finally {
                    workerActive.set(false)
                    if (pendingTask.get() != null) {
                        submitLatestNoop()
                    }
                }
            }
        }
    }

    fun shutdown() {
        pendingTask.set(null)
        worker.shutdownNow()
    }

    private fun submitLatestNoop() {
        if (pendingTask.get() != null && workerActive.compareAndSet(false, true)) {
            worker.execute {
                try {
                    while (true) {
                        val next = pendingTask.getAndSet(null) ?: break
                        next.run()
                    }
                } finally {
                    workerActive.set(false)
                }
            }
        }
    }
}
