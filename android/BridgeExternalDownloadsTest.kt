package com.phlox.tvwebbrowser.activity.main

import android.provider.DocumentsContract
import com.phlox.tvwebbrowser.browser.DownloadItem
import com.phlox.tvwebbrowser.model.Download
import com.phlox.tvwebbrowser.widgets.datedlist.DatedRow
import com.phlox.tvwebbrowser.widgets.datedlist.buildDatedRows
import com.phlox.tvwebbrowser.widgets.datedlist.startOfDay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class BridgeExternalDownloadsTest {
    @Test fun acceptsOnlyExactReadFolder() {
        val provider = "com.android.externalstorage.documents"
        assertTrue(BridgeExternalDownloads.validTree(DocumentsContract.buildTreeDocumentUri(provider, "primary:Download/TV Bridge")))
        assertTrue(BridgeExternalDownloads.validTree(DocumentsContract.buildTreeDocumentUri(provider, "primary:Download")))
        for (id in listOf("primary:", "primary:Download/TV Bridge/sub", "primary:Download/other", "usb:Download/TV Bridge")) {
            assertFalse(BridgeExternalDownloads.validTree(DocumentsContract.buildTreeDocumentUri(provider, id)))
        }
        assertFalse(BridgeExternalDownloads.validTree(DocumentsContract.buildTreeDocumentUri("example.invalid", "primary:Download/TV Bridge")))
        assertFalse(BridgeExternalDownloads.validName("../a.apk"))
        assertTrue(BridgeExternalDownloads.validName("Luncher 1.0.29.apk"))
    }

    @Test fun onlyRootAndExactLegacyDirectCompletedFilesAreVisible() {
        val root = java.nio.file.Files.createTempDirectory("bridge-download-root-test").toFile()
        val outside = java.nio.file.Files.createTempDirectory("bridge-download-other-test").toFile()
        try {
            val legacy = java.io.File(root,"TV Bridge").apply { mkdir() }
            val unrelated = java.io.File(root,"Other").apply { mkdir() }
            val direct = java.io.File(root,"new.apk").apply { writeText("new") }
            val previous = java.io.File(legacy,"old.apk").apply { writeText("old") }
            val nested = java.io.File(unrelated,"not-visible.txt").apply { writeText("private") }
            val partial = java.io.File(root,"new.apk.part").apply { writeText("incomplete") }
            val unrelatedFile = java.io.File(outside,"private.txt").apply { writeText("private") }
            assertTrue(BridgeDownloadLocation.directFile(root,BridgeDownloadLocation.rootRelative,direct))
            assertTrue(BridgeDownloadLocation.directFile(root,BridgeDownloadLocation.legacyRelative,previous))
            assertFalse(BridgeDownloadLocation.directFile(root,BridgeDownloadLocation.rootRelative,previous))
            assertFalse(BridgeDownloadLocation.directFile(root,BridgeDownloadLocation.rootRelative,nested))
            assertFalse(BridgeDownloadLocation.directFile(root,BridgeDownloadLocation.rootRelative,partial))
            assertFalse(BridgeDownloadLocation.directFile(root,BridgeDownloadLocation.rootRelative,unrelatedFile))
            assertFalse(BridgeDownloadLocation.directFile(root,BridgeDownloadLocation.rootRelative,unrelated))
            for (name in listOf(".hidden", "movie.tmp","file.partial","a.crdownload","a.aria2","../x")) {
                assertFalse(BridgeDownloadLocation.visibleName(name))
            }
            assertTrue(BridgeDownloadLocation.visibleName("Luncher 1.0.32.apk"))
            assertTrue(BridgeDownloadLocation.permittedRelative("Download/"))
            assertTrue(BridgeDownloadLocation.permittedRelative("Download/TV Bridge/"))
            assertFalse(BridgeDownloadLocation.permittedRelative("Download/Other/"))
            assertFalse(BridgeDownloadLocation.permittedRelative("Download/TV Bridge/sub/"))
            val symlink = java.io.File(root,"link.txt")
            runCatching { java.nio.file.Files.createSymbolicLink(symlink.toPath(),unrelatedFile.toPath()) }
                .onSuccess { assertFalse(BridgeDownloadLocation.directFile(root,BridgeDownloadLocation.rootRelative,symlink)) }
        } finally {
            // Remove the exact link before walking the isolated test directory.
            java.io.File(root,"link.txt").delete()
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test fun mergePreservesAllHistoryAndNeverDuplicatesExactDocument() {
        fun item(id: Long, uri: String, status: Int = Download.Status.DONE, time: Long = 1L) =
            DownloadItem(id, time, "file.apk", uri, "sent:folder", 100L, 100L, status)
        val completed = item(2, "content://external/one")
        val active = item(3, "content://external/two", Download.Status.IN_PROGRESS)
        val history = listOf(completed, active)
        val duplicates = item(-1, completed.filepath)
        val external = item(-2, "content://external/another", time = 10L)
        assertEquals(listOf(active, external, completed), BridgeExternalDownloads.merge(history, listOf(duplicates, external, external)))
        assertTrue(BridgeExternalDownloads.external(external))
        assertFalse(BridgeExternalDownloads.external(active))
    }
    @Test fun verifiedSnapshotKeepsOnlyExistingFilesAndActiveTransfers() {
        val old = DownloadItem(3,10,"deleted.apk","content://media/external/downloads/3","sent:ChatGPT",100L,100L,Download.Status.DONE)
        val live = old.copy(id=4,filepath="content://media/external/downloads/4",filename="new.apk")
        val active = live.copy(id=6,filepath="partial",status=Download.Status.IN_PROGRESS)
        val cancelled = live.copy(id=7,filepath="cancelled",status=Download.Status.CANCELLED)
        val local = live.copy(id=-5,filepath="/sdcard/Download/external.apk",filename="external.apk")
        val history = listOf(old,live,active,cancelled)
        val snapshot = DownloadFolderPresentation(listOf(local),setOf(live.id to live.filepath))
        val visible=BridgeExternalDownloads.verifiedRows(history,snapshot)
        assertEquals(setOf(4L,6L,-5L),visible.map { it.id }.toSet())
        assertEquals(4,history.size) // No deletion or mutation of the historical DB records.
        assertEquals(6L,visible.first().id)
        assertFalse(BridgeExternalDownloads.verifiedRows(listOf(live.copy(filepath="changed")),snapshot).any { it.id==live.id })
    }

    @Test fun proactivePublicationKeepsFileAndVerifiedIdentitiesTogether() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        var available=setOf(2L to "/sdcard/Download/a.apk")
        var signal:(()->Unit)?=null
        val controller=ForegroundFolderSnapshot(this,io,reader={ changed ->
            signal=changed
            FolderRead(emptyList(),availableHistory=available)
        },debounceMs=20)
        controller.resume()
        runCurrent()
        assertEquals(available,controller.presentation.value?.availableHistory)
        available=emptySet()
        signal!!.invoke() // FILE DELETE event (not opening Downloads).
        advanceTimeBy(20)
        runCurrent()
        assertTrue(controller.presentation.value?.availableHistory?.isEmpty()==true)
        controller.pause()
        assertNull(controller.presentation.value)
    }

    @Test fun mergedHistoryCoalescesSharedDateHeaders() {
        val today = startOfDay(System.currentTimeMillis())
        val yesterday = startOfDay(today - 1)
        fun item(id: Long, time: Long, status: Int = Download.Status.DONE) =
            DownloadItem(id, time, "file$id.apk", "content://external/$id", "sent:folder", 100L, 100L, status)
        val active = item(3, today + 30, Download.Status.IN_PROGRESS)
        val history = listOf(active, item(2, today + 20), item(1, yesterday + 20))
        val external = listOf(item(-2, today + 10), item(-3, today + 40), item(-1, yesterday + 10))
        val merged = BridgeExternalDownloads.merge(history, external)
        val dated = buildDatedRows(merged, { it.isActive }, { it.time })
        assertEquals(listOf(DatedRow.PINNED_GROUP, today, yesterday),
            dated.filterIsInstance<DatedRow.Header>().map { it.day })
        assertEquals(listOf(3L, -3L, 2L, -2L, 1L, -1L),
            dated.filterIsInstance<DatedRow.Item<DownloadItem>>().map { it.value.id })
    }
    private fun external(id: Long) =
        DownloadItem(id, -id, "local$id.apk", "content://external/$id", "sent:folder", 100L, 100L, Download.Status.DONE)

    @Test fun foregroundPrewarmsAndOnlyObserverEventsRefreshUntilPause() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val signals = mutableListOf<() -> Unit>()
        var current = listOf(external(-1))
        var reads = 0
        var disposed = 0
        val controller = ForegroundFolderSnapshot(this, io, reader = { signal ->
            reads++
            signals += signal
            FolderRead(current) { disposed++ }
        }, debounceMs = 20)
        controller.resume()
        assertNull(controller.rows.value)
        runCurrent()
        assertEquals(listOf(external(-1)), controller.rows.value)
        assertEquals(1, reads)
        // No Downloads screen has to be opened to receive changes.
        current = listOf(external(-1), external(-2))
        signals.last()()
        signals.last()()
        runCurrent()
        advanceTimeBy(20)
        runCurrent()
        assertEquals(current, controller.rows.value)
        assertEquals(2, reads)
        assertEquals(1, disposed) // old cursor closed only after fresh snapshot
        // A stale callback from the replaced cursor cannot trigger another scan.
        signals.first()()
        runCurrent()
        advanceTimeBy(40)
        runCurrent()
        assertEquals(2, reads)
        controller.pause()
        assertNull(controller.rows.value)
        assertEquals(2, disposed)
        signals.last()()
        current = listOf(external(-3))
        runCurrent()
        advanceTimeBy(40)
        runCurrent()
        assertEquals(2, reads)
        controller.resume()
        runCurrent()
        assertEquals(current, controller.rows.value)
        assertEquals(3, reads)
        controller.pause()
        assertEquals(3, disposed)
    }

    @Test fun refreshKeepsSnapshotAndDirtyEventDuringReadGetsOneCatchup() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val signals = mutableListOf<() -> Unit>()
        val unblock = CompletableDeferred<Unit>()
        var count = 0
        var disposed = 0
        val controller = ForegroundFolderSnapshot(this, io, reader = { signal ->
            count++
            val index = count
            signals += signal
            if (index == 2) unblock.await()
            FolderRead(listOf(external(-index.toLong()))) { disposed++ }
        }, debounceMs = 20)
        controller.resume()
        runCurrent()
        assertEquals(listOf(external(-1)), controller.rows.value)
        controller.refresh()
        runCurrent()
        assertEquals(2, count)
        assertEquals(listOf(external(-1)), controller.rows.value)
        signals[0]()
        signals[1]()
        runCurrent()
        unblock.complete(Unit)
        runCurrent()
        assertEquals(listOf(external(-2)), controller.rows.value)
        assertEquals(1, disposed)
        advanceTimeBy(20)
        runCurrent()
        assertEquals(3, count)
        assertEquals(listOf(external(-3)), controller.rows.value)
        controller.pause()
        assertEquals(3, disposed)
    }

    @Test fun noGrantCancelAndFailedOrStuckFirstReadNeverHoldInitialListForever() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val stalled = CompletableDeferred<Unit>()
        var count = 0
        var errors = 0
        val snapshots = mutableListOf<FolderRead>()
        val controller = ForegroundFolderSnapshot(this, io, reader = {
            count++
            if (count == 1) throw IllegalStateException("fake provider failure")
            stalled.await()
            FolderRead(listOf(external(-1)))
        }, onError = { errors++ }, onSnapshot = { snapshots += it }, initialDeadlineMs = 50L)
        controller.resume(readNow = false) // waiting for permission; no read
        runCurrent()
        assertEquals(0, count)
        assertNull(controller.rows.value)
        controller.noPermission()
        assertEquals(emptyList<DownloadItem>(), controller.rows.value)
        controller.awaitPermission()
        controller.refresh()
        runCurrent()
        assertEquals(1, count)
        assertEquals(1, errors)
        assertEquals(1, snapshots.size) // only the explicit noPermission, not the failed scan
        assertFalse(snapshots.single().hasFolder)
        assertEquals(emptyList<DownloadItem>(), controller.rows.value)
        controller.pause()
        controller.resume()
        runCurrent()
        assertNull(controller.rows.value)
        advanceTimeBy(50)
        runCurrent()
        assertEquals(1, snapshots.size) // the read deadline is not a new baseline
        assertEquals(emptyList<DownloadItem>(), controller.rows.value)
        controller.pause() // cancels blocked read
        stalled.complete(Unit)
        runCurrent()
        assertNull(controller.rows.value)
    }
    @Test fun completedArrivalIndicatorBaselineAndOpeningAndDisplayedRows() {
        val tracker = DownloadArrivalIndicator()
        val old = external(-1)
        val native = external(1)
        val active = external(2).copy(status = Download.Status.IN_PROGRESS)
        tracker.history(listOf(native, active))
        tracker.folder(listOf(old), granted = true)
        assertFalse(tracker.unread)
        tracker.history(listOf(native, active.copy(bytesReceived = 50)))
        assertFalse(tracker.unread)
        tracker.history(listOf(native, active.copy(status = Download.Status.DONE)))
        assertTrue(tracker.unread)
        tracker.opened()
        assertFalse(tracker.unread)
        val arrival = external(-2)
        tracker.folder(listOf(old, arrival), granted = true)
        assertTrue(tracker.unread)
        tracker.rendered(listOf(arrival))
        assertFalse(tracker.unread)
        tracker.closed()
        // A new file since the previous foreground result is new, but the same row
        // on every scan is not. No model progress or observer duplicate re-alerts.
        tracker.folder(listOf(old, arrival, external(-3)), granted = true)
        assertTrue(tracker.unread)
        tracker.opened()
        tracker.folder(listOf(old, arrival, external(-3)), granted = true)
        assertFalse(tracker.unread)
    }

    @Test fun coldRestartDetectsFilesReceivedWhileClosedAndKeepsUnreadUntilOpened() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("test_arrival_restart", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = DownloadArrivalStore(prefs)
        val first = DownloadArrivalIndicator(store.read())
        first.history(listOf(external(1)))
        first.folder(listOf(external(-1)), granted = true)
        assertFalse(first.unread)
        store.save(first.state())
        val restarted = DownloadArrivalIndicator(DownloadArrivalStore(prefs).read())
        restarted.history(listOf(external(1)))
        restarted.folder(listOf(external(-1), external(-2)), granted = true)
        assertTrue(restarted.unread)
        store.save(restarted.state())
        val again = DownloadArrivalIndicator(DownloadArrivalStore(prefs).read())
        again.folder(listOf(external(-1), external(-2)), granted = true)
        assertTrue(again.unread)
        again.opened()
        store.save(again.state())
        val seen = DownloadArrivalIndicator(DownloadArrivalStore(prefs).read())
        seen.folder(listOf(external(-1), external(-2)), granted = true)
        assertFalse(seen.unread)
        seen.folder(listOf(external(-1), external(-2), external(-3)), granted = true)
        assertTrue(seen.unread)
        store.save(seen.state())
        val removed = DownloadArrivalIndicator(DownloadArrivalStore(prefs).read())
        removed.folder(listOf(external(-1), external(-2)), granted = true)
        assertFalse(removed.unread)
    }

    @Test fun persistedEmptyAndNeverReadBaselinesRemainDistinct() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("test_arrival_empty", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = DownloadArrivalStore(prefs)
        assertNull(store.read().external)
        val first = DownloadArrivalIndicator(store.read())
        first.folder(emptyList(), granted = true)
        store.save(first.state())
        assertEquals(emptySet<Long>(), store.read().external)
        val next = DownloadArrivalIndicator(store.read())
        next.folder(listOf(external(-1)), granted = true)
        assertTrue(next.unread)
    }

    @Test fun initialNoGrantAndFirstGrantedFolderDoNotAdvertiseHistoryAsNew() {
        val tracker = DownloadArrivalIndicator()
        tracker.folder(emptyList(), granted = false)
        tracker.history(emptyList())
        tracker.folder(listOf(external(-1), external(-2)), granted = true)
        assertFalse(tracker.unread)
        tracker.folder(listOf(external(-1), external(-2), external(-3)), granted = true)
        assertTrue(tracker.unread)
        tracker.folder(emptyList(), granted = false)
        assertFalse(tracker.unread)
        tracker.folder(listOf(external(-10)), granted = true)
        assertFalse(tracker.unread)
        // A previously existing file hidden by its native history row is not new
        // when the browser record is removed.
        tracker.folder(listOf(external(-10)), granted = true, physicalIds = setOf(-10L, -11L))
        tracker.folder(listOf(external(-10), external(-11)), granted = true, physicalIds = setOf(-10L, -11L))
        assertFalse(tracker.unread)
    }
}
