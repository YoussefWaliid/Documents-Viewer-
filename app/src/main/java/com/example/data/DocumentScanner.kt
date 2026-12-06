package com.example.data

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.model.DocTypeResolver
import com.example.model.DocumentDetails
import com.example.model.DocumentItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Fast, zero-permission document scanner combining:
 * 1. Persisted Storage Access Framework (SAF) folder trees for instant recursive indexing.
 * 2. MediaStore.Downloads & MediaStore.Files queries for OS-accessible documents.
 * 3. Direct ContentResolver metadata resolution for external "Open With" intents.
 */
class DocumentScanner(private val context: Context) {

  suspend fun scanAllDocuments(linkedTreeUris: Set<String>): List<DocumentItem> =
    withContext(Dispatchers.IO) {
      val seenUris = LinkedHashMap<String, DocumentItem>()

      // 1. Scan persisted SAF folders first (fastest, reliable across Android 11-15+)
      linkedTreeUris.forEach { treeUriString ->
        runCatching {
          val treeUri = Uri.parse(treeUriString)
          scanSafTree(treeUri, maxDepth = 3).forEach { doc ->
            seenUris.putIfAbsent(doc.uriString, doc)
          }
        }
      }

      // 2. Scan MediaStore Downloads / Files (returns app-accessible files on Android 10-15+)
      scanMediaStore().forEach { doc ->
        seenUris.putIfAbsent(doc.uriString, doc)
      }

      seenUris.values.sortedByDescending { it.lastModifiedMillis }
    }

  private fun scanSafTree(treeUri: Uri, maxDepth: Int): List<DocumentItem> {
    val results = mutableListOf<DocumentItem>()
    val rootDocId =
      runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
    val folderLabel = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Folder" }

    fun walk(parentDocId: String, depth: Int) {
      if (depth > maxDepth) return
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
      val projection =
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
          DocumentsContract.Document.COLUMN_SIZE,
          DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
      context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
        val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
        val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

        while (cursor.moveToNext()) {
          val docId = if (idCol >= 0) cursor.getString(idCol) else continue
          val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
          val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
          val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
          val modified = if (modCol >= 0) cursor.getLong(modCol) else 0L

          if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
            if (!name.startsWith(".")) {
              walk(docId, depth + 1)
            }
          } else if (DocTypeResolver.isSupported(name, mime)) {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val ext = DocTypeResolver.extensionFromNameOrMime(name, mime)
            results.add(
              DocumentItem(
                id = docUri.toString(),
                uriString = docUri.toString(),
                name = name.ifBlank { "Document.$ext" },
                extension = ext,
                sizeBytes = size,
                lastModifiedMillis = modified,
                category = DocTypeResolver.categoryFor(ext, mime),
                mimeType = mime.ifBlank { mimeFromExtension(ext) },
                sourceLabel = folderLabel,
              )
            )
          }
        }
      }
    }

    walk(rootDocId, 0)
    return results
  }

  private fun scanMediaStore(): List<DocumentItem> {
    val results = mutableListOf<DocumentItem>()
    val collectionUri =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
      } else {
        MediaStore.Files.getContentUri("external")
      }

    val projection =
      arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.DISPLAY_NAME,
        MediaStore.Files.FileColumns.MIME_TYPE,
        MediaStore.Files.FileColumns.SIZE,
        MediaStore.Files.FileColumns.DATE_MODIFIED,
      )

    val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

    runCatching {
      context.contentResolver.query(collectionUri, projection, null, null, sortOrder)?.use { cursor ->
        val idCol = cursor.getColumnIndex(MediaStore.Files.FileColumns._ID)
        val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
        val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
        val modCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)

        while (cursor.moveToNext() && results.size < 250) {
          val id = if (idCol >= 0) cursor.getLong(idCol) else continue
          val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
          val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
          val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
          val modifiedSec = if (modCol >= 0) cursor.getLong(modCol) else 0L

          if (name.isNotBlank() && DocTypeResolver.isSupported(name, mime)) {
            val contentUri = ContentUris.withAppendedId(collectionUri, id)
            val ext = DocTypeResolver.extensionFromNameOrMime(name, mime)
            results.add(
              DocumentItem(
                id = contentUri.toString(),
                uriString = contentUri.toString(),
                name = name,
                extension = ext,
                sizeBytes = size,
                lastModifiedMillis = modifiedSec * 1000L,
                category = DocTypeResolver.categoryFor(ext, mime),
                mimeType = mime.ifBlank { mimeFromExtension(ext) },
                sourceLabel = "MediaStore",
              )
            )
          }
        }
      }
    }

    return results
  }

  suspend fun resolveDocument(uri: Uri, sourceLabel: String = "Opened"): DocumentItem =
    withContext(Dispatchers.IO) {
      var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Document"
      var size = 0L
      val mime = context.contentResolver.getType(uri).orEmpty()

      runCatching {
        context.contentResolver.query(
          uri,
          arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
          null,
          null,
          null,
        )?.use { cursor ->
          if (cursor.moveToFirst()) {
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (nameIdx >= 0) {
              cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
            }
            if (sizeIdx >= 0) {
              size = cursor.getLong(sizeIdx)
            }
          }
        }
      }

      if (size == 0L && uri.scheme == "file") {
        uri.path?.let { path ->
          val f = File(path)
          if (f.exists()) {
            size = f.length()
            name = f.name
          }
        }
      }

      val ext = DocTypeResolver.extensionFromNameOrMime(name, mime)
      DocumentItem(
        id = uri.toString(),
        uriString = uri.toString(),
        name = name,
        extension = ext,
        sizeBytes = size,
        lastModifiedMillis = System.currentTimeMillis(),
        category = DocTypeResolver.categoryFor(ext, mime),
        mimeType = mime.ifBlank { mimeFromExtension(ext) },
        sourceLabel = sourceLabel,
      )
    }

  suspend fun getDetails(doc: DocumentItem): DocumentDetails =
    withContext(Dispatchers.IO) {
      DocumentDetails(
        name = doc.name,
        extension = doc.extension.uppercase(),
        mimeType = doc.mimeType,
        sizeFormatted = doc.formattedSize,
        lastModifiedMillis = doc.lastModifiedMillis,
        uriString = doc.uriString,
        sourceLabel = doc.sourceLabel,
      )
    }

  suspend fun renameDocument(doc: DocumentItem, newName: String): Result<Pair<String, String>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val uri = Uri.parse(doc.uriString)
        val finalName =
          if (newName.contains('.')) newName else "$newName.${doc.extension}"
        if (DocumentsContract.isDocumentUri(context, uri)) {
          val renamedUri = DocumentsContract.renameDocument(context.contentResolver, uri, finalName)
            ?: throw IllegalStateException("Storage provider rejected rename.")
          renamedUri.toString() to finalName
        } else if (uri.scheme == "file" && uri.path != null) {
          val oldFile = File(uri.path!!)
          val targetFile = File(oldFile.parentFile, finalName)
          if (!oldFile.renameTo(targetFile)) {
            throw IllegalStateException("Unable to rename file.")
          }
          Uri.fromFile(targetFile).toString() to finalName
        } else {
          throw IllegalStateException("This file provider does not allow renaming.")
        }
      }
    }

  suspend fun deleteDocument(doc: DocumentItem): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val uri = Uri.parse(doc.uriString)
        val deleted =
          if (DocumentsContract.isDocumentUri(context, uri)) {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
          } else if (uri.scheme == "file" && uri.path != null) {
            File(uri.path!!).delete()
          } else {
            context.contentResolver.delete(uri, null, null) > 0
          }
        if (!deleted) throw IllegalStateException("Unable to delete document.")
      }
    }

  suspend fun buildShareIntent(doc: DocumentItem): Intent =
    withContext(Dispatchers.IO) {
      val sourceUri = Uri.parse(doc.uriString)
      val shareUri =
        if (sourceUri.scheme == "content") {
          // Copy to cache FileProvider so target apps always receive read access
          runCatching {
            val shareDir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
            val safeName = doc.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val tempFile = File(shareDir, safeName)
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
              FileOutputStream(tempFile).use { output -> input.copyTo(output) }
            }
            FileProvider.getUriForFile(
              context,
              "${BuildConfig.APPLICATION_ID}.fileprovider",
              tempFile,
            )
          }.getOrDefault(sourceUri)
        } else {
          sourceUri
        }

      val sendIntent =
        Intent(Intent.ACTION_SEND).apply {
          type = doc.mimeType.ifBlank { "*/*" }
          putExtra(Intent.EXTRA_STREAM, shareUri)
          putExtra(Intent.EXTRA_SUBJECT, doc.name)
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      Intent.createChooser(sendIntent, "Share ${doc.name}")
    }

  private fun mimeFromExtension(ext: String): String =
    when (ext.lowercase()) {
      "pdf" -> "application/pdf"
      "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
      "doc" -> "application/msword"
      "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
      "xls" -> "application/vnd.ms-excel"
      "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
      "ppt" -> "application/vnd.ms-powerpoint"
      "csv" -> "text/csv"
      "md" -> "text/markdown"
      else -> "text/plain"
    }
}
