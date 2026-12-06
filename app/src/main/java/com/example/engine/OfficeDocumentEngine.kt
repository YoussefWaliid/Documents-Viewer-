package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Fast, zero-dependency offline OOXML & Text engine (DOCX, XLSX, PPTX, TXT)
 * delegating to modular parsers and providing UTF-16LE + ASCII fallback for legacy binary files.
 */
class OfficeDocumentEngine(private val context: Context) {

  suspend fun parse(uri: Uri, extension: String): Result<OfficeContent> =
    withContext(Dispatchers.IO) {
      runCatching {
        when (extension.lowercase(Locale.ROOT)) {
          "docx" -> parseDocx(uri)
          "xlsx" -> parseXlsx(uri)
          "pptx" -> parsePptx(uri)
          "txt", "md", "csv", "log", "json", "xml" -> parsePlainText(uri)
          "doc", "xls", "ppt" -> parseLegacyBinaryFallback(uri, extension)
          else -> parsePlainText(uri)
        }
      }
    }

  private fun parseDocx(uri: Uri): OfficeContent.WordDocument {
    val entries =
      readZipEntries(uri) { name ->
        name == "word/document.xml" ||
          name == "word/styles.xml" ||
          name == "word/numbering.xml" ||
          name == "word/_rels/document.xml.rels" ||
          name.startsWith("word/media/")
      }
    return DocxParser.parse(entries, ::decodeDownsampledBitmap)
  }

  private fun parseXlsx(uri: Uri): OfficeContent.ExcelWorkbook {
    val entries =
      readZipEntries(uri) { name ->
        name == "xl/workbook.xml" ||
          name == "xl/_rels/workbook.xml.rels" ||
          name == "xl/sharedStrings.xml" ||
          name == "xl/styles.xml" ||
          (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml"))
      }
    return XlsxParser.parse(entries)
  }

  private fun parsePptx(uri: Uri): OfficeContent.PowerPointDeck {
    val entries =
      readZipEntries(uri) { name ->
        name == "ppt/presentation.xml" ||
          name == "ppt/_rels/presentation.xml.rels" ||
          (name.startsWith("ppt/slides/slide") && name.endsWith(".xml")) ||
          (name.startsWith("ppt/slides/_rels/slide") && name.endsWith(".rels")) ||
          (name.startsWith("ppt/notesSlides/notesSlide") && name.endsWith(".xml")) ||
          name.startsWith("ppt/media/")
      }
    return PptxParser.parse(entries, ::decodeDownsampledBitmap)
  }

  private fun readZipEntries(uri: Uri, filter: (String) -> Boolean): Map<String, ByteArray> {
    val entries = linkedMapOf<String, ByteArray>()
    context.contentResolver.openInputStream(uri)?.use { stream ->
      ZipInputStream(stream).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
          if (!entry.isDirectory && filter(entry.name)) {
            entries[entry.name] = zip.readBytes()
          }
          zip.closeEntry()
          entry = zip.nextEntry
        }
      }
    } ?: throw IllegalStateException("Unable to open document stream.")
    return entries
  }

  private fun decodeDownsampledBitmap(bytes: ByteArray, maxDimension: Int = 1280): Bitmap? =
    runCatching {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
      var sampleSize = 1
      while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
        sampleSize *= 2
      }
      val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }.getOrNull()

  private fun parsePlainText(uri: Uri): OfficeContent.PlainText {
    val lines = mutableListOf<String>()
    var totalChars = 0
    context.contentResolver.openInputStream(uri)?.use { stream ->
      BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
        var line = reader.readLine()
        while (line != null && lines.size < 15_000) {
          lines.add(line)
          totalChars += line.length
          line = reader.readLine()
        }
      }
    } ?: throw IllegalStateException("Unable to read text file.")

    return OfficeContent.PlainText(lines = lines, totalChars = totalChars)
  }

  private fun parseLegacyBinaryFallback(
    uri: Uri,
    extension: String,
  ): OfficeContent.LegacyFallbackDocument {
    val rawBytes =
      context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IllegalStateException("Unable to open document.")

    val extracted = linkedSetOf<String>()
    extractUtf16LeStrings(rawBytes, extracted, maxItems = 350)

    if (extracted.size < 350) {
      val asciiMatches = Regex("[\\x20-\\x7E]{6,}").findAll(String(rawBytes, Charsets.ISO_8859_1))
      for (m in asciiMatches) {
        val s = m.value.trim()
        if (!isOleBoilerplate(s)) {
          extracted.add(s)
        }
        if (extracted.size >= 450) break
      }
    }

    return OfficeContent.LegacyFallbackDocument(
      extension = extension.uppercase(Locale.ROOT),
      notice =
        "Legacy binary .${extension.lowercase(Locale.ROOT)} format detected. Showing extracted readable text below (save as .${extension.lowercase(Locale.ROOT)}x for full tables, formatting, and images).",
      extractedLines = extracted.toList(),
    )
  }

  private fun extractUtf16LeStrings(
    bytes: ByteArray,
    out: MutableSet<String>,
    maxItems: Int,
  ) {
    if (bytes.size < 8) return
    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val sb = StringBuilder()

    fun flush() {
      val s = sb.toString().trim()
      if (s.length >= 4 && !isOleBoilerplate(s) && s.any { it.isLetterOrDigit() }) {
        out.add(s)
      }
      sb.setLength(0)
    }

    for (offset in listOf(0, 1)) {
      var i = offset
      while (i + 1 < bytes.size && out.size < maxItems) {
        val code = bb.getShort(i).toInt() and 0xFFFF
        val ch = code.toChar()
        val isReadable =
          (code in 0x0020..0x007E) ||
            (code in 0x0600..0x06FF) ||
            (code in 0x0750..0x077F) ||
            (code in 0xFB50..0xFDFF) ||
            (code in 0xFE70..0xFEFF)
        if (isReadable) {
          sb.append(ch)
        } else {
          flush()
        }
        i += 2
      }
      flush()
    }
  }

  private fun isOleBoilerplate(s: String): Boolean =
    s.contains("Root Entry") ||
      s.contains("Microsoft") ||
      s.contains("SummaryInformation") ||
      s.contains("WordDocument") ||
      s.contains("Times New Roman") ||
      s.contains("Calibri") ||
      s.startsWith("CompObj")
}
