package com.swiffle.app.ui.convert

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ScanDraftStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun processRestartRestoresOrderRotationAndCropThenClearRemovesOnlyDraftPages() {
        val dir = folder.newFolder()
        val source = folder.newFile().apply { writeText("source-one") }
        val first = ScanDraftStore(dir)
        val initial = first.append(first.read(), listOf({ source.inputStream() }, { "source-two".byteInputStream() }))
        val rotated = initial[1].copy(rotationDegrees = 270f)
        val ordered = first.commit(listOf(rotated, initial[0]))
        val replaced = first.replace(ordered, initial[0].id) { "cropped".byteInputStream() }

        val restarted = ScanDraftStore(dir)
        val restored = restarted.read()
        assertEquals(replaced, restored)
        assertEquals(listOf(270f, 0f), restored.map { it.rotationDegrees })
        assertEquals(listOf(initial[1].id, initial[0].id), restored.map { it.id })
        assertArrayEquals("source-two".toByteArray(), restarted.file(restored[0]).readBytes())
        assertArrayEquals("cropped".toByteArray(), restarted.file(restored[1]).readBytes())
        assertFalse(first.file(initial[0]).exists())

        restarted.commit(emptyList())
        assertTrue(ScanDraftStore(dir).read().isEmpty())
        assertTrue(dir.listFiles().orEmpty().none { it.extension == "page" })
        assertEquals("source-one", source.readText())
    }

    @Test fun rejectedBatchLeavesCommittedPagesAndOriginalsUntouched() {
        val dir = folder.newFolder()
        val store = ScanDraftStore(dir, maxPageBytes = 16, maxDraftBytes = 40)
        val original = store.append(store.read(), listOf({ byteArrayOf(1).inputStream() }))
        assertThrows(ScanDraftLimit::class.java) {
            store.append(original, listOf({ byteArrayOf(2).inputStream() }, { ByteArray(18).inputStream() }))
        }
        val restarted = ScanDraftStore(dir)
        assertEquals(original, restarted.read())
        assertEquals(1, dir.listFiles().orEmpty().count { it.extension == "page" })
        assertArrayEquals(byteArrayOf(1), restarted.file(original.single()).readBytes())
    }

    @Test fun unreadableManifestDoesNotCleanPreviouslySavedPages() {
        val dir = folder.newFolder()
        val store = ScanDraftStore(dir)
        val page = store.append(emptyList(), listOf({ byteArrayOf(1).inputStream() })).single()
        dir.resolve("pages.bin").writeBytes(byteArrayOf(1, 2))
        assertThrows(IOException::class.java) { ScanDraftStore(dir).read() }
        assertTrue(store.file(page).exists())
    }

    @Test fun failedRetakeLeavesThePreviousPageAndItsPlaceUntouched() {
        val dir = folder.newFolder()
        val store = ScanDraftStore(dir, maxPageBytes = 8)
        val before = store.append(emptyList(), listOf({ byteArrayOf(1).inputStream() }, { byteArrayOf(2).inputStream() }))
        val second = before[1]
        assertThrows(ScanDraftLimit::class.java) {
            store.replace(before, second.id) { ByteArray(9).inputStream() }
        }
        val restored = ScanDraftStore(dir).read()
        assertEquals(before, restored)
        assertArrayEquals(byteArrayOf(2), store.file(restored[1]).readBytes())
    }
}
