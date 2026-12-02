package codeux.design.filepicker.file_picker_writable

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Replaces the bytes of an existing regular file in place, without the file
 * ever passing through empty: the save path of `writeFileWithIdentifier`
 * on a descriptor opened `"rw"`.
 *
 * SAF has no temp-file-and-rename for a single picked document, and `"wt"`
 * truncates at open: a process killed or a disk that fills up mid-copy then
 * leaves the document empty or cut short. Here the old bytes stay until the
 * new ones are on storage:
 *
 * 1. [reserve] the new length first, so a full disk fails before any byte
 *    changes (the file is put back to its old length if the reservation
 *    grew it and then failed);
 * 2. write the new bytes from offset 0, over the old ones;
 * 3. [sync], then cut the old tail off, then [sync] again.
 *
 * The file is never shorter than `min(old, new)` and never shorter than
 * the old length before step 3. What this cannot do is make the overwrite
 * atomic: a process killed during step 2 leaves the new bytes' head over
 * the old bytes' tail. Pure JVM, so the ordering is unit-tested on a real
 * file.
 */
object DocumentOverwrite {
  private const val CHUNK = 1 shl 16

  /**
   * Overwrites [channel]'s file with all of [source] and returns the new
   * length. [expectedLength] is what [reserve] gets; the file ends at what
   * [source] actually yielded. Throws [TailNotCutException] when the new
   * bytes are written and synced but the final truncate failed.
   */
  fun overwrite(
    channel: FileChannel,
    source: InputStream,
    expectedLength: Long,
    reserve: (Long) -> Unit,
    sync: () -> Unit = { channel.force(true) }
  ): Long {
    val oldLength = channel.size()
    try {
      reserve(expectedLength)
    } catch (e: Exception) {
      // A failed reservation may have grown the file part way: put it back.
      // Truncating only ever removes what the reservation appended.
      if (channel.size() > oldLength) {
        channel.truncate(oldLength)
      }
      throw e
    }
    val bytes = ByteArray(CHUNK)
    var position = 0L
    while (true) {
      val read = source.read(bytes)
      if (read < 0) {
        break
      }
      val buffer = ByteBuffer.wrap(bytes, 0, read)
      while (buffer.hasRemaining()) {
        val written = channel.write(buffer, position)
        if (written <= 0) {
          throw IOException("Wrote nothing at offset $position")
        }
        position += written
      }
    }
    sync()
    if (channel.size() > position) {
      try {
        channel.truncate(position)
      } catch (e: IOException) {
        throw TailNotCutException(position, e)
      }
      sync()
    }
    return position
  }

  /**
   * All [written] new bytes are in the file and synced, but the old tail
   * behind them could not be cut off: the descriptor does not truncate (a
   * `StorageManager.openProxyFileDescriptor` file has no `ftruncate`). The
   * caller has to finish the save another way, a truncating open.
   */
  class TailNotCutException(val written: Long, cause: IOException) :
    IOException("Wrote $written bytes, but could not cut the old tail off: $cause", cause)
}
