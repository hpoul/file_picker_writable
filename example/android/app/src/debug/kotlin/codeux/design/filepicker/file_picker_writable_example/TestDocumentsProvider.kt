package codeux.design.filepicker.file_picker_writable_example

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Documents for `integration_test/`, reachable without the system picker.
 *
 * A document whose name starts with `lost` accepts a write and then cannot
 * be read, like storage which drops a file after taking it.
 */
class TestDocumentsProvider : ContentProvider() {
  private fun fileFor(uri: Uri): File {
    val name = requireNotNull(uri.lastPathSegment)
    require(!name.contains('/')) { "Not a document name: $name" }
    return File(requireNotNull(context).filesDir, "test-documents").apply { mkdirs() }.resolve(name)
  }

  override fun onCreate() = true

  override fun query(
    uri: Uri,
    projection: Array<out String>?,
    selection: String?,
    selectionArgs: Array<out String>?,
    sortOrder: String?
  ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
    addRow(arrayOf<Any>(requireNotNull(uri.lastPathSegment), fileFor(uri).length()))
  }

  override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
    val file = fileFor(uri)
    if (mode == "r" && file.name.startsWith("lost")) {
      throw FileNotFoundException("The storage no longer has ${file.name}")
    }
    return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
  }

  override fun getType(uri: Uri) = "application/octet-stream"
  override fun insert(uri: Uri, values: ContentValues?): Uri? = null
  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
  override fun update(
    uri: Uri,
    values: ContentValues?,
    selection: String?,
    selectionArgs: Array<out String>?
  ) = 0
}
