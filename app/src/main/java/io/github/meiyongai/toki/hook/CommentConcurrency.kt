package io.github.meiyongai.toki.subtitle.hook

import java.util.concurrent.atomic.AtomicInteger

/** Network concurrency is bounded independently of executor queue length. The repository permits one live cursor per video and lane. */
internal class CommentConcurrency(private val translations:Int=4, private val parallel: () -> Boolean = { false }) {
    init { require(translations in 1..8) }
    private val running=CommentRepository.Lane.entries.associateWith{AtomicInteger()}
    fun capacity(lane: CommentRepository.Lane) = when (lane) {
        CommentRepository.Lane.SOURCE -> 3
        CommentRepository.Lane.TRANSLATION -> translations
        CommentRepository.Lane.MEDIA -> 2
    }
    fun limit(lane: CommentRepository.Lane) = if (parallel()) capacity(lane) else 1
    fun acquire(lane:CommentRepository.Lane):Boolean {
        val counter=running.getValue(lane)
        while(true){val value=counter.get();if(value>=limit(lane))return false;if(counter.compareAndSet(value,value+1))return true}
    }
    fun release(lane:CommentRepository.Lane){check(running.getValue(lane).decrementAndGet()>=0)}
    fun active(lane:CommentRepository.Lane)=running.getValue(lane).get()
}
