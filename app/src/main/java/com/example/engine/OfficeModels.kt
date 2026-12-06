package com.example.engine

import android.graphics.Bitmap
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream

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
    val slideAspectRatio: Float = 16f / 9f,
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

data class WordTableCell(
  val text: String,
  val colSpan: Int = 1,
)

sealed class WordBlock {
  data class Heading(
    val level: Int,
    val text: String,
    val align: TextAlign = TextAlign.START,
    val isRtl: Boolean = false,
    val editId: String = "",
  ) : WordBlock()

  data class Paragraph(
    val runs: List<StyledRun>,
    val isBullet: Boolean = false,
    val bulletPrefix: String? = null,
    val indentLevel: Int = 0,
    val align: TextAlign = TextAlign.START,
    val isRtl: Boolean = false,
    val editId: String = "",
  ) : WordBlock()

  data class ImageBlock(
    val bitmap: Bitmap,
    val description: String = "Document image",
    val isSmallIcon: Boolean = false,
  ) : WordBlock()

  data class Table(
    val rows: List<List<WordTableCell>>,
    val tableIndex: Int = -1,
  ) : WordBlock()

  data object PageBreak : WordBlock()
}

data class ExcelCell(
  val value: String,
  val rawValue: String = value,
  val isBold: Boolean = false,
  val isNumeric: Boolean = false,
  val align: TextAlign = TextAlign.START,
  val bgColorArgb: Int? = null,
  val textColorArgb: Int? = null,
  val colSpan: Int = 1,
  val rowSpan: Int = 1,
  val isMergedShadow: Boolean = false,
)

data class ExcelRow(
  val rowNumber: Int,
  val cells: List<ExcelCell>,
)

data class ExcelSheet(
  val name: String,
  val columnHeaders: List<String>,
  val columnWidthsDp: List<Int>,
  val rows: List<ExcelRow>,
  val maxCols: Int,
  val isRtl: Boolean = false,
  val zipPath: String = "",
)

sealed class PptSlideElement {
  abstract val yOrder: Long

  data class TextBlock(
    val runs: List<StyledRun>,
    val level: Int = 0,
    val bulletPrefix: String? = null,
    val align: TextAlign = TextAlign.START,
    val isRtl: Boolean = false,
    val isTitle: Boolean = false,
    override val yOrder: Long = 0L,
  ) : PptSlideElement()

  data class ImageElement(
    val bitmap: Bitmap,
    val widthFraction: Float = 1f,
    override val yOrder: Long = 0L,
  ) : PptSlideElement()

  data class TableElement(
    val rows: List<List<String>>,
    override val yOrder: Long = 0L,
  ) : PptSlideElement()
}

data class PptSlide(
  val slideNumber: Int,
  val title: String,
  val elements: List<PptSlideElement> = emptyList(),
  val notes: String = "",
  val bgColorArgb: Int? = null,
  val hasAudioClip: Boolean = false,
  val isRtl: Boolean = false,
) {
  fun matchesQuery(queryLower: String): Boolean {
    if (title.lowercase().contains(queryLower)) return true
    if (notes.lowercase().contains(queryLower)) return true
    return elements.any { el ->
      when (el) {
        is PptSlideElement.TextBlock ->
          el.runs.joinToString("") { it.text }.lowercase().contains(queryLower)
        is PptSlideElement.TableElement ->
          el.rows.flatten().any { it.lowercase().contains(queryLower) }
        is PptSlideElement.ImageElement -> false
      }
    }
  }
}

internal object OfficeXmlUtils {
  fun containsRtlText(text: String): Boolean {
    for (ch in text) {
      val code = ch.code
      if (
        code in 0x0590..0x08FF ||
          code in 0xFB50..0xFDFF ||
          code in 0xFE70..0xFEFF
      ) {
        return true
      }
    }
    return false
  }

  fun newParser(bytes: ByteArray): XmlPullParser =
    Xml.newPullParser().apply {
      setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
      setInput(ByteArrayInputStream(bytes), "UTF-8")
    }

  fun attr(parser: XmlPullParser, localName: String): String {
    parser.getAttributeValue(null, localName)?.let { return it }
    for (i in 0 until parser.attributeCount) {
      val name = parser.getAttributeName(i)
      if (name == localName || name.endsWith(":$localName")) {
        return parser.getAttributeValue(i)
      }
    }
    return ""
  }

  fun parseRelationshipsMap(bytes: ByteArray, baseDir: String): Map<String, String> {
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

  fun parseRelationshipTypesMap(bytes: ByteArray): Map<String, String> {
    val map = mutableMapOf<String, String>()
    val parser = newParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG && parser.name?.substringAfter(':') == "Relationship") {
        val id = attr(parser, "Id")
        val type = attr(parser, "Type")
        if (id.isNotEmpty() && type.isNotEmpty()) {
          map[id] = type
        }
      }
      event = parser.next()
    }
    return map
  }

  fun normalizeZipPath(baseDir: String, target: String): String {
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

  fun extractTrailingNumber(path: String): Int {
    val match = Regex("(\\d+)\\.xml$").find(path)
    return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
  }

  fun parseArgbHex(raw: String): Int? {
    val clean = raw.trim().removePrefix("#")
    return when (clean.length) {
      6 -> runCatching { (0xFF000000L or clean.toLong(16)).toInt() }.getOrNull()
      8 -> runCatching { clean.toLong(16).toInt() }.getOrNull()
      else -> null
    }
  }
}
