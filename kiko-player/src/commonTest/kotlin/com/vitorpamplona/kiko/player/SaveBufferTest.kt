/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.kiko.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** When [SaveBuffer] writes, on virtual time: a save goes out at once, a stream of them once a second. */
@OptIn(ExperimentalCoroutinesApi::class)
class SaveBufferTest {
    private class RecordingStore : KikoSaveStore {
        val writes = ArrayList<Map<String, Int>>()

        override suspend fun loadAll(): Map<String, IntArray> = emptyMap()

        override suspend fun save(saves: Map<String, IntArray>) {
            writes.add(saves.mapValues { it.value[0] })
        }
    }

    private fun values(first: Int) = IntArray(KikoSaveStore.VALUES).also { it[0] = first }

    @Test
    fun aSaveIsWrittenAtOnce() =
        runTest {
            val store = RecordingStore()
            val saves = SaveBuffer(store, CoroutineScope(StandardTestDispatcher(testScheduler)))
            saves.save("game", values(1))
            runCurrent()
            assertEquals(listOf(mapOf("game" to 1)), store.writes)
        }

    @Test
    fun savesEveryFrameAreWrittenOnceASecond() =
        runTest {
            val store = RecordingStore()
            val saves = SaveBuffer(store, CoroutineScope(StandardTestDispatcher(testScheduler)))
            saves.save("game", values(1))
            runCurrent()
            // Thirty frames inside the next second: held back, then written as the last one.
            for (frame in 2..31) saves.save("game", values(frame))
            advanceTimeBy(500.milliseconds)
            runCurrent()
            assertEquals(1, store.writes.size)
            advanceTimeBy(1.seconds)
            runCurrent()
            assertEquals(listOf(mapOf("game" to 1), mapOf("game" to 31)), store.writes)
        }

    @Test
    fun flushWritesWhatIsHeldBack() =
        runTest {
            val store = RecordingStore()
            val saves = SaveBuffer(store, CoroutineScope(StandardTestDispatcher(testScheduler)))
            saves.save("game", values(1))
            runCurrent()
            saves.save("game", values(2))
            saves.flush()
            runCurrent()
            assertEquals(listOf(mapOf("game" to 1), mapOf("game" to 2)), store.writes)
        }

    @Test
    fun aSaveMadeWhileTheLastOneIsBeingWrittenIsWrittenToo() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val writes = ArrayList<Map<String, Int>>()
            val slowStore =
                object : KikoSaveStore {
                    override suspend fun loadAll(): Map<String, IntArray> = emptyMap()

                    override suspend fun save(saves: Map<String, IntArray>) {
                        if (writes.isEmpty()) gate.await()
                        writes.add(saves.mapValues { it.value[0] })
                    }
                }
            val saves = SaveBuffer(slowStore, CoroutineScope(StandardTestDispatcher(testScheduler)))
            saves.save("game", values(1))
            runCurrent()
            // The first write is under way (a slow disk) when the game saves again.
            saves.save("game", values(2))
            gate.complete(Unit)
            advanceTimeBy(2.seconds)
            runCurrent()
            assertEquals(listOf(mapOf("game" to 1), mapOf("game" to 2)), writes)
        }

    @Test
    fun aCartCannotFillTheStoreWithNewIds() =
        runTest {
            val store = RecordingStore()
            val saves = SaveBuffer(store, CoroutineScope(StandardTestDispatcher(testScheduler)))
            for (i in 0 until 100) saves.save("id$i", values(i))
            saves.flush()
            runCurrent()
            assertEquals(
                8,
                store.writes
                    .flatMap { it.keys }
                    .toSet()
                    .size,
            )
            assertNull(saves.get("id8"))
        }

    @Test
    fun withoutAStoreSavesLastAsLongAsThePlayer() =
        runTest {
            val saves = SaveBuffer(null, CoroutineScope(StandardTestDispatcher(testScheduler)))
            saves.save("game", values(7))
            assertEquals(7, saves.get("game")?.get(0))
        }

    /** Fails its first [failures] writes, as a file another program holds open on Windows does. */
    private class FailingStore(
        var failures: Int,
    ) : KikoSaveStore {
        val writes = ArrayList<Map<String, Int>>()
        var attempts = 0

        override suspend fun loadAll(): Map<String, IntArray> = emptyMap()

        override suspend fun save(saves: Map<String, IntArray>) {
            attempts++
            if (failures > 0) {
                failures--
                throw IllegalStateException("the file is in use")
            }
            writes.add(saves.mapValues { it.value[0] })
        }
    }

    @Test
    fun aFailedWriteIsRetriedUntilItLands() =
        runTest {
            val store = FailingStore(failures = 2)
            val saves = SaveBuffer(store, CoroutineScope(StandardTestDispatcher(testScheduler)))
            saves.save("game", values(1))
            runCurrent()
            assertEquals(1, store.attempts)
            // Retried after 2 s, then 4 s, with no new save to wake the writer. On virtual time each
            // retry also waits out the writer's 1 s spacing, which reads the real clock.
            advanceTimeBy(3.5.seconds)
            runCurrent()
            assertEquals(2, store.attempts)
            advanceTimeBy(5.seconds)
            runCurrent()
            assertEquals(listOf(mapOf("game" to 1)), store.writes)
            // The writer is still alive: the next save goes out too.
            saves.save("game", values(2))
            advanceTimeBy(1.5.seconds)
            runCurrent()
            assertEquals(listOf(mapOf("game" to 1), mapOf("game" to 2)), store.writes)
        }

    @Test
    fun aSaveMadeAfterAFailureWinsOverTheFailedOne() =
        runTest {
            val store = FailingStore(failures = 1)
            val saves = SaveBuffer(store, CoroutineScope(StandardTestDispatcher(testScheduler)))
            saves.save("game", values(1))
            saves.save("other", values(5))
            runCurrent()
            saves.save("game", values(2))
            advanceTimeBy(3.seconds)
            runCurrent()
            assertEquals(listOf(mapOf("game" to 2, "other" to 5)), store.writes)
        }

    @Test
    fun aFailedFlushKeepsItsBatchAndThrowsNothing() =
        runTest {
            val store = FailingStore(failures = 1)
            val saves = SaveBuffer(store, CoroutineScope(StandardTestDispatcher(testScheduler)))
            saves.save("game", values(1))
            saves.close().also { runCurrent() }.let { assertFalse(it.isCancelled) }
            // The writer wrote first and failed; close's flush found the batch put back and wrote it.
            assertEquals(listOf(mapOf("game" to 1)), store.writes)
        }
}
