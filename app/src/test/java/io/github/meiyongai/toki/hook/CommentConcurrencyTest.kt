package io.github.meiyongai.toki.subtitle.hook

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class CommentConcurrencyTest {
    @Test fun optInIsRequiredAndCanBeRevokedWhileBusy() {
        val lane = CommentRepository.Lane.TRANSLATION
        val serial = CommentConcurrency()
        assertTrue(serial.acquire(lane))
        assertFalse(serial.acquire(lane))
        serial.release(lane)
        var enabled = false
        val pool = CommentConcurrency { enabled }
        assertEquals(1, pool.limit(lane))
        enabled = true
        repeat(4) { assertTrue(pool.acquire(lane)) }
        enabled = false
        repeat(4) { assertFalse(pool.acquire(lane)); pool.release(lane) }
        assertTrue(pool.acquire(lane))
        pool.release(lane)
    }

    @Test fun sourceMediaAndTranslationUseTheirPublishedCapsOnlyAfterOptIn() {
        val pool=CommentConcurrency { true }
        repeat(4){assertTrue(pool.acquire(CommentRepository.Lane.TRANSLATION))}
        assertFalse(pool.acquire(CommentRepository.Lane.TRANSLATION));assertEquals(4,pool.active(CommentRepository.Lane.TRANSLATION))
        for ((lane, count) in mapOf(CommentRepository.Lane.SOURCE to 3, CommentRepository.Lane.MEDIA to 2)) {
            val serial = CommentConcurrency()
            assertTrue(serial.acquire(lane))
            assertFalse(serial.acquire(lane))
            serial.release(lane)
            repeat(count) { assertTrue(pool.acquire(lane)) }
            assertFalse(pool.acquire(lane))
            repeat(count) { pool.release(lane) }
        }
        repeat(4){pool.release(CommentRepository.Lane.TRANSLATION)};assertEquals(0,pool.active(CommentRepository.Lane.TRANSLATION))
    }
    @Test fun simultaneousAdmissionNeverExceedsFourAndAllSlotsAreReclaimed() {
        val pool=CommentConcurrency { true };val ready=CountDownLatch(20);val start=CountDownLatch(1);val acquired=CountDownLatch(4);val finish=CountDownLatch(1);val peak=AtomicInteger()
        val threads=(0 until 20).map{Thread{
            ready.countDown();start.await()
            if(pool.acquire(CommentRepository.Lane.TRANSLATION)){peak.updateAndGet{old->maxOf(old,pool.active(CommentRepository.Lane.TRANSLATION))};acquired.countDown();finish.await();pool.release(CommentRepository.Lane.TRANSLATION)}
        }.apply{start()}}
        assertTrue(ready.await(3,TimeUnit.SECONDS));start.countDown()
        try{assertTrue(acquired.await(3,TimeUnit.SECONDS));assertEquals(4,pool.active(CommentRepository.Lane.TRANSLATION));assertTrue(peak.get()<=4)}
        finally{finish.countDown();threads.forEach{it.join(3000)}}
        assertEquals(0,pool.active(CommentRepository.Lane.TRANSLATION))
    }
}
