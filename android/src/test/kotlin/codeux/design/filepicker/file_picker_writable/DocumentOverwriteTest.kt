package codeux.design.filepicker.file_picker_writable

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

class DocumentOverwriteTest {
  private lateinit var file: File
  private lateinit var raf: RandomAccessFile
  private lateinit var channel: FileChannel

  private fun bytes(length: Int, seed: Int) = ByteArray(length) { ((it * 31 + seed) and 0xff).toByte() }

  private fun overwrite(
    source: InputStream,
    expected: Long,
    reserve: (Long) -> Unit = {},
    sync: () -> Unit = { channel.force(true) }
  ) = DocumentOverwrite.overwrite(channel, source, expected, reserve, sync)

  @Before
  fun setUp() {
    file = File.createTempFile("overwrite", ".bin")
    raf = RandomAccessFile(file, "rw")
    channel = raf.channel
  }

  @After
  fun tearDown() {
    raf.close()
    file.delete()
  }

  private fun seed(content: ByteArray) {
    file.writeBytes(content)
  }

  @Test
  fun shorterContentReplacesLongerExactly() {
    seed(bytes(300_000, 1))
    val next = bytes(70_001, 2)
    assertEquals(70_001L, overwrite(ByteArrayInputStream(next), next.size.toLong()))
    assertArrayEquals(next, file.readBytes())
  }

  @Test
  fun longerContentReplacesShorterExactly() {
    seed(bytes(1_000, 1))
    val next = bytes(200_003, 2)
    overwrite(ByteArrayInputStream(next), next.size.toLong())
    assertArrayEquals(next, file.readBytes())
  }

  @Test
  fun emptyContentEmptiesTheFile() {
    seed(bytes(5_000, 1))
    overwrite(ByteArrayInputStream(ByteArray(0)), 0)
    assertEquals(0L, file.length())
  }

  @Test
  fun aFailedReservationLeavesTheOldContentWhole() {
    val old = bytes(10_000, 1)
    seed(old)
    try {
      overwrite(ByteArrayInputStream(bytes(50_000, 2)), 50_000, reserve = {
        // A reservation that grew the file part way, then ran out.
        channel.write(java.nio.ByteBuffer.wrap(ByteArray(4_096)), 10_000)
        throw IOException("ENOSPC")
      })
      fail("expected the reservation's failure")
    } catch (e: IOException) {
      assertEquals("ENOSPC", e.message)
    }
    assertArrayEquals(old, file.readBytes())
  }

  @Test
  fun theReservationSeesTheExpectedLengthBeforeAnyByteChanges() {
    val old = bytes(10_000, 1)
    seed(old)
    var seen: Long? = null
    overwrite(ByteArrayInputStream(bytes(20_000, 2)), 20_000, reserve = {
      seen = it
      assertArrayEquals(old, file.readBytes())
    })
    assertEquals(20_000L, seen)
  }

  /** The source dies part way: the process killed mid-copy, as far as the file can tell. */
  @Test
  fun anInterruptedWriteNeverLeavesTheFileShorterThanItWas() {
    val old = bytes(300_000, 1)
    seed(old)
    val next = bytes(250_000, 2)
    val sizes = mutableListOf<Long>()
    val dying = object : InputStream() {
      var offset = 0
      override fun read(): Int = throw UnsupportedOperationException()
      override fun read(b: ByteArray, off: Int, len: Int): Int {
        sizes += channel.size()
        if (offset >= 100_000) throw IOException("killed")
        val n = minOf(len, 10_000)
        System.arraycopy(next, offset, b, off, n)
        offset += n
        return n
      }
    }
    try {
      overwrite(dying, next.size.toLong())
      fail("expected the source's failure")
    } catch (e: IOException) {
      assertEquals("killed", e.message)
    }
    assertTrue("sizes seen: $sizes", sizes.all { it >= old.size })
    val after = file.readBytes()
    assertEquals(old.size, after.size)
    assertArrayEquals(next.copyOfRange(0, 100_000), after.copyOfRange(0, 100_000))
    assertArrayEquals(old.copyOfRange(100_000, old.size), after.copyOfRange(100_000, old.size))
  }

  @Test
  fun theNewBytesAreSyncedBeforeTheOldTailIsCut() {
    seed(bytes(100_000, 1))
    val next = bytes(40_000, 2)
    val atSync = mutableListOf<Pair<Long, ByteArray>>()
    overwrite(ByteArrayInputStream(next), next.size.toLong(), sync = {
      channel.force(true)
      atSync += channel.size() to file.readBytes().copyOfRange(0, next.size)
    })
    assertEquals(listOf(100_000L, 40_000L), atSync.map { it.first })
    // At the first sync the whole new content is in place, the tail still old.
    assertArrayEquals(next, atSync.first().second)
    assertArrayEquals(next, file.readBytes())
  }

  @Test
  fun noTruncationWhenTheFileDidNotShrink() {
    seed(bytes(1_000, 1))
    val next = bytes(1_000, 2)
    var syncs = 0
    overwrite(ByteArrayInputStream(next), 1_000, sync = { syncs++ })
    assertEquals(1, syncs)
    assertArrayEquals(next, file.readBytes())
  }

  @Test
  fun theFileEndsWhereTheSourceEndedNotWhereItWasExpectedTo() {
    seed(bytes(10_000, 1))
    val next = bytes(3_000, 2)
    assertEquals(3_000L, overwrite(ByteArrayInputStream(next), 5_000))
    assertArrayEquals(next, file.readBytes())
  }
}
