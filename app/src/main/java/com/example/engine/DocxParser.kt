package com.example.engine

import android.graphics.Bitmap
import com.example.engine.OfficeXmlUtils.attr
import com.example.engine.OfficeXmlUtils.containsRtlText
import com.example.engine.OfficeXmlUtils.newParser
import com.example.engine.OfficeXmlUtils.parseRelationshipsMap
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

internal object DocxParser {

  private data class NumberingInfo(
    val isOrdered: Boolean,
  )

  fun parse(
    entries: Map<String, ByteArray>,
    decodeBitmap: (ByteArray, Int) -> Bitmap?,
  ): OfficeContent.WordDocument {
    val docBytes =
      entries["word/document.xml"]
        ?: throw IllegalStateException("Invalid DOCX: missing word/document.xml")

    return parseFromXml(
      docBytes = docBytes,
      stylesBytes = entries["word/styles.xml"],
      numberingBytes = entries["word/numbering.xml"],
      relsBytes = entries["word/_rels/document.xml.rels"],
      entries = entries,
      decodeBitmap = decodeBitmap,
    )
  }

  internal fun parseFromXml(
    docBytes: ByteArray,
    stylesBytes: ByteArray? = null,
    numberingBytes: ByteArray? = null,
    relsBytes: ByteArray? = null,
    entries: Map<String, ByteArray> = emptyMap(),
    decodeBitmap: (ByteArray, Int) -> Bitmap? = { _, _ -> null },
  ): OfficeContent.WordDocument {
    val headingStyleLevels = stylesBytes?.let(::parseDocxStyles) ?: emptyMap()
    val numberingFormats = numberingBytes?.let(::parseNumberingMap) ?: emptyMap()
    val relMap = relsBytes?.let { parseRelationshipsMap(it, "word") } ?: emptyMap()

    val blocks = mutableListOf<WordBlock>()
    val listCounters = mutableMapOf<Pair<String, Int>, Int>()
    val parser = newParser(docBytes)

    var totalWords = 0
    var skipDepth = 0
    var vanishInRun = false

    var paraCounter = 0
    var tableCounter = 0

    var tableDepth = 0
    var inTableRow = false
    var inTableCell = false
    var inTcPr = false
    var currentCellGridSpan = 1
    val tableRows = mutableListOf<MutableList<WordTableCell>>()
    var currentRow = mutableListOf<WordTableCell>()
    var currentCellText = StringBuilder()

    var paraDepth = 0
    var inParaProps = false
    var inRun = false
    var inRunProps = false

    var currentStyleId = ""
    var currentOutlineLevel: Int? = null
    var currentNumId = ""
    var currentIlvl = 0
    var currentAlign = TextAlign.START
    var currentBidi = false
    var currentParaIndex = -1
    val currentRuns = mutableListOf<StyledRun>()

    var runText = StringBuilder()
    var runBold = false
    var runItalic = false
    var runUnderline = false
    var runColor: String? = null
    var runRtl = false

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          if (name in setOf("Fallback", "instrText", "delText", "del", "moveFrom")) {
            skipDepth++
          } else if (skipDepth == 0) {
            when (name) {
              "tbl" -> {
                if (tableDepth == 0) tableRows.clear()
                tableDepth++
              }
              "tr" -> if (tableDepth == 1) {
                inTableRow = true
                currentRow = mutableListOf()
              }
              "tc" -> if (tableDepth == 1 && inTableRow) {
                inTableCell = true
                currentCellGridSpan = 1
                currentCellText = StringBuilder()
              }
              "tcPr" -> if (tableDepth == 1 && inTableCell) inTcPr = true
              "gridSpan" -> if (inTcPr) {
                currentCellGridSpan = attr(parser, "val").toIntOrNull()?.coerceAtLeast(1) ?: 1
              }
              "p" -> {
                if (tableDepth == 0) {
                  paraDepth++
                  if (paraDepth == 1) {
                    currentParaIndex = paraCounter++
                    currentStyleId = ""
                    currentOutlineLevel = null
                    currentNumId = ""
                    currentIlvl = 0
                    currentAlign = TextAlign.START
                    currentBidi = false
                    currentRuns.clear()
                  }
                }
              }
              "pPr" -> if (tableDepth == 0 && paraDepth == 1) inParaProps = true
              "pStyle" -> if (inParaProps) currentStyleId = attr(parser, "val")
              "outlineLvl" -> if (inParaProps) {
                currentOutlineLevel = attr(parser, "val").toIntOrNull()?.plus(1)
              }
              "numId" -> if (inParaProps) {
                currentNumId = attr(parser, "val")
              }
              "ilvl" -> if (inParaProps) {
                currentIlvl = attr(parser, "val").toIntOrNull()?.coerceIn(0, 4) ?: 0
              }
              "bidi" -> if (inParaProps) {
                val v = attr(parser, "val")
                if (v != "0" && v != "false") currentBidi = true
              }
              "jc" -> if (inParaProps) {
                currentAlign =
                  when (attr(parser, "val").lowercase(Locale.ROOT)) {
                    "center" -> TextAlign.CENTER
                    "right", "end" -> TextAlign.END
                    "left", "start" -> TextAlign.START
                    else -> TextAlign.START
                  }
              }
              "r" -> if (paraDepth >= 1 || inTableCell) {
                inRun = true
                vanishInRun = false
                runText = StringBuilder()
                runBold = false
                runItalic = false
                runUnderline = false
                runColor = null
                runRtl = false
              }
              "rPr" -> if (inRun) inRunProps = true
              "vanish" -> if (inRunProps) {
                val v = attr(parser, "val")
                if (v != "0" && v != "false") vanishInRun = true
              }
              "rtl" -> if (inRunProps) {
                val v = attr(parser, "val")
                if (v != "0" && v != "false") runRtl = true
              }
              "b", "bCs" -> if (inRunProps) {
                val v = attr(parser, "val")
                runBold = v != "0" && v != "false"
              }
              "i", "iCs" -> if (inRunProps) {
                val v = attr(parser, "val")
                runItalic = v != "0" && v != "false"
              }
              "u" -> if (inRunProps) {
                val v = attr(parser, "val")
                runUnderline = v != "none"
              }
              "color" -> if (inRunProps) {
                val hex = attr(parser, "val")
                if (hex.length == 6 && !hex.equals("auto", ignoreCase = true)) {
                  runColor = hex
                }
              }
              "t" -> if (inRun && !vanishInRun) {
                runText.append(parser.nextText())
              }
              "tab" -> if (inRun && !vanishInRun) runText.append("    ")
              "br" -> {
                val brType = attr(parser, "type")
                if (brType.equals("page", ignoreCase = true) && tableDepth == 0) {
                  if (blocks.isNotEmpty() && blocks.last() !is WordBlock.PageBreak) {
                    blocks.add(WordBlock.PageBreak)
                  }
                } else if (inRun && !vanishInRun) {
                  runText.append("\n")
                }
              }
              "lastRenderedPageBreak" -> if (tableDepth == 0) {
                if (blocks.isNotEmpty() && blocks.last() !is WordBlock.PageBreak) {
                  blocks.add(WordBlock.PageBreak)
                }
              }
              "blip" -> if (tableDepth == 0) {
                val embedId = attr(parser, "embed")
                val mediaPath = relMap[embedId]
                val imgBytes = mediaPath?.let { entries[it] }
                if (imgBytes != null) {
                  decodeBitmap(imgBytes, 1280)?.let { bmp ->
                    if (bmp.width >= 24 && bmp.height >= 24) {
                      blocks.add(
                        WordBlock.ImageBlock(
                          bitmap = bmp,
                          isSmallIcon = bmp.width <= 96 && bmp.height <= 96,
                        )
                      )
                    }
                  }
                }
              }
            }
          }
        }
        XmlPullParser.END_TAG -> {
          if (name in setOf("Fallback", "instrText", "delText", "del", "moveFrom")) {
            if (skipDepth > 0) skipDepth--
          } else if (skipDepth == 0) {
            when (name) {
              "tcPr" -> inTcPr = false
              "rPr" -> inRunProps = false
              "pPr" -> inParaProps = false
              "r" -> {
                if (inRun) {
                  if (!vanishInRun) {
                    val txt = runText.toString()
                    if (txt.isNotEmpty()) {
                      if (inTableCell) {
                        currentCellText.append(txt)
                      } else if (paraDepth >= 1) {
                        if (runRtl) currentBidi = true
                        currentRuns.add(StyledRun(txt, runBold, runItalic, runUnderline, runColor))
                      }
                    }
                  }
                  inRun = false
                  vanishInRun = false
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
                      val isRtl = currentBidi || containsRtlText(fullText)
                      val headingLevel =
                        currentOutlineLevel?.takeIf { it in 1..3 }
                          ?: headingStyleLevels[currentStyleId]
                          ?: inferHeadingFromStyleName(currentStyleId)
                      val editId = "p:$currentParaIndex"
                      if (headingLevel > 0) {
                        blocks.add(
                          WordBlock.Heading(
                            level = headingLevel,
                            text = fullText,
                            align = currentAlign,
                            isRtl = isRtl,
                            editId = editId,
                          )
                        )
                      } else {
                        val hasNum = currentNumId.isNotEmpty() && currentNumId != "0"
                        val bulletPrefix =
                          if (hasNum) {
                            val isOrdered = numberingFormats[currentNumId]?.isOrdered == true
                            if (isOrdered) {
                              val key = currentNumId to currentIlvl
                              val nextNum = (listCounters[key] ?: 0) + 1
                              listCounters[key] = nextNum
                              "$nextNum."
                            } else {
                              if (currentIlvl > 0) "◦" else "•"
                            }
                          } else {
                            null
                          }
                        blocks.add(
                          WordBlock.Paragraph(
                            runs = currentRuns.toList(),
                            isBullet = hasNum,
                            bulletPrefix = bulletPrefix,
                            indentLevel = currentIlvl,
                            align = currentAlign,
                            isRtl = isRtl,
                            editId = editId,
                          )
                        )
                      }
                    }
                  }
                  if (paraDepth > 0) paraDepth--
                }
              }
              "tc" -> if (tableDepth == 1 && inTableCell) {
                val cellText = currentCellText.toString().trim()
                if (cellText.isNotEmpty()) {
                  totalWords += cellText.split(Regex("\\s+")).count { it.isNotBlank() }
                }
                currentRow.add(WordTableCell(text = cellText, colSpan = currentCellGridSpan))
                inTableCell = false
              }
              "tr" -> if (tableDepth == 1 && inTableRow) {
                if (currentRow.any { it.text.isNotBlank() }) {
                  tableRows.add(currentRow.toMutableList())
                }
                inTableRow = false
              }
              "tbl" -> {
                if (tableDepth > 0) tableDepth--
                if (tableDepth == 0) {
                  val tIdx = tableCounter++
                  if (tableRows.isNotEmpty()) {
                    blocks.add(WordBlock.Table(rows = tableRows.toList(), tableIndex = tIdx))
                  }
                }
              }
            }
          }
        }
      }
      event = parser.next()
    }

    return OfficeContent.WordDocument(blocks = blocks, wordCount = totalWords)
  }

  private fun parseNumberingMap(bytes: ByteArray): Map<String, NumberingInfo> {
    val abstractOrdered = mutableMapOf<String, Boolean>()
    val numToAbstract = mutableMapOf<String, String>()
    val parser = newParser(bytes)
    var currentAbstractId = ""
    var currentNumId = ""
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when (name) {
            "abstractNum" -> currentAbstractId = attr(parser, "abstractNumId")
            "numFmt" -> if (currentAbstractId.isNotEmpty() && currentAbstractId !in abstractOrdered) {
              val fmt = attr(parser, "val").lowercase(Locale.ROOT)
              abstractOrdered[currentAbstractId] = fmt != "bullet" && fmt != "none"
            }
            "num" -> currentNumId = attr(parser, "numId")
            "abstractNumId" -> if (currentNumId.isNotEmpty()) {
              val absId = attr(parser, "val")
              if (absId.isNotEmpty()) numToAbstract[currentNumId] = absId
            }
          }
        }
        XmlPullParser.END_TAG -> {
          if (name == "abstractNum") currentAbstractId = ""
          else if (name == "num") currentNumId = ""
        }
      }
      event = parser.next()
    }
    return numToAbstract.mapValues { (_, absId) ->
      NumberingInfo(isOrdered = abstractOrdered[absId] == true)
    }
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
}
