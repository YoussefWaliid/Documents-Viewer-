package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.util.zip.Inflater
import kotlin.math.min
import kotlin.math.roundToInt

data class PdfSearchMatch(
  val pageIndex: Int,
  val snippet: String,
)

data class PdfPageSize(
  val width: Int,
  val height: Int,
)

/**
 * High-performance, low-RAM wrapper around Android's native PdfRenderer.
 * - Uses an LRU Bitmap cache capped at 1/8th of VM heap (max 32 MB).
 * - Protects PdfRenderer single-open-page constraint with a coroutine Mutex.
 * - Includes an offline pure-Kotlin PDF text stream extractor for instant search across pages.
 */
class PdfSession(
  private val context: Context,
  private val uri: Uri,
) : Closeable {

  private val mutex = Mutex()
  private var tempCacheFile: File? = null
  private var fileDescriptor: ParcelFileDescriptor? = null
  private var renderer: PdfRenderer? = null
  private var pageSizes: List<PdfPageSize> = emptyList()
  private var extractedPagesText: List<String>? = null

  private val bitmapCache: LruCache<String, Bitmap> = run {
    val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
    val cacheSizeKb = min(maxMemoryKb / 8, 32 * 1024)
    object : LruCache<String, Bitmap>(cacheSizeKb.coerceAtLeast(4096)) {
      override fun sizeOf(key: String, bitmap: Bitmap): Int = bitmap.byteCount / 1024
    }
  }

  val pageCount: Int
    get() = renderer?.pageCount ?: 0

  suspend fun open(): Result<Int> =
    withContext(Dispatchers.IO) {
      runCatching {
        mutex.withLock {
          closeInternal()
          val pfd = openSeekableDescriptor(uri)
          fileDescriptor = pfd
          val pdfRenderer = PdfRenderer(pfd)
          renderer = pdfRenderer
          pageSizes =
            (0 until pdfRenderer.pageCount).map { idx ->
              pdfRenderer.openPage(idx).use { page ->
                PdfPageSize(page.width.coerceAtLeast(1), page.height.coerceAtLeast(1))
              }
            }
          pdfRenderer.pageCount
        }
      }
    }

  fun getPageAspectRatio(pageIndex: Int): Float {
    val size = pageSizes.getOrNull(pageIndex) ?: return 0.707f
    return size.width.toFloat() / size.height.toFloat().coerceAtLeast(1f)
  }

  suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? =
    withContext(Dispatchers.IO) {
      val clampedWidth = targetWidthPx.coerceIn(360, 2400)
      val cacheKey = "${pageIndex}_${clampedWidth}"
      bitmapCache.get(cacheKey)?.let { cached ->
        if (!cached.isRecycled) return@withContext cached
      }

      mutex.withLock {
        bitmapCache.get(cacheKey)?.let { cached ->
          if (!cached.isRecycled) return@withLock cached
        }
        val activeRenderer = renderer ?: return@withLock null
        if (pageIndex !in 0 until activeRenderer.pageCount) return@withLock null

        activeRenderer.openPage(pageIndex).use { page ->
          val ratio = page.height.toFloat() / page.width.toFloat().coerceAtLeast(1f)
          val width = clampedWidth
          val height = (width * ratio).roundToInt().coerceAtLeast(1)
          val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
          Canvas(bitmap).drawColor(Color.WHITE)
          page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
          bitmapCache.put(cacheKey, bitmap)
          bitmap
        }
      }
    }

  suspend fun searchText(query: String): List<PdfSearchMatch> =
    withContext(Dispatchers.Default) {
      val trimmed = query.trim()
      if (trimmed.isEmpty()) return@withContext emptyList()

      val pages = ensureExtractedText()
      val matches = mutableListOf<PdfSearchMatch>()
      val lowerQuery = trimmed.lowercase()

      pages.forEachIndexed { idx, text ->
        val hitIdx = text.lowercase().indexOf(lowerQuery)
        if (hitIdx >= 0) {
          val start = (hitIdx - 28).coerceAtLeast(0)
          val end = (hitIdx + trimmed.length + 42).coerceAtMost(text.length)
          val rawSnippet = text.substring(start, end).replace(Regex("\\s+"), " ").trim()
          val prefix = if (start > 0) "…" else ""
          val suffix = if (end < text.length) "…" else ""
          matches.add(PdfSearchMatch(pageIndex = idx, snippet = "$prefix$rawSnippet$suffix"))
        }
      }
      matches
    }

  private suspend fun ensureExtractedText(): List<String> =
    withContext(Dispatchers.IO) {
      extractedPagesText?.let { return@withContext it }
      val bytes =
        runCatching {
          tempCacheFile?.readBytes()
            ?: context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return@withContext emptyList()

      val extracted = PdfTextExtractor.extractPages(bytes, pageCount.coerceAtLeast(1))
      extractedPagesText = extracted
      extracted
    }

  private fun openSeekableDescriptor(targetUri: Uri): ParcelFileDescriptor {
    // Try zero-copy direct descriptor first; fallback to temp cache copy for non-seekable streams (e.g. WhatsApp/cloud)
    val direct =
      runCatching {
        context.contentResolver.openFileDescriptor(targetUri, "r")?.takeIf { it.statSize > 0 }
      }.getOrNull()
    if (direct != null) return direct

    val cacheDir = File(context.cacheDir, "pdf_stream").apply { mkdirs() }
    val tempFile = File(cacheDir, "active_${System.currentTimeMillis()}.pdf")
    context.contentResolver.openInputStream(targetUri)?.use { input ->
      FileOutputStream(tempFile).use { output -> input.copyTo(output) }
    } ?: throw IllegalStateException("Cannot open PDF stream.")
    tempCacheFile = tempFile
    return ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
  }

  private fun closeInternal() {
    bitmapCache.evictAll()
    runCatching { renderer?.close() }
    renderer = null
    runCatching { fileDescriptor?.close() }
    fileDescriptor = null
    runCatching { tempCacheFile?.delete() }
    tempCacheFile = null
  }

  override fun close() {
    closeInternal()
  }
}

/**
 * Lightweight, zero-dependency PDF text stream extractor supporting uncompressed & FlateDecode
 * content streams for fast offline keyword search across PDF pages.
 */
object PdfTextExtractor {

  fun extractPages(pdfBytes: ByteArray, expectedPageCount: Int): List<String> {
    if (pdfBytes.isEmpty()) return emptyList()
    val rawText = String(pdfBytes, Charsets.ISO_8859_1)
    val streamChunks = mutableListOf<String>()

    var searchFrom = 0
    while (searchFrom < rawText.length) {
      val streamIdx = rawText.indexOf("stream", searchFrom)
      if (streamIdx < 0) break

      val headerStart = (streamIdx - 220).coerceAtLeast(0)
      val dictSlice = rawText.substring(headerStart, streamIdx)

      var dataStart = streamIdx + 6
      if (dataStart < rawText.length && rawText[dataStart] == '\r') dataStart++
      if (dataStart < rawText.length && rawText[dataStart] == '\n') dataStart++

      val endIdx = rawText.indexOf("endstream", dataStart)
      if (endIdx < 0) break

      val isFlate = dictSlice.contains("/FlateDecode")
      val isImage = dictSlice.contains("/Subtype /Image") || dictSlice.contains("/Subtype/Image")

      if (!isImage && endIdx > dataStart) {
        val sliceBytes = pdfBytes.copyOfRange(dataStart, endIdx)
        val decoded =
          if (isFlate) inflateSafely(sliceBytes) else sliceBytes
        if (decoded != null) {
          val content = String(decoded, Charsets.ISO_8859_1)
          if (content.contains("BT") && (content.contains("Tj") || content.contains("TJ"))) {
            val extracted = extractTextOperators(content)
            if (extracted.isNotBlank()) {
              streamChunks.add(extracted)
            }
          }
        }
      }
      searchFrom = endIdx + 9
    }

    if (streamChunks.isEmpty()) return List(expectedPageCount) { "" }
    if (streamChunks.size >= expectedPageCount && expectedPageCount > 0) {
      // Group chunks evenly if multiple content streams exist per page
      val bucketSize = (streamChunks.size.toFloat() / expectedPageCount).coerceAtLeast(1f)
      return List(expectedPageCount) { pageIdx ->
        val from = (pageIdx * bucketSize).toInt().coerceAtMost(streamChunks.size)
        val to =
          if (pageIdx == expectedPageCount - 1) streamChunks.size
          else ((pageIdx + 1) * bucketSize).toInt().coerceAtMost(streamChunks.size)
        if (from < to) streamChunks.subList(from, to).joinToString(" ") else ""
      }
    }
    return streamChunks
  }

  private fun inflateSafely(data: ByteArray): ByteArray? =
    runCatching {
      val inflater = Inflater()
      inflater.setInput(data)
      val out = ByteArrayOutputStream()
      val buffer = ByteArray(4096)
      while (!inflater.finished()) {
        val count = inflater.inflate(buffer)
        if (count == 0) {
          if (inflater.needsInput() || inflater.needsDictionary()) break
        } else {
          out.write(buffer, 0, count)
        }
      }
      inflater.end()
      out.toByteArray()
    }.getOrNull()

  private fun extractTextOperators(content: String): String {
    val sb = StringBuilder()
    var i = 0
    val len = content.length
    while (i < len) {
      val ch = content[i]
      if (ch == '(') {
        val end = findClosingParen(content, i + 1)
        val literal = unescapePdfLiteral(content.substring(i + 1, end))
        sb.append(literal)
        i = end + 1
      } else if (ch == '[' && i + 1 < len) {
        val arrayEnd = content.indexOf(']', i + 1)
        if (arrayEnd > i && arrayEnd + 2 < len && content.substring(arrayEnd + 1).trimStart().startsWith("TJ")) {
          var j = i + 1
          while (j < arrayEnd) {
            if (content[j] == '(') {
              val endLit = findClosingParen(content, j + 1)
              sb.append(unescapePdfLiteral(content.substring(j + 1, endLit)))
              j = endLit + 1
            } else {
              j++
            }
          }
          sb.append(' ')
          i = arrayEnd + 1
        } else {
          i++
        }
      } else if (ch == '\n' || ch == '\r') {
        if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
        i++
      } else {
        i++
      }
    }
    return sb.toString().replace(Regex("\\s+"), " ").trim()
  }

  private fun findClosingParen(s: String, start: Int): Int {
    var depth = 1
    var idx = start
    while (idx < s.length) {
      when (s[idx]) {
        '\\' -> idx += 2
        '(' -> {
          depth++
          idx++
        }
        ')' -> {
          depth--
          if (depth == 0) return idx
          idx++
        }
        else -> idx++
      }
    }
    return s.length
  }

  private fun unescapePdfLiteral(raw: String): String {
    val out = StringBuilder(raw.length)
    var i = 0
    while (i < raw.length) {
      val c = raw[i]
      if (c == '\\' && i + 1 < raw.length) {
        when (val next = raw[i + 1]) {
          'n' -> {
            out.append(' ')
            i += 2
          }
          'r', 't' -> {
            out.append(' ')
            i += 2
          }
          '(', ')', '\\' -> {
            out.append(next)
            i += 2
          }
          else -> {
            out.append(next)
            i += 2
          }
        }
      } else {
        if (c.code in 32..126 || c.code >= 160) out.append(c)
        i++
      }
    }
    return out.toString()
  }
}
