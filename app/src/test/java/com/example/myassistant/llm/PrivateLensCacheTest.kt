package com.example.myassistant.llm

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrivateLensCacheTest {
    @get:Rule val folder = TemporaryFolder()

    private fun cached(): File = PrivateLensEngine.writeImageCache(folder.root, "fixture_", ".img") {
        it.write(42)
        true
    }

    @Test fun failedWritesDoNotLeavePartialFilesOrDeleteOtherImages() {
        val retained = cached()
        for (mode in listOf("empty", "false", "throw", "cancel")) {
            val failure = runCatching {
                PrivateLensEngine.writeImageCache(folder.root, "fixture_", ".img") { output ->
                    if (mode != "empty") output.write(42)
                    when (mode) {
                        "throw" -> throw IOException("fixture")
                        "cancel" -> throw CancellationException("fixture")
                        else -> mode != "false"
                    }
                }
            }.exceptionOrNull()
            if (mode == "cancel") assertTrue(failure is CancellationException)
            else assertTrue(failure is IOException)
            assertEquals(listOf(retained), retained.parentFile!!.listFiles()!!.toList())
        }
    }

    @Test fun cancelledIoReturnDoesNotHandOffOrOrphanTheImage() = runBlocking {
        val created = CompletableDeferred<File>()
        val child = launch {
            val caller = currentCoroutineContext().job
            PrivateLensEngine.withCachedImage(prepare = {
                val file = cached()
                created.complete(file)
                caller.cancel()
                file to "fixture"
            }) { _, _ -> error("Cancelled caller must not start inference") }
        }
        child.join()
        assertTrue(child.isCancelled)
        assertFalse(created.await().exists())
    }

    @Test fun cancellationDuringAnalysisCleansOnlyTheOwnedFile() = runBlocking {
        val retained = cached()
        val ready = CompletableDeferred<File>()
        val child = launch {
            PrivateLensEngine.withCachedImage(prepare = { cached() to "fixture" }) { file, _ ->
                ready.complete(file)
                awaitCancellation()
            }
        }
        val file = ready.await()
        assertTrue(file.isFile)
        child.cancelAndJoin()
        assertFalse(file.exists())
        assertTrue(retained.exists())
    }

    @Test fun successfulAnalysisReturnsResultAndRemovesItsTemporaryImage() = runBlocking {
        val file = cached()
        val expected = LensResult.Ok("done", "", LensMode.IMAGE_VISION, "fixture")
        val result = PrivateLensEngine.withCachedImage(prepare = { file to "fixture" }) { image, title ->
            assertTrue(image.isFile)
            assertEquals("fixture", title)
            expected
        }
        assertEquals(expected, result)
        assertFalse(file.exists())
    }

    @Test fun setupAndInferenceErrorsDoNotExposeNativeDetails() = runBlocking {
        val marker = "PRIVATE-FAKE-RECEIPT-921"
        val prepare = PrivateLensEngine.withCachedImage(prepare = { throw IOException(marker) }) { _, _ ->
            error("A failed preparation must not reach inference")
        } as LensResult.Error
        assertFalse(prepare.message.contains(marker))
        assertTrue(prepare.message.contains("storage"))
        val runtime = PrivateLensEngine.classifyLensFailure(marker) as LensResult.Error
        assertFalse(runtime.message.contains(marker))
        assertTrue(runtime.message.contains("Try"))
    }

    @Test fun cancelledScanDoesNotRenderTheNextPage() = runBlocking {
        val visited = mutableListOf<Int>()
        val child = launch {
            PrivateLensEngine.scanPdfPages("fixture", pageCount = 3, pageLimit = 3) { index ->
                visited += index
                currentCoroutineContext().job.cancel()
                LensResult.Ok("done", "", LensMode.PDF_VISION, "fixture")
            }
        }
        child.join()
        assertTrue(child.isCancelled)
        assertEquals(listOf(0), visited)
    }
}
