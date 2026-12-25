package com.chencohensolution.journal

import com.chencohensolution.journal.backup.BackupEngine
import com.chencohensolution.journal.backup.BackupSettings
import com.chencohensolution.journal.backup.EncodedFile
import com.chencohensolution.journal.backup.LedgerEntry
import com.chencohensolution.journal.backup.UploadLedger
import com.chencohensolution.journal.library.GeoPoint
import com.chencohensolution.journal.library.LocalDay
import com.chencohensolution.journal.library.MediaItem
import com.chencohensolution.journal.library.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toPath
import okio.Source
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** What the server is told photos and videos are without their location, while a Talk account is connected. */
class WithoutLocationTest {
    private val server = FakeServer().apply { talk = true }
    private val ledger = UploadLedger(FakeFileSystem(), "/backup".toPath(), testLibraryDatabase(), Dispatchers.Unconfined)
    private val settings = BackupSettings(enabled = true)
    private val haifa = GeoPoint(32.8, 35.0)

    /** Android's files: without its location, a file has its first 8 bytes zeroed ([bare] says otherwise). */
    private class Phone : FakeFiles() {
        override var readsWithoutLocation = true
        val read = mutableListOf<String>()
        var fails = false
        val bare = mutableMapOf<String, ByteArray>()
        fun bareOf(id: String) = bare[id] ?: bytes.getValue(id).copyOf().also { it.fill(0, 0, 8) }

        override fun openWithoutLocation(item: MediaItem): Source? {
            read += item.id
            if (fails) throw okio.IOException("can't read")
            return Buffer().write(bareOf(item.id))
        }

        override suspend fun encodeJxl(item: MediaItem): EncodedFile {
            val jxl = bytes.getValue(item.id).let { it.copyOf(it.size / 2) }
            return EncodedFile("x.jxl", jxl.size.toLong(), sha(jxl), { Buffer().write(jxl.copyOfRange(it.toInt(), jxl.size)) }, {})
        }
    }

    private val phone = Phone()

    private fun TestScope.engine(packJpegs: Boolean = false) =
        BackupEngine(phone, ledger, server, locate = { haifa.takeIf { _ -> it.id.startsWith("here") } }, packJpegs = packJpegs, io = StandardTestDispatcher(testScheduler))

    private fun photo(id: String): MediaItem {
        val bytes = ByteArray(3_000 + id.length) { ((it * 13 + id.hashCode()) % 251 + 1).toByte() }
        phone.bytes[id] = bytes
        return MediaItem(id, MediaType.IMAGE, 1_000, LocalDay(2026, 12, 25), null, 4000, 3000, bytes.size.toLong(), "$id.jpg", modifiedMillis = 1, mimeType = "image/jpeg")
    }

    private fun shaOf(id: String) = sha(phone.bytes.getValue(id))

    @Test
    fun anUploadSaysWhatThePhotoIsWithoutItsLocation() = runTest {
        val items = listOf(photo("here"), photo("nowhere"))
        val engine = engine()
        engine.run(items, settings) {}

        val told = server.requests.getValue(shaOf("here")).withoutLocation!!
        assertEquals(sha(phone.bareOf("here")), told.sha256)
        assertEquals(phone.bytes.getValue("here").size.toLong(), told.size)
        assertNull(server.requests.getValue(shaOf("nowhere")).withoutLocation)
        assertEquals(listOf("here"), phone.read, "a photo without a location is the same for every app")

        val starts = server.starts
        assertEquals(0, engine.tellWithoutLocation(items, settings, 5.minutes))
        assertEquals(starts, server.starts, "both are settled")
    }

    @Test
    fun aJpegSentAsJpegXlSaysItOfTheJpeg() = runTest {
        engine(packJpegs = true).run(listOf(photo("here")), settings) {}
        val request = server.requests.values.single()
        assertEquals("image/jxl", request.mimeType)
        assertEquals(sha(phone.bareOf("here")), request.withoutLocation?.sha256)
    }

    @Test
    fun photosTheServerHasAlreadyAreToldOnce() = runTest {
        val items = listOf(photo("here1"), photo("nowhere"), photo("here2"))
        server.talk = false
        engine().run(items, settings) {}
        assertEquals(0, engine().tellWithoutLocation(items, settings, 5.minutes))
        assertTrue(phone.read.isEmpty(), "nothing is read twice before Talk is connected")

        server.talk = true
        val engine = engine()
        engine.run(items, settings) {}
        assertEquals(0, engine.tellWithoutLocation(items, settings, Duration.ZERO), "out of time: the next run goes on")
        assertEquals(2, engine.tellWithoutLocation(items, settings, 5.minutes))
        assertEquals(mapOf(shaOf("here1") to sha(phone.bareOf("here1")), shaOf("here2") to sha(phone.bareOf("here2"))), server.learned)
        assertEquals(0, engine.tellWithoutLocation(items, settings, 5.minutes))
        assertEquals(listOf("here1", "here2"), phone.read)
        assertEquals(3, server.stored.size, "nothing is sent again")
    }

    @Test
    fun aPhotoThatCantBeReadSoIsStillBackedUpAndTriedAgain() = runTest {
        val items = listOf(photo("here"))
        phone.fails = true
        val engine = engine()
        assertEquals(1, engine.run(items, settings) {}.uploaded)
        assertNull(server.requests.values.single().withoutLocation)
        assertEquals(0, engine.tellWithoutLocation(items, settings, 5.minutes))
        phone.fails = false
        assertEquals(1, engine.tellWithoutLocation(items, settings, 5.minutes))
    }

    @Test
    fun aPhotoThatIsTheSameWithoutItIsntTold() = runTest {
        val items = listOf(photo("here"))
        phone.bare["here"] = phone.bytes.getValue("here")
        val engine = engine()
        engine.run(items, settings) {}
        assertNull(server.requests.values.single().withoutLocation)
        assertEquals(0, engine.tellWithoutLocation(items, settings, 5.minutes))
        assertEquals(1, phone.read.size)
    }

    @Test
    fun aPhotoTheServerLostGoesAgainOnTheNextRun() = runTest {
        val item = photo("here")
        ledger.record(LedgerEntry(item.id, item.sizeBytes!!, item.modifiedMillis, shaOf("here"), uploaded = true))
        val engine = engine()
        engine.run(listOf(item), settings) {}
        assertEquals(0, engine.tellWithoutLocation(listOf(item), settings, 5.minutes))
        assertFalse(ledger.isUploaded(item))
        assertEquals(0, server.starts, "no upload is begun that nobody sends")
        assertEquals(1, engine.run(listOf(item), settings) {}.uploaded)
        assertEquals(sha(phone.bareOf("here")), server.requests.values.single().withoutLocation?.sha256)
    }

    @Test
    fun anIphoneOrAnUnconnectedTalkTellsNothing() = runTest {
        phone.readsWithoutLocation = false
        val items = listOf(photo("here"))
        val engine = engine()
        engine.run(items, settings) {}
        assertEquals(0, engine.tellWithoutLocation(items, settings, 5.minutes))
        assertNull(server.requests.values.single().withoutLocation)
    }
}

private fun sha(bytes: ByteArray) = bytes.toByteString().sha256().hex()
