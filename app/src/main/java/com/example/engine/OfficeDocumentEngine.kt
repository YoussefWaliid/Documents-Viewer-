package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.max

sealed class OfficeContent {
  data class WordDocument(
    val blocks: List<WordBlock>,
    val wordCount: Int,
  ) : OfficeContent()

  data class ExcelWorkbook(
    val sheets: List<ExcelSheet>,
  ) : OfficeContent()

  data class PowerPointDeck(
    val slides: List<PptSlide>,
  ) : OfficeContent()

  data class PlainText(
    val lines: List<String>,
    val totalChars: Int,
  ) : OfficeContent()

  data class LegacyFallbackDocument(
    val extension: String,
    val notice: String,
    val extractedLines: List<String>,
  ) : OfficeContent()
}

enum class TextAlign {
  START,
  CENTER,
  END,
}

data class StyledRun(
  val text: String,
  val bold: Boolean = false,
  val italic: Boolean = false,
  val underline: Boolean = false,
  val colorHex: String? = null,
)

sealed class WordBlock {
  data class Heading(
    val level: Int,
    val text: String,
    val align: TextAlign = TextAlign.START,
  ) : WordBlock()

  data class Paragraph(
    val runs: List<StyledRun>,
    val isBullet: Boolean = false,
    val align: TextAlign = TextAlign.START,
  ) : WordBlock()

  data class ImageBlock(
    val bitmap: Bitmap,
    val description: String = "Document image",
  ) : WordBlock()

  data class Table(
    val rows: List<List<String>>,
  ) : WordBlock()
}

data class ExcelRow(
  val rowNumber: Int,
  val cells: List<String>,
)

data class ExcelSheet(
  val name: String,
  val columnHeaders: List<String>,
  val columnWidthsDp: List<Int>,
  val rows: List<ExcelRow>,
  val maxCols: Int,
)

data class PptSlide(
  val slideNumber: Int,
  val title: String,
  val bodyItems: List<PptBullet>,
  val tables: List<List<List<String>>> = emptyList(),
  val images: List<Bitmap> = emptyList(),
  val notes: String = "",
)

data class PptBullet(
  val text: String,
  val level: Int = 0,
  val bold: Boolean = false,
)

/**
 * Fast, zero-dependency offline OOXML & Text parser (DOCX, XLSX, PPTX, TXT)
 * supporting embedded images, styles.xml headings, Excel dates/styles,
 * presentation slide ordering, tables, and legacy binary text fallback.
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

  private fun attr(parser: XmlPullParser, localName: String): String {
    parser.getAttributeValue(null, localName)?.let { return it }
    for (i in 0 until parser.attributeCount) {
      val name = parser.getAttributeName(i)
      if (name == localName || name.endsWith(":$localName")) {
        return parser.getAttributeValue(i)
      }
    }
    return ""
  }

  private fun newParser(bytes: ByteArray): XmlPullParser =
    Xml.newPullParser().apply {
      setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
      setInput(ByteArrayInputStream(bytes), "UTF-8")
    }

  private fun parseRelationshipsMap(bytes: ByteArray, baseDir: String): Map<String, String> {
    val map = mutableMapOf<String, String>()
    val parser = newParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name?.substringAfter(':') == "Relationship") {
        val id = attr(parser, "Id")
        val target = attr(parser, "Target")
        if (id.isNotEmpty() && target.isNotEmpty()) {
          map[id] = normalizeZipPath(baseDir, target)
        }
      }
      event = parser.next()
    }
    return map
  }

  private fun normalizeZipPath(baseDir: String, target: String): String {
    if (target.startsWith("/")) return target.trimStart('/')
    val stack = mutableListOf<String>()
    baseDir.split('/').filter { it.isNotEmpty() }.forEach { stack.add(it) }
    target.split('/').forEach { seg ->
      when (seg) {
        "", "." -> Unit
        ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
        else -> stack.add(seg)
      }
    }
    return stack.joinToString("/")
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

  // region DOCX Parser
  private fun parseDocx(uri: Uri): OfficeContent.WordDocument {
    val entries =
      readZipEntries(uri) { name ->
        name == "word/document.xml" ||
          name == "word/styles.xml" ||
          name == "word/_rels/document.xml.rels" ||
          name.startsWith("word/media/")
      }

    val docBytes =
      entries["word/document.xml"]
        ?: throw IllegalStateException("Invalid DOCX: missing word/document.xml")

    val headingStyleLevels = entries["word/styles.xml"]?.let(::parseDocxStyles) ?: emptyMap()
    val relMap =
      entries["word/_rels/document.xml.rels"]?.let { parseRelationshipsMap(it, "word") }
        ?: emptyMap()

    val blocks = mutableListOf<WordBlock>()
    val parser = newParser(docBytes)

    var totalWords = 0
    var tableDepth = 0
    var inTableRow = false
    var inTableCell = false
    val tableRows = mutableListOf<MutableList<String>>()
    var currentRow = mutableListOf<String>()
    var currentCellText = StringBuilder()

    var paraDepth = 0
    var inParaProps = false
    var inRun = false
    var inRunProps = false
    var ignoreTextDepth = 0

    var currentStyleId = ""
    var currentOutlineLevel: Int? = null
    var isBullet = false
    var currentAlign = TextAlign.START
    val currentRuns = mutableListOf<StyledRun>()

    var runText = StringBuilder()
    var runBold = false
    var runItalic = false
    var runUnderline = false
    var runColor: String? = null

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when (name) {
            "instrText", "delText" -> ignoreTextDepth++
            "tbl" -> {
              if (tableDepth == 0) {
                tableRows.clear()
              }
              tableDepth++
            }
            "tr" -> if (tableDepth == 1) {
              inTableRow = true
              currentRow = mutableListOf()
            }
            "tc" -> if (tableDepth == 1 && inTableRow) {
              inTableCell = true
              currentCellText = StringBuilder()
            }
            "p" -> {
              if (tableDepth == 0) {
                paraDepth++
                if (paraDepth == 1) {
                  currentStyleId = ""
                  currentOutlineLevel = null
                  isBullet = false
                  currentAlign = TextAlign.START
                  currentRuns.clear()
                }
              }
            }
            "pPr" -> if (tableDepth == 0 && paraDepth == 1) inParaProps = true
            "pStyle" -> if (inParaProps) currentStyleId = attr(parser, "val")
            "outlineLvl" -> if (inParaProps) {
              currentOutlineLevel = attr(parser, "val").toIntOrNull()?.plus(1)
            }
            "numPr" -> if (inParaProps) isBullet = true
            "jc" -> if (inParaProps) {
              currentAlign =
                when (attr(parser, "val").lowercase(Locale.ROOT)) {
                  "center" -> TextAlign.CENTER
                  "right", "end" -> TextAlign.END
                  else -> TextAlign.START
                }
            }
            "r" -> if ((paraDepth >= 1 || inTableCell) && ignoreTextDepth == 0) {
              inRun = true
              runText = StringBuilder()
              runBold = false
              runItalic = false
              runUnderline = false
              runColor = null
            }
            "rPr" -> if (inRun) inRunProps = true
            "b" -> if (inRunProps) {
              val v = attr(parser, "val")
              runBold = v != "0" && v != "false"
            }
            "i" -> if (inRunProps) {
              val v = attr(parser, "val")
              runItalic = v != "0" && v != "false"
            }
            "u" -> if (inRunProps) {
              val v = attr(parser, "val")
              runUnderline = v != "none"
            }
            "color" -> if (inRunProps) {
              val hex = attr(parser, "val")
              if (hex.length == 6 && hex != "auto" && hex != "000000") {
                runColor = hex
              }
            }
            "t" -> if (inRun && ignoreTextDepth == 0) {
              runText.append(parser.nextText())
            }
            "tab" -> if (inRun && ignoreTextDepth == 0) runText.append("    ")
            "br" -> if (inRun && ignoreTextDepth == 0) runText.append("\n")
            "blip" -> {
              val embedId = attr(parser, "embed")
              val mediaPath = relMap[embedId]
              val imgBytes = mediaPath?.let { entries[it] }
              if (imgBytes != null) {
                decodeDownsampledBitmap(imgBytes)?.let { bmp ->
                  blocks.add(WordBlock.ImageBlock(bmp))
                }
              }
            }
          }
        }
        XmlPullParser.END_TAG -> {
          when (name) {
            "instrText", "delText" -> if (ignoreTextDepth > 0) ignoreTextDepth--
            "rPr" -> inRunProps = false
            "pPr" -> inParaProps = false
            "r" -> {
              if (inRun) {
                val txt = runText.toString()
                if (txt.isNotEmpty()) {
                  if (inTableCell) {
                    currentCellText.append(txt)
                  } else if (paraDepth >= 1) {
                    currentRuns.add(StyledRun(txt, runBold, runItalic, runUnderline, runColor))
                  }
                }
                inRun = false
              }
            }
            "p" -> {
              if (inTableCell) {
                if (currentCellText.isNotEmpty() && !currentCellText.endsWith("\n")) {
                  currentCellText.append('\n')
                }
              } else if (tableDepth == 0) {
                if (paraDepth == 1) {
                  val fullText = currentRuns.joinToString("") { it.text }.trim()
                  if (fullText.isNotEmpty()) {
                    totalWords += fullText.split(Regex("\\s+")).count { it.isNotBlank() }
                    val headingLevel =
                      currentOutlineLevel?.takeIf { it in 1..3 }
                        ?: headingStyleLevels[currentStyleId]
                        ?: inferHeadingFromStyleName(currentStyleId)
                    if (headingLevel > 0) {
                      blocks.add(WordBlock.Heading(headingLevel, fullText, currentAlign))
                    } else {
                      blocks.add(WordBlock.Paragraph(currentRuns.toList(), isBullet, currentAlign))
                    }
                  }
                }
                if (paraDepth > 0) paraDepth--
              }
            }
            "tc" -> if (tableDepth == 1 && inTableCell) {
              currentRow.add(currentCellText.toString().trim())
              inTableCell = false
            }
            "tr" -> if (tableDepth == 1 && inTableRow) {
              if (currentRow.any { it.isNotBlank() }) {
                tableRows.add(currentRow.toMutableList())
              }
              inTableRow = false
            }
            "tbl" -> {
              if (tableDepth > 0) tableDepth--
              if (tableDepth == 0 && tableRows.isNotEmpty()) {
                blocks.add(WordBlock.Table(tableRows.toList()))
              }
            }
          }
        }
      }
      event = parser.next()
    }

    return OfficeContent.WordDocument(blocks = blocks, wordCount = totalWords)
  }

  private fun parseDocxStyles(bytes: ByteArray): Map<String, Int> {
    val map = mutableMapOf<String, Int>()
    val parser = newParser(bytes)
    var currentStyleId = ""
    var styleName = ""
    var outlineLvl: Int? = null
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when (name) {
            "style" -> {
              currentStyleId = attr(parser, "styleId")
              styleName = ""
              outlineLvl = null
            }
            "name" -> if (currentStyleId.isNotEmpty()) styleName = attr(parser, "val")
            "outlineLvl" -> if (currentStyleId.isNotEmpty()) {
              outlineLvl = attr(parser, "val").toIntOrNull()?.plus(1)
            }
          }
        }
        XmlPullParser.END_TAG -> {
          if (name == "style" && currentStyleId.isNotEmpty()) {
            val inferred =
              outlineLvl?.takeIf { it in 1..3 } ?: inferHeadingFromStyleName(styleName)
            if (inferred > 0) map[currentStyleId] = inferred
            currentStyleId = ""
          }
        }
      }
      event = parser.next()
    }
    return map
  }

  private fun inferHeadingFromStyleName(style: String): Int =
    when {
      style.equals("Title", ignoreCase = true) ||
        style.contains("Heading1", ignoreCase = true) ||
        style.equals("heading 1", ignoreCase = true) -> 1
      style.equals("Subtitle", ignoreCase = true) ||
        style.contains("Heading2", ignoreCase = true) ||
        style.equals("heading 2", ignoreCase = true) -> 2
      style.contains("Heading3", ignoreCase = true) ||
        style.equals("heading 3", ignoreCase = true) -> 3
      else -> 0
    }
  // endregion

  // region XLSX Parser
  private fun parseXlsx(uri: Uri): OfficeContent.ExcelWorkbook {
    val entries =
      readZipEntries(uri) { name ->
        name == "xl/workbook.xml" ||
          name == "xl/_rels/workbook.xml.rels" ||
          name == "xl/sharedStrings.xml" ||
          name == "xl/styles.xml" ||
          (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml"))
      }

    val sharedStrings = entries["xl/sharedStrings.xml"]?.let(::parseSharedStrings) ?: emptyList()
    val dateStyleIndices = entries["xl/styles.xml"]?.let(::parseExcelDateStyles) ?: emptySet()
    val relMap =
      entries["xl/_rels/workbook.xml.rels"]?.let { parseRelationshipsMap(it, "xl") } ?: emptyMap()

    val sheetMeta =
      entries["xl/workbook.xml"]?.let { parseWorkbookSheetList(it, relMap) }
        ?: entries.keys
          .filter { it.startsWith("xl/worksheets/sheet") }
          .sortedBy { extractTrailingNumber(it) }
          .mapIndexed { idx, path -> "Sheet ${idx + 1}" to path }

    val sheets =
      sheetMeta.mapNotNull { (title, path) ->
        val bytes = entries[path] ?: return@mapNotNull null
        parseWorksheet(title, bytes, sharedStrings, dateStyleIndices)
      }

    return OfficeContent.ExcelWorkbook(sheets = sheets)
  }

  private fun parseSharedStrings(bytes: ByteArray): List<String> {
    val list = mutableListOf<String>()
    val parser = newParser(bytes)
    var inSi = false
    var phoneticDepth = 0
    var sb = StringBuilder()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when {
            name == "si" -> {
              inSi = true
              sb = StringBuilder()
            }
            inSi && name == "rPh" -> phoneticDepth++
            inSi && phoneticDepth == 0 && name == "t" -> sb.append(parser.nextText())
          }
        }
        XmlPullParser.END_TAG -> {
          if (name == "rPh" && phoneticDepth > 0) phoneticDepth--
          else if (name == "si" && inSi) {
            list.add(sb.toString())
            inSi = false
          }
        }
      }
      event = parser.next()
    }
    return list
  }

  private fun parseExcelDateStyles(bytes: ByteArray): Set<Int> {
    val customDateFmtIds = mutableSetOf<Int>()
    val dateXfIndices = mutableSetOf<Int>()
    val builtinDateIds = setOf(14, 15, 16, 17, 18, 19, 20, 21, 22, 45, 46, 47)

    val parser = newParser(bytes)
    var inCellXfs = false
    var xfIdx = 0
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when (name) {
            "numFmt" -> {
              val id = attr(parser, "numFmtId").toIntOrNull()
              val code = attr(parser, "formatCode").lowercase(Locale.ROOT)
              if (id != null && looksLikeDateFormat(code)) {
                customDateFmtIds.add(id)
              }
            }
            "cellXfs" -> {
              inCellXfs = true
              xfIdx = 0
            }
            "xf" -> if (inCellXfs) {
              val fmtId = attr(parser, "numFmtId").toIntOrNull() ?: 0
              if (fmtId in builtinDateIds || fmtId in customDateFmtIds) {
                dateXfIndices.add(xfIdx)
              }
              xfIdx++
            }
          }
        }
        XmlPullParser.END_TAG -> {
          if (name == "cellXfs") inCellXfs = false
        }
      }
      event = parser.next()
    }
    return dateXfIndices
  }

  private fun looksLikeDateFormat(code: String): Boolean {
    val cleaned = code.replace(Regex("\\[[^]]*]"), "")
    return cleaned.contains("yy") ||
      (cleaned.contains("m") && cleaned.contains("d")) ||
      (cleaned.contains("h") && cleaned.contains(":"))
  }

  private fun parseWorkbookSheetList(
    bytes: ByteArray,
    relMap: Map<String, String>,
  ): List<Pair<String, String>> {
    val sheets = mutableListOf<Pair<String, String>>()
    val parser = newParser(bytes)
    var idx = 1
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name?.substringAfter(':') == "sheet") {
        val name = attr(parser, "name").ifBlank { "Sheet $idx" }
        val rId = attr(parser, "id")
        val targetPath = relMap[rId] ?: "xl/worksheets/sheet$idx.xml"
        sheets.add(name to targetPath)
        idx++
      }
      event = parser.next()
    }
    return sheets
  }

  private fun parseWorksheet(
    title: String,
    bytes: ByteArray,
    sharedStrings: List<String>,
    dateStyleIndices: Set<Int>,
  ): ExcelSheet {
    val rowsSparse = mutableListOf<Pair<Int, MutableMap<Int, String>>>()
    var maxColIdx = 0

    val parser = newParser(bytes)
    var currentRowNum = 0
    var currentRowMap: MutableMap<Int, String>? = null
    var sequentialColIdx = 0
    var cellRef = ""
    var cellType = ""
    var cellStyleIdx = -1
    var cellValue = ""
    var inlineText = StringBuilder()

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when (name) {
            "row" -> {
              currentRowNum = attr(parser, "r").toIntOrNull() ?: (rowsSparse.size + 1)
              currentRowMap = mutableMapOf()
              sequentialColIdx = 0
            }
            "c" -> {
              cellRef = attr(parser, "r")
              cellType = attr(parser, "t")
              cellStyleIdx = attr(parser, "s").toIntOrNull() ?: -1
              cellValue = ""
              inlineText = StringBuilder()
            }
            "v" -> cellValue = parser.nextText()
            "t" -> inlineText.append(parser.nextText())
          }
        }
        XmlPullParser.END_TAG -> {
          when (name) {
            "c" -> {
              val colIdx =
                if (cellRef.isNotBlank()) columnRefToIndex(cellRef) else sequentialColIdx
              sequentialColIdx = colIdx + 1
              if (colIdx >= 0 && currentRowMap != null) {
                val resolved =
                  when (cellType) {
                    "s" -> {
                      val strIdx = cellValue.toIntOrNull()
                      if (strIdx != null && strIdx in sharedStrings.indices) sharedStrings[strIdx] else ""
                    }
                    "inlineStr" -> inlineText.toString()
                    "b" -> if (cellValue == "1") "TRUE" else "FALSE"
                    "str", "e" -> cellValue
                    else -> formatNumericOrDateCell(cellValue, cellStyleIdx in dateStyleIndices)
                  }
                if (resolved.isNotEmpty()) {
                  currentRowMap[colIdx] = resolved
                  if (colIdx > maxColIdx) maxColIdx = colIdx
                }
              }
            }
            "row" -> {
              currentRowMap?.let { row ->
                if (row.isNotEmpty()) rowsSparse.add(currentRowNum to row)
              }
              currentRowMap = null
            }
          }
        }
      }
      event = parser.next()
    }

    val colCount = (maxColIdx + 1).coerceIn(1, 80)
    val columnHeaders = (0 until colCount).map(::indexToColumnName)
    val colMaxChars = IntArray(colCount) { 4 }

    val denseRows =
      rowsSparse.map { (rowNum, rowMap) ->
        val cells =
          (0 until colCount).map { col ->
            val value = rowMap[col].orEmpty()
            if (value.length > colMaxChars[col]) {
              colMaxChars[col] = value.length
            }
            value
          }
        ExcelRow(rowNumber = rowNum, cells = cells)
      }

    val colWidths =
      colMaxChars.map { chars ->
        (chars * 9 + 24).coerceIn(88, 240)
      }

    return ExcelSheet(
      name = title,
      columnHeaders = columnHeaders,
      columnWidthsDp = colWidths,
      rows = denseRows,
      maxCols = colCount,
    )
  }

  private fun formatNumericOrDateCell(raw: String, isDate: Boolean): String {
    if (raw.isBlank()) return ""
    val num = raw.toDoubleOrNull() ?: return raw
    if (isDate && num > 1.0 && num < 2958466.0) {
      return formatExcelSerialDate(num)
    }
    return runCatching {
      val bd = BigDecimal.valueOf(num).stripTrailingZeros()
      bd.toPlainString()
    }.getOrDefault(raw)
  }

  private fun formatExcelSerialDate(serial: Double): String {
    val days = serial.toInt()
    val adjustedDays = if (days > 59) days - 1 else days
    val cal = Calendar.getInstance().apply {
      set(1899, Calendar.DECEMBER, 31, 0, 0, 0)
      set(Calendar.MILLISECOND, 0)
      add(Calendar.DAY_OF_YEAR, adjustedDays)
    }
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
  }

  private fun columnRefToIndex(ref: String): Int {
    if (ref.isEmpty()) return -1
    var col = 0
    for (ch in ref) {
      if (ch in 'A'..'Z') {
        col = col * 26 + (ch - 'A' + 1)
      } else if (ch in 'a'..'z') {
        col = col * 26 + (ch - 'a' + 1)
      } else {
        break
      }
    }
    return col - 1
  }

  private fun indexToColumnName(index: Int): String {
    var n = index
    val sb = StringBuilder()
    while (n >= 0) {
      sb.insert(0, ('A' + (n % 26)))
      n = n / 26 - 1
    }
    return sb.toString()
  }
  // endregion

  // region PPTX Parser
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

    val presRels =
      entries["ppt/_rels/presentation.xml.rels"]?.let { parseRelationshipsMap(it, "ppt") }
        ?: emptyMap()

    val orderedSlidePaths =
      entries["ppt/presentation.xml"]?.let { parseOrderedSlidePaths(it, presRels) }
        ?.takeIf { it.isNotEmpty() }
        ?: entries.keys
          .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
          .sortedBy { extractTrailingNumber(it) }

    val slides =
      buildList {
        orderedSlidePaths.forEachIndexed { idx, slidePath ->
          val slideBytes = entries[slidePath]
          if (slideBytes != null) {
            val fileName = slidePath.substringAfterLast('/')
            val relsPath = "ppt/slides/_rels/$fileName.rels"
            val slideRels =
              entries[relsPath]?.let { parseRelationshipsMap(it, "ppt/slides") } ?: emptyMap()

            val notesPath = slideRels.values.firstOrNull { it.contains("notesSlide") }
            val notesText = notesPath?.let { entries[it] }?.let(::extractAllPptText).orEmpty()

            add(
              parseSlideXml(
                slideNumber = idx + 1,
                bytes = slideBytes,
                slideRels = slideRels,
                entries = entries,
                notes = notesText,
              )
            )
          }
        }
      }

    return OfficeContent.PowerPointDeck(slides = slides)
  }

  private fun parseOrderedSlidePaths(
    bytes: ByteArray,
    presRels: Map<String, String>,
  ): List<String> {
    val paths = mutableListOf<String>()
    val parser = newParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name?.substringAfter(':') == "sldId") {
        val rId = attr(parser, "id")
        presRels[rId]?.let { paths.add(it) }
      }
      event = parser.next()
    }
    return paths
  }

  private fun parseSlideXml(
    slideNumber: Int,
    bytes: ByteArray,
    slideRels: Map<String, String>,
    entries: Map<String, ByteArray>,
    notes: String,
  ): PptSlide {
    var titleText = ""
    val bodyBullets = mutableListOf<PptBullet>()
    val tables = mutableListOf<List<List<String>>>()
    val slideImages = mutableListOf<Bitmap>()

    val parser = newParser(bytes)
    var inShape = false
    var isTitleShape = false
    var inTable = false
    var inTableRow = false
    var inTableCell = false
    val currentTable = mutableListOf<MutableList<String>>()
    var currentRow = mutableListOf<String>()
    var currentCellText = StringBuilder()

    var inParagraph = false
    var currentLevel = 0
    var paraBold = false
    var sb = StringBuilder()

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when (name) {
            "sp" -> {
              inShape = true
              isTitleShape = false
            }
            "ph" -> if (inShape) {
              val phType = attr(parser, "type")
              if (phType == "title" || phType == "ctrTitle") {
                isTitleShape = true
              }
            }
            "tbl" -> {
              inTable = true
              currentTable.clear()
            }
            "tr" -> if (inTable) {
              inTableRow = true
              currentRow = mutableListOf()
            }
            "tc" -> if (inTableRow) {
              inTableCell = true
              currentCellText = StringBuilder()
            }
            "p" -> {
              inParagraph = true
              currentLevel = 0
              paraBold = false
              sb = StringBuilder()
            }
            "pPr" -> if (inParagraph) {
              currentLevel = attr(parser, "lvl").toIntOrNull()?.coerceIn(0, 4) ?: 0
            }
            "rPr" -> if (inParagraph) {
              if (attr(parser, "b") == "1") paraBold = true
            }
            "t" -> if (inParagraph) {
              sb.append(parser.nextText())
            }
            "br" -> if (inParagraph) sb.append('\n')
            "blip" -> {
              val embedId = attr(parser, "embed")
              val mediaPath = slideRels[embedId]
              val imgBytes = mediaPath?.let { entries[it] }
              if (imgBytes != null && slideImages.size < 6) {
                decodeDownsampledBitmap(imgBytes, maxDimension = 1080)?.let { bmp ->
                  slideImages.add(bmp)
                }
              }
            }
          }
        }
        XmlPullParser.END_TAG -> {
          when (name) {
            "p" -> {
              if (inParagraph) {
                val text = sb.toString().trim()
                if (text.isNotEmpty()) {
                  if (inTableCell) {
                    if (currentCellText.isNotEmpty()) currentCellText.append('\n')
                    currentCellText.append(text)
                  } else if (isTitleShape && titleText.isEmpty()) {
                    titleText = text
                  } else {
                    bodyBullets.add(PptBullet(text = text, level = currentLevel, bold = paraBold))
                  }
                }
                inParagraph = false
              }
            }
            "tc" -> if (inTableCell) {
              currentRow.add(currentCellText.toString().trim())
              inTableCell = false
            }
            "tr" -> if (inTableRow) {
              if (currentRow.any { it.isNotBlank() }) {
                currentTable.add(currentRow.toMutableList())
              }
              inTableRow = false
            }
            "tbl" -> if (inTable) {
              if (currentTable.isNotEmpty()) {
                tables.add(currentTable.toList())
              }
              inTable = false
            }
            "sp" -> {
              inShape = false
              isTitleShape = false
            }
          }
        }
      }
      event = parser.next()
    }

    val resolvedTitle =
      if (titleText.isNotEmpty()) titleText
      else bodyBullets.firstOrNull()?.text ?: "Slide $slideNumber"
    val resolvedBody =
      if (titleText.isEmpty() && bodyBullets.isNotEmpty()) bodyBullets.drop(1) else bodyBullets

    return PptSlide(
      slideNumber = slideNumber,
      title = resolvedTitle,
      bodyItems = resolvedBody,
      tables = tables,
      images = slideImages,
      notes = notes,
    )
  }

  private fun extractAllPptText(bytes: ByteArray): String {
    val lines = mutableListOf<String>()
    val parser = newParser(bytes)
    var inP = false
    var sb = StringBuilder()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          if (name == "p") {
            inP = true
            sb = StringBuilder()
          } else if (inP && name == "t") {
            sb.append(parser.nextText())
          }
        }
        XmlPullParser.END_TAG -> {
          if (name == "p" && inP) {
            val txt = sb.toString().trim()
            if (txt.isNotEmpty() && txt.toIntOrNull() == null) lines.add(txt)
            inP = false
          }
        }
      }
      event = parser.next()
    }
    return lines.joinToString("\n")
  }

  private fun extractTrailingNumber(path: String): Int {
    val match = Regex("(\\d+)\\.xml$").find(path)
    return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
  }
  // endregion

  // region Plain Text & Legacy Binary Fallback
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

  private fun parseLegacyBinaryFallback(uri: Uri, extension: String): OfficeContent.LegacyFallbackDocument {
    val rawBytes =
      context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IllegalStateException("Unable to open document.")

    // Extract readable ASCII/UTF-16 text runs from OLE2 binary streams as lightweight offline fallback
    val extracted = linkedSetOf<String>()
    val asciiMatches = Regex("[\\x20-\\x7E]{6,}").findAll(String(rawBytes, Charsets.ISO_8859_1))
    for (m in asciiMatches) {
      val s = m.value.trim()
      if (!s.contains("Root Entry") && !s.contains("Microsoft") && !s.contains("SummaryInformation")) {
        extracted.add(s)
      }
      if (extracted.size >= 400) break
    }

    return OfficeContent.LegacyFallbackDocument(
      extension = extension.uppercase(Locale.ROOT),
      notice =
        "Legacy binary .${extension.lowercase(Locale.ROOT)} format detected. Showing extracted readable text below (save as .${extension.lowercase(Locale.ROOT)}x for full layout, images, and tables).",
      extractedLines = extracted.toList(),
    )
  }
  // endregion
}
