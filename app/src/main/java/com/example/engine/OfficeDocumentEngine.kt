package com.example.engine

import android.content.Context
import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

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

  data class UnsupportedLegacy(
    val extension: String,
    val message: String,
  ) : OfficeContent()
}

data class StyledRun(
  val text: String,
  val bold: Boolean = false,
  val italic: Boolean = false,
  val underline: Boolean = false,
)

sealed class WordBlock {
  data class Heading(val level: Int, val text: String) : WordBlock()
  data class Paragraph(val runs: List<StyledRun>, val isBullet: Boolean = false) : WordBlock()
  data class Table(val rows: List<List<String>>) : WordBlock()
}

data class ExcelSheet(
  val name: String,
  val columnHeaders: List<String>,
  val rows: List<List<String>>,
  val maxCols: Int,
)

data class PptSlide(
  val slideNumber: Int,
  val title: String,
  val bodyParagraphs: List<String>,
  val tables: List<List<List<String>>> = emptyList(),
  val notes: String = "",
)

/**
 * Ultra-lightweight, zero-dependency offline OOXML & Plain Text parser built on
 * ZipInputStream + Android's native XmlPullParser.
 * Parses DOCX, XLSX, PPTX, and TXT/CSV/MD in milliseconds with tiny memory footprint.
 */
class OfficeDocumentEngine(private val context: Context) {

  suspend fun parse(uri: Uri, extension: String): Result<OfficeContent> =
    withContext(Dispatchers.IO) {
      runCatching {
        when (extension.lowercase()) {
          "docx" -> parseDocx(uri)
          "xlsx" -> parseXlsx(uri)
          "pptx" -> parsePptx(uri)
          "txt", "md", "csv", "log", "json", "xml" -> parsePlainText(uri)
          "doc", "xls", "ppt" ->
            OfficeContent.UnsupportedLegacy(
              extension = extension.uppercase(),
              message =
                "Legacy binary .${extension.lowercase()} (OLE2) format is not supported directly offline. Convert or save as .${extension.lowercase()}x for full structured rendering.",
            )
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

  // region DOCX Parser
  private fun parseDocx(uri: Uri): OfficeContent.WordDocument {
    val entries = readZipEntries(uri) { it == "word/document.xml" }
    val docBytes = entries["word/document.xml"]
      ?: throw IllegalStateException("Invalid DOCX: missing word/document.xml")

    val blocks = mutableListOf<WordBlock>()
    val parser = Xml.newPullParser().apply {
      setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
      setInput(ByteArrayInputStream(docBytes), "UTF-8")
    }

    var inParagraph = false
    var inRun = false
    var inRunProps = false
    var inParaProps = false
    var inTable = false
    var inTableRow = false
    var inTableCell = false

    var currentStyle = ""
    var isBullet = false
    val currentRuns = mutableListOf<StyledRun>()
    var runText = StringBuilder()
    var runBold = false
    var runItalic = false
    var runUnderline = false

    val tableRows = mutableListOf<MutableList<String>>()
    var currentRow = mutableListOf<String>()
    var currentCellText = StringBuilder()
    var totalWords = 0

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when (name) {
            "tbl" -> {
              inTable = true
              tableRows.clear()
            }
            "tr" -> if (inTable) {
              inTableRow = true
              currentRow = mutableListOf()
            }
            "tc" -> if (inTableRow) {
              inTableCell = true
              currentCellText = StringBuilder()
            }
            "p" -> if (!inTable) {
              inParagraph = true
              currentStyle = ""
              isBullet = false
              currentRuns.clear()
            }
            "pPr" -> if (inParagraph) inParaProps = true
            "pStyle" -> if (inParaProps) {
              currentStyle = parser.getAttributeValue(null, "w:val")
                ?: parser.getAttributeValue(null, "val").orEmpty()
            }
            "numPr" -> if (inParaProps) isBullet = true
            "r" -> if (inParagraph || inTableCell) {
              inRun = true
              runText = StringBuilder()
              runBold = false
              runItalic = false
              runUnderline = false
            }
            "rPr" -> if (inRun) inRunProps = true
            "b" -> if (inRunProps) {
              val v = parser.getAttributeValue(null, "w:val") ?: parser.getAttributeValue(null, "val")
              runBold = v != "0" && v != "false"
            }
            "i" -> if (inRunProps) {
              val v = parser.getAttributeValue(null, "w:val") ?: parser.getAttributeValue(null, "val")
              runItalic = v != "0" && v != "false"
            }
            "u" -> if (inRunProps) {
              val v = parser.getAttributeValue(null, "w:val") ?: parser.getAttributeValue(null, "val")
              runUnderline = v != "none"
            }
            "t" -> if (inRun) {
              val text = parser.nextText()
              runText.append(text)
            }
            "tab" -> if (inRun) runText.append("    ")
            "br" -> if (inRun) runText.append("\n")
          }
        }
        XmlPullParser.END_TAG -> {
          when (name) {
            "rPr" -> inRunProps = false
            "pPr" -> inParaProps = false
            "r" -> {
              if (inRun) {
                val txt = runText.toString()
                if (txt.isNotEmpty()) {
                  if (inTableCell) {
                    currentCellText.append(txt)
                  } else if (inParagraph) {
                    currentRuns.add(StyledRun(txt, runBold, runItalic, runUnderline))
                  }
                }
                inRun = false
              }
            }
            "p" -> {
              if (inTableCell) {
                if (currentCellText.isNotEmpty()) currentCellText.append('\n')
              } else if (inParagraph) {
                val fullText = currentRuns.joinToString("") { it.text }.trim()
                if (fullText.isNotEmpty()) {
                  totalWords += fullText.split(Regex("\\s+")).count { it.isNotBlank() }
                  val headingLevel =
                    when {
                      currentStyle.contains("Heading1", ignoreCase = true) ||
                        currentStyle.equals("Title", ignoreCase = true) -> 1
                      currentStyle.contains("Heading2", ignoreCase = true) ||
                        currentStyle.equals("Subtitle", ignoreCase = true) -> 2
                      currentStyle.contains("Heading3", ignoreCase = true) -> 3
                      else -> 0
                    }
                  if (headingLevel > 0) {
                    blocks.add(WordBlock.Heading(headingLevel, fullText))
                  } else {
                    blocks.add(WordBlock.Paragraph(currentRuns.toList(), isBullet = isBullet))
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
                tableRows.add(currentRow.toMutableList())
              }
              inTableRow = false
            }
            "tbl" -> if (inTable) {
              if (tableRows.isNotEmpty()) {
                blocks.add(WordBlock.Table(tableRows.toList()))
              }
              inTable = false
            }
          }
        }
      }
      event = parser.next()
    }

    return OfficeContent.WordDocument(blocks = blocks, wordCount = totalWords)
  }
  // endregion

  // region XLSX Parser
  private fun parseXlsx(uri: Uri): OfficeContent.ExcelWorkbook {
    val entries =
      readZipEntries(uri) { name ->
        name == "xl/workbook.xml" ||
          name == "xl/_rels/workbook.xml.rels" ||
          name == "xl/sharedStrings.xml" ||
          (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml"))
      }

    val sharedStrings = entries["xl/sharedStrings.xml"]?.let(::parseSharedStrings) ?: emptyList()
    val relMap = entries["xl/_rels/workbook.xml.rels"]?.let(::parseRelationships) ?: emptyMap()
    val sheetMeta =
      entries["xl/workbook.xml"]?.let { parseWorkbookSheetList(it, relMap) }
        ?: entries.keys
          .filter { it.startsWith("xl/worksheets/sheet") }
          .sorted()
          .mapIndexed { idx, path -> "Sheet ${idx + 1}" to path }

    val sheets =
      sheetMeta.mapNotNull { (title, path) ->
        val bytes = entries[path] ?: return@mapNotNull null
        parseWorksheet(title, bytes, sharedStrings)
      }

    return OfficeContent.ExcelWorkbook(sheets = sheets)
  }

  private fun parseSharedStrings(bytes: ByteArray): List<String> {
    val list = mutableListOf<String>()
    val parser = Xml.newPullParser().apply {
      setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
      setInput(ByteArrayInputStream(bytes), "UTF-8")
    }
    var inSi = false
    var sb = StringBuilder()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          if (name == "si") {
            inSi = true
            sb = StringBuilder()
          } else if (inSi && name == "t") {
            sb.append(parser.nextText())
          }
        }
        XmlPullParser.END_TAG -> {
          if (name == "si" && inSi) {
            list.add(sb.toString())
            inSi = false
          }
        }
      }
      event = parser.next()
    }
    return list
  }

  private fun parseRelationships(bytes: ByteArray): Map<String, String> {
    val map = mutableMapOf<String, String>()
    val parser = Xml.newPullParser().apply {
      setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
      setInput(ByteArrayInputStream(bytes), "UTF-8")
    }
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name?.substringAfter(':') == "Relationship") {
        val id = parser.getAttributeValue(null, "Id").orEmpty()
        val target = parser.getAttributeValue(null, "Target").orEmpty().trimStart('/')
        if (id.isNotEmpty() && target.isNotEmpty()) {
          map[id] = if (target.startsWith("xl/")) target else "xl/$target"
        }
      }
      event = parser.next()
    }
    return map
  }

  private fun parseWorkbookSheetList(
    bytes: ByteArray,
    relMap: Map<String, String>,
  ): List<Pair<String, String>> {
    val sheets = mutableListOf<Pair<String, String>>()
    val parser = Xml.newPullParser().apply {
      setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
      setInput(ByteArrayInputStream(bytes), "UTF-8")
    }
    var idx = 1
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name?.substringAfter(':') == "sheet") {
        val name = parser.getAttributeValue(null, "name") ?: "Sheet $idx"
        val rId = parser.getAttributeValue(null, "r:id").orEmpty()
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
  ): ExcelSheet {
    val rowsSparse = mutableListOf<MutableMap<Int, String>>()
    var maxColIdx = 0

    val parser = Xml.newPullParser().apply {
      setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
      setInput(ByteArrayInputStream(bytes), "UTF-8")
    }

    var currentRowMap: MutableMap<Int, String>? = null
    var cellRef = ""
    var cellType = ""
    var cellValue = ""
    var inlineText = StringBuilder()

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when (name) {
            "row" -> currentRowMap = mutableMapOf()
            "c" -> {
              cellRef = parser.getAttributeValue(null, "r").orEmpty()
              cellType = parser.getAttributeValue(null, "t").orEmpty()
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
              val colIdx = columnRefToIndex(cellRef)
              if (colIdx >= 0 && currentRowMap != null) {
                val resolved =
                  when (cellType) {
                    "s" -> {
                      val strIdx = cellValue.toIntOrNull()
                      if (strIdx != null && strIdx in sharedStrings.indices) sharedStrings[strIdx] else ""
                    }
                    "inlineStr" -> inlineText.toString()
                    "b" -> if (cellValue == "1") "TRUE" else "FALSE"
                    else -> cellValue
                  }
                if (resolved.isNotEmpty()) {
                  currentRowMap[colIdx] = resolved
                  if (colIdx > maxColIdx) maxColIdx = colIdx
                }
              }
            }
            "row" -> {
              currentRowMap?.let { row ->
                if (row.isNotEmpty()) rowsSparse.add(row)
              }
              currentRowMap = null
            }
          }
        }
      }
      event = parser.next()
    }

    val colCount = (maxColIdx + 1).coerceIn(1, 50)
    val columnHeaders = (0 until colCount).map(::indexToColumnName)
    val denseRows =
      rowsSparse.map { rowMap ->
        (0 until colCount).map { col -> rowMap[col].orEmpty() }
      }

    return ExcelSheet(
      name = title,
      columnHeaders = columnHeaders,
      rows = denseRows,
      maxCols = colCount,
    )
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
        (name.startsWith("ppt/slides/slide") && name.endsWith(".xml")) ||
          (name.startsWith("ppt/notesSlides/notesSlide") && name.endsWith(".xml"))
      }

    val slideKeys =
      entries.keys
        .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
        .sortedBy { extractTrailingNumber(it) }

    val slides =
      slideKeys.mapIndexed { idx, slidePath ->
        val num = extractTrailingNumber(slidePath).takeIf { it > 0 } ?: (idx + 1)
        val slideBytes = entries[slidePath]!!
        val notesPath = "ppt/notesSlides/notesSlide$num.xml"
        val notes = entries[notesPath]?.let(::extractAllPptText).orEmpty()
        parseSlideXml(num, slideBytes, notes)
      }

    return OfficeContent.PowerPointDeck(slides = slides)
  }

  private fun parseSlideXml(slideNumber: Int, bytes: ByteArray, notes: String): PptSlide {
    val paragraphs = mutableListOf<String>()
    val parser = Xml.newPullParser().apply {
      setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
      setInput(ByteArrayInputStream(bytes), "UTF-8")
    }

    var inParagraph = false
    var sb = StringBuilder()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          if (name == "p") {
            inParagraph = true
            sb = StringBuilder()
          } else if (inParagraph && name == "t") {
            sb.append(parser.nextText())
          }
        }
        XmlPullParser.END_TAG -> {
          if (name == "p" && inParagraph) {
            val text = sb.toString().trim()
            if (text.isNotEmpty()) paragraphs.add(text)
            inParagraph = false
          }
        }
      }
      event = parser.next()
    }

    val title = paragraphs.firstOrNull() ?: "Slide $slideNumber"
    val body = if (paragraphs.size > 1) paragraphs.drop(1) else emptyList()
    return PptSlide(
      slideNumber = slideNumber,
      title = title,
      bodyParagraphs = body,
      notes = notes,
    )
  }

  private fun extractAllPptText(bytes: ByteArray): String {
    val lines = mutableListOf<String>()
    val parser = Xml.newPullParser().apply {
      setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
      setInput(ByteArrayInputStream(bytes), "UTF-8")
    }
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
            // Skip bare slide number placeholder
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

  // region Plain Text Parser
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
  // endregion
}
