package com.example.engine

import com.example.engine.OfficeXmlUtils.attr
import com.example.engine.OfficeXmlUtils.containsRtlText
import com.example.engine.OfficeXmlUtils.extractTrailingNumber
import com.example.engine.OfficeXmlUtils.newParser
import com.example.engine.OfficeXmlUtils.parseArgbHex
import com.example.engine.OfficeXmlUtils.parseRelationshipsMap
import org.xmlpull.v1.XmlPullParser
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

internal object XlsxParser {

  private data class ExcelFontInfo(
    val isBold: Boolean = false,
    val colorArgb: Int? = null,
  )

  private data class ExcelXfStyle(
    val numFmtId: Int = 0,
    val formatCode: String = "",
    val isDate: Boolean = false,
    val isBold: Boolean = false,
    val bgColorArgb: Int? = null,
    val textColorArgb: Int? = null,
    val align: TextAlign = TextAlign.START,
  )

  private data class ExcelMergeRange(
    val startRow: Int,
    val startCol: Int,
    val endRow: Int,
    val endCol: Int,
  )

  private data class ParsedCellData(
    val display: String,
    val raw: String,
    val isBold: Boolean,
    val isNumeric: Boolean,
    val align: TextAlign,
    val bgColorArgb: Int?,
    val textColorArgb: Int?,
  )

  fun parse(entries: Map<String, ByteArray>): OfficeContent.ExcelWorkbook {
    val sharedStrings = entries["xl/sharedStrings.xml"]?.let(::parseSharedStrings) ?: emptyList()
    val xfStyles = entries["xl/styles.xml"]?.let(::parseExcelStyles) ?: emptyList()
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
        parseWorksheet(title, bytes, sharedStrings, xfStyles, zipPath = path)
      }

    return OfficeContent.ExcelWorkbook(sheets = sheets)
  }

  internal fun parseSharedStrings(bytes: ByteArray): List<String> {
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

  private fun parseExcelStyles(bytes: ByteArray): List<ExcelXfStyle> {
    val customNumFmts = mutableMapOf<Int, String>()
    val fonts = mutableListOf<ExcelFontInfo>()
    val fills = mutableListOf<Int?>()
    val xfStyles = mutableListOf<ExcelXfStyle>()

    val builtinDateIds = setOf(14, 15, 16, 17, 18, 19, 20, 21, 22, 45, 46, 47)

    val parser = newParser(bytes)
    var inFonts = false
    var inFont = false
    var fontBold = false
    var fontColor: Int? = null

    var inFills = false
    var inFill = false
    var fillPattern = ""
    var fillBgColor: Int? = null

    var inCellXfs = false
    var inXf = false
    var xfNumFmtId = 0
    var xfFontId = 0
    var xfFillId = 0
    var xfAlign = TextAlign.START

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when (name) {
            "numFmt" -> {
              val id = attr(parser, "numFmtId").toIntOrNull()
              val code = attr(parser, "formatCode")
              if (id != null) {
                customNumFmts[id] = code
              }
            }
            "fonts" -> inFonts = true
            "font" -> if (inFonts) {
              inFont = true
              fontBold = false
              fontColor = null
            }
            "b" -> if (inFont) {
              val v = attr(parser, "val")
              fontBold = v != "0" && v != "false"
            }
            "color" -> if (inFont) {
              val rgb = attr(parser, "rgb")
              val argb = parseArgbHex(rgb)
              if (argb != null && rgb != "00000000" && !rgb.equals("FF000000", ignoreCase = true)) {
                fontColor = argb
              }
            }
            "fills" -> inFills = true
            "fill" -> if (inFills) {
              inFill = true
              fillPattern = ""
              fillBgColor = null
            }
            "patternFill" -> if (inFill) {
              fillPattern = attr(parser, "patternType")
            }
            "fgColor" -> if (inFill && fillPattern.equals("solid", ignoreCase = true)) {
              val rgb = attr(parser, "rgb")
              val argb = parseArgbHex(rgb)
              if (argb != null && rgb != "00000000" && !rgb.equals("FFFFFFFF", ignoreCase = true)) {
                fillBgColor = argb
              }
            }
            "cellXfs" -> inCellXfs = true
            "xf" -> if (inCellXfs) {
              inXf = true
              xfNumFmtId = attr(parser, "numFmtId").toIntOrNull() ?: 0
              xfFontId = attr(parser, "fontId").toIntOrNull() ?: 0
              xfFillId = attr(parser, "fillId").toIntOrNull() ?: 0
              xfAlign = TextAlign.START
            }
            "alignment" -> if (inXf) {
              xfAlign =
                when (attr(parser, "horizontal").lowercase(Locale.ROOT)) {
                  "center", "centercontinuous" -> TextAlign.CENTER
                  "right" -> TextAlign.END
                  else -> TextAlign.START
                }
            }
          }
        }
        XmlPullParser.END_TAG -> {
          when (name) {
            "font" -> if (inFont) {
              fonts.add(ExcelFontInfo(isBold = fontBold, colorArgb = fontColor))
              inFont = false
            }
            "fonts" -> inFonts = false
            "fill" -> if (inFill) {
              fills.add(fillBgColor)
              inFill = false
            }
            "fills" -> inFills = false
            "xf" -> if (inXf) {
              val rawFmt = customNumFmts[xfNumFmtId] ?: builtinFormatCode(xfNumFmtId)
              val isDate =
                xfNumFmtId in builtinDateIds ||
                  (rawFmt.isNotEmpty() && looksLikeDateFormat(rawFmt.lowercase(Locale.ROOT)))
              val fontInfo = fonts.getOrNull(xfFontId)
              val fillColor = fills.getOrNull(xfFillId)
              xfStyles.add(
                ExcelXfStyle(
                  numFmtId = xfNumFmtId,
                  formatCode = rawFmt,
                  isDate = isDate,
                  isBold = fontInfo?.isBold == true,
                  bgColorArgb = fillColor,
                  textColorArgb = fontInfo?.colorArgb,
                  align = xfAlign,
                )
              )
              inXf = false
            }
            "cellXfs" -> inCellXfs = false
          }
        }
      }
      event = parser.next()
    }
    return xfStyles
  }

  private fun builtinFormatCode(id: Int): String =
    when (id) {
      1 -> "0"
      2 -> "0.00"
      3 -> "#,##0"
      4 -> "#,##0.00"
      9 -> "0%"
      10 -> "0.00%"
      11 -> "0.00E+00"
      14, 15, 16, 17 -> "yyyy-MM-dd"
      18, 19, 20, 21 -> "HH:mm"
      22 -> "yyyy-MM-dd HH:mm"
      37, 38 -> "#,##0"
      39, 40, 41, 42, 43, 44 -> "#,##0.00"
      45, 46, 47 -> "mm:ss"
      else -> ""
    }

  private fun looksLikeDateFormat(code: String): Boolean {
    val cleaned = code.replace(Regex("\\[[^]]*]"), "").replace(Regex("\"[^\"]*\""), "")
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
    xfStyles: List<ExcelXfStyle> = emptyList(),
    zipPath: String = "",
  ): ExcelSheet {
    val rowsSparse = mutableListOf<Pair<Int, MutableMap<Int, ParsedCellData>>>()
    val explicitColWidths = mutableMapOf<Int, Int>()
    val mergedRanges = mutableListOf<ExcelMergeRange>()
    var maxColIdx = 0
    var xmlRightToLeft = false
    var rtlTextCharsCount = 0
    var ltrTextCharsCount = 0

    val parser = newParser(bytes)
    var currentRowNum = 0
    var currentRowMap: MutableMap<Int, ParsedCellData>? = null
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
            "sheetView" -> {
              val rtlAttr = attr(parser, "rightToLeft")
              if (rtlAttr == "1" || rtlAttr.equals("true", ignoreCase = true)) {
                xmlRightToLeft = true
              }
            }
            "col" -> {
              val min = attr(parser, "min").toIntOrNull()?.minus(1)
              val max = attr(parser, "max").toIntOrNull()?.minus(1)
              val width = attr(parser, "width").toDoubleOrNull()
              if (min != null && max != null && width != null && width > 0.0) {
                val widthDp = (width * 8.5 + 16).toInt().coerceIn(72, 260)
                for (c in min..minOf(max, 80)) {
                  explicitColWidths[c] = widthDp
                }
              }
            }
            "mergeCell" -> {
              val ref = attr(parser, "ref")
              parseMergeRange(ref)?.let { mergedRanges.add(it) }
            }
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
              val (rowFromRef, colFromRef) = parseCellCoordinates(cellRef)
              val colIdx = if (colFromRef >= 0) colFromRef else sequentialColIdx
              if (rowFromRef > 0) currentRowNum = rowFromRef
              sequentialColIdx = colIdx + 1

              if (colIdx >= 0 && currentRowMap != null) {
                val style = xfStyles.getOrNull(cellStyleIdx)
                val (display, raw, isNum) =
                  resolveCellValue(
                    cellType = cellType,
                    cellValue = cellValue,
                    inlineText = inlineText.toString(),
                    sharedStrings = sharedStrings,
                    style = style,
                  )
                if (display.isNotEmpty()) {
                  if (containsRtlText(display)) rtlTextCharsCount++ else if (display.any { it.isLetter() }) ltrTextCharsCount++
                  currentRowMap[colIdx] =
                    ParsedCellData(
                      display = display,
                      raw = raw,
                      isBold = style?.isBold == true,
                      isNumeric = isNum,
                      align = style?.align ?: TextAlign.START,
                      bgColorArgb = style?.bgColorArgb,
                      textColorArgb = style?.textColorArgb,
                    )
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

    // Include merged range column bounds so merged banners don't truncate
    for (range in mergedRanges) {
      if (range.endCol in 0..79 && range.endCol > maxColIdx) {
        val anchorHasContent =
          rowsSparse.any { (r, map) -> r == range.startRow && map.containsKey(range.startCol) }
        if (anchorHasContent) {
          maxColIdx = maxOf(maxColIdx, range.endCol)
        }
      }
    }

    val colCount = (maxColIdx + 1).coerceIn(1, 80)
    val columnHeaders = (0 until colCount).map(::indexToColumnName)

    val mergeStarts = mutableMapOf<Pair<Int, Int>, ExcelMergeRange>()
    val mergeShadows = mutableSetOf<Pair<Int, Int>>()
    for (range in mergedRanges) {
      val clampedEndCol = range.endCol.coerceAtMost(colCount - 1)
      if (range.startCol in 0 until colCount && clampedEndCol >= range.startCol) {
        val normalized = range.copy(endCol = clampedEndCol)
        mergeStarts[range.startRow to range.startCol] = normalized
        for (r in range.startRow..range.endRow) {
          for (c in range.startCol..clampedEndCol) {
            if (r != range.startRow || c != range.startCol) {
              mergeShadows.add(r to c)
            }
          }
        }
      }
    }

    val colMaxChars = IntArray(colCount) { 4 }
    val denseRows =
      rowsSparse.map { (rowNum, rowMap) ->
        val cells =
          (0 until colCount).map { col ->
            val key = rowNum to col
            val mergeStart = mergeStarts[key]
            val isShadow = key in mergeShadows
            val data = rowMap[col]
            val colSpan = if (mergeStart != null) (mergeStart.endCol - mergeStart.startCol + 1) else 1
            val rowSpan = if (mergeStart != null) (mergeStart.endRow - mergeStart.startRow + 1) else 1

            // Do not let wide merged header/title cells blow up Column A's individual width
            if (data != null && colSpan == 1 && !isShadow) {
              val longestLine = data.display.lines().maxOfOrNull { it.length } ?: data.display.length
              if (longestLine > colMaxChars[col]) {
                colMaxChars[col] = longestLine
              }
            }

            ExcelCell(
              value = data?.display.orEmpty(),
              rawValue = data?.raw.orEmpty(),
              isBold = data?.isBold == true,
              isNumeric = data?.isNumeric == true,
              align = data?.align ?: TextAlign.START,
              bgColorArgb = data?.bgColorArgb,
              textColorArgb = data?.textColorArgb,
              colSpan = colSpan,
              rowSpan = rowSpan,
              isMergedShadow = isShadow,
            )
          }
        ExcelRow(rowNumber = rowNum, cells = cells)
      }

    val colWidths =
      (0 until colCount).map { col ->
        val contentSuggested = (colMaxChars[col] * 9 + 26).coerceIn(82, 220)
        val xmlHint = explicitColWidths[col]
        if (xmlHint != null) {
          maxOf(contentSuggested.coerceAtMost(190), xmlHint.coerceIn(76, 220))
        } else {
          contentSuggested
        }
      }

    val isSheetRtl = xmlRightToLeft || (rtlTextCharsCount > ltrTextCharsCount && rtlTextCharsCount >= 2)

    return ExcelSheet(
      name = title,
      columnHeaders = columnHeaders,
      columnWidthsDp = colWidths,
      rows = denseRows,
      maxCols = colCount,
      isRtl = isSheetRtl,
      zipPath = zipPath,
    )
  }

  private fun resolveCellValue(
    cellType: String,
    cellValue: String,
    inlineText: String,
    sharedStrings: List<String>,
    style: ExcelXfStyle?,
  ): Triple<String, String, Boolean> {
    return when (cellType) {
      "s" -> {
        val strIdx = cellValue.toIntOrNull()
        val txt =
          if (strIdx != null && strIdx in sharedStrings.indices) sharedStrings[strIdx] else ""
        Triple(txt, txt, false)
      }
      "inlineStr" -> Triple(inlineText, inlineText, false)
      "b" -> {
        val b = if (cellValue == "1") "TRUE" else "FALSE"
        Triple(b, b, false)
      }
      "str", "e" -> Triple(cellValue, cellValue, false)
      else -> {
        val formatted = formatNumericOrDateCell(cellValue, style)
        val rawClean = formatGeneralNumber(cellValue)
        Triple(formatted, rawClean, formatted.isNotEmpty() && style?.isDate != true)
      }
    }
  }

  internal fun formatNumericOrDateCell(raw: String, formatCode: String = "", isDate: Boolean = false): String {
    if (raw.isBlank()) return ""
    val num = raw.toDoubleOrNull() ?: return raw
    if (isDate && num >= 0.0 && num < 2958466.0) {
      return if (num < 1.0) formatExcelSerialTime(num) else formatExcelSerialDate(num)
    }
    if (formatCode.isNotBlank()) {
      applyNumberFormatCode(num, formatCode)?.let { return it }
    }
    return formatGeneralNumber(raw)
  }

  private fun formatNumericOrDateCell(raw: String, style: ExcelXfStyle?): String =
    formatNumericOrDateCell(
      raw = raw,
      formatCode = style?.formatCode.orEmpty(),
      isDate = style?.isDate == true,
    )

  private fun formatGeneralNumber(raw: String): String {
    if (raw.isBlank()) return ""
    val num = raw.toDoubleOrNull() ?: return raw
    return runCatching {
      val bd =
        if (abs(num) >= 1e-6 && abs(num) < 1e12) {
          BigDecimal.valueOf(num).round(MathContext(10, RoundingMode.HALF_UP)).stripTrailingZeros()
        } else {
          BigDecimal.valueOf(num).stripTrailingZeros()
        }
      bd.toPlainString()
    }.getOrDefault(raw)
  }

  private fun applyNumberFormatCode(num: Double, formatCode: String): String? {
    val primary =
      formatCode
        .substringBefore(';')
        .replace(Regex("\\[[^]]*]"), "")
        .replace(Regex("\"[^\"]*\""), "")
        .replace(Regex("_."), "")
        .replace(Regex("\\*."), "")
        .trim()
    if (primary.isEmpty() || primary.equals("General", ignoreCase = true) || primary == "@") {
      return null
    }
    val symbols = DecimalFormatSymbols(Locale.US)
    return runCatching {
      if (primary.contains('%')) {
        val decMatch = Regex("\\.([0#]+)").find(primary)
        val decimals = (decMatch?.groupValues?.getOrNull(1)?.length ?: 0).coerceIn(0, 4)
        val pattern = if (decimals == 0) "0'%'" else "0." + "0".repeat(decimals) + "'%'"
        DecimalFormat(pattern, symbols).format(num * 100.0)
      } else if (primary.contains('0') || primary.contains('#')) {
        val useGrouping = primary.contains(',')
        val decMatch = Regex("\\.([0#]+)").find(primary)
        val decimals = (decMatch?.groupValues?.getOrNull(1)?.length ?: 0).coerceIn(0, 6)
        val intPart = if (useGrouping) "#,##0" else "0"
        val fracPart = if (decimals == 0) "" else "." + "0".repeat(decimals)
        DecimalFormat(intPart + fracPart, symbols).format(num)
      } else {
        null
      }
    }.getOrNull()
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

  private fun formatExcelSerialTime(serial: Double): String {
    val totalMinutes = ((serial - serial.toInt()) * 24.0 * 60.0 + 0.5).toInt()
    val hours = (totalMinutes / 60) % 24
    val minutes = totalMinutes % 60
    return String.format(Locale.US, "%02d:%02d", hours, minutes)
  }

  private fun parseMergeRange(ref: String): ExcelMergeRange? {
    val parts = ref.split(':')
    if (parts.size != 2) return null
    val (r1, c1) = parseCellCoordinates(parts[0])
    val (r2, c2) = parseCellCoordinates(parts[1])
    if (r1 <= 0 || c1 < 0 || r2 < r1 || c2 < c1) return null
    return ExcelMergeRange(r1, c1, r2, c2)
  }

  private fun parseCellCoordinates(ref: String): Pair<Int, Int> {
    if (ref.isEmpty()) return -1 to -1
    var col = 0
    var rowStart = -1
    for (i in ref.indices) {
      val ch = ref[i]
      if (ch in 'A'..'Z') {
        col = col * 26 + (ch - 'A' + 1)
      } else if (ch in 'a'..'z') {
        col = col * 26 + (ch - 'a' + 1)
      } else if (ch in '0'..'9') {
        rowStart = i
        break
      } else {
        break
      }
    }
    val row = if (rowStart >= 0) ref.substring(rowStart).toIntOrNull() ?: -1 else -1
    return row to (if (col > 0) col - 1 else -1)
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
}
