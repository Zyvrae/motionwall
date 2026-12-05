package com.motionwall

import com.motionwall.wallpaper.Scheduler

/** Virtual-time scheduler for tests: [advanceTo] runs everything due, in time order. */
class FakeScheduler : Scheduler {
    var now = 0L
    private val queue = mutableListOf<Pair<Long, Runnable>>()
    val pending get() = queue.size
    override fun post(delayMs: Long, task: Runnable) { queue += (now + delayMs) to task }
    override fun cancel(task: Runnable) { queue.removeAll { it.second === task } }
    fun advanceBy(ms: Long) = advanceTo(now + ms)
    fun advanceTo(t: Long) {
        while (true) {
            val next = queue.filter { it.first <= t }.minByOrNull { it.first } ?: break
            queue.remove(next)
            now = next.first
            next.second.run()
        }
        now = t
    }
}
