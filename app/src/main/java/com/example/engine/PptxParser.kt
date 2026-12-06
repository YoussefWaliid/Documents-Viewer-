package com.example.engine

import android.graphics.Bitmap
import com.example.engine.OfficeXmlUtils.attr
import com.example.engine.OfficeXmlUtils.containsRtlText
import com.example.engine.OfficeXmlUtils.extractTrailingNumber
import com.example.engine.OfficeXmlUtils.newParser
import com.example.engine.OfficeXmlUtils.parseArgbHex
import com.example.engine.OfficeXmlUtils.parseRelationshipTypesMap
import com.example.engine.OfficeXmlUtils.parseRelationshipsMap
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

internal object PptxParser {

  private enum class BulletMode {
    INHERIT,
    NONE,
    CHAR,
    NUMBERED,
  }

  fun parse(
    entries: Map<String, ByteArray>,
    decodeBitmap: (ByteArray, Int) -> Bitmap?,
  ): OfficeContent.PowerPointDeck {
    val presRels =
      entries["ppt/_rels/presentation.xml.rels"]?.let { parseRelationshipsMap(it, "ppt") }
        ?: emptyMap()

    val (orderedSlidePaths, slideSize) =
      entries["ppt/presentation.xml"]?.let { parsePresentationMeta(it, presRels) }
        ?: (emptyList<String>() to (12_192_000L to 6_858_000L))
    val (slideWidthEmu, slideHeightEmu) = slideSize
    val slideAspectRatio =
      if (slideWidthEmu > 0L && slideHeightEmu > 0L) {
        (slideWidthEmu.toFloat() / slideHeightEmu.toFloat()).coerceIn(1.1f, 2.2f)
      } else {
        16f / 9f
      }

    val resolvedPaths =
      orderedSlidePaths.ifEmpty {
        entries.keys
          .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
          .sortedBy { extractTrailingNumber(it) }
      }

    val slides =
      buildList {
        resolvedPaths.forEachIndexed { idx, slidePath ->
          val slideBytes = entries[slidePath]
          if (slideBytes != null) {
            val fileName = slidePath.substringAfterLast('/')
            val relsPath = "ppt/slides/_rels/$fileName.rels"
            val relsBytes = entries[relsPath]
            val slideRels =
              relsBytes?.let { parseRelationshipsMap(it, "ppt/slides") } ?: emptyMap()
            val slideRelTypes =
              relsBytes?.let { parseRelationshipTypesMap(it) } ?: emptyMap()

            val notesPath = slideRels.values.firstOrNull { it.contains("notesSlide") }
            val notesText = notesPath?.let { entries[it] }?.let(::extractAllPptText).orEmpty()

            add(
              parseSlideXml(
                slideNumber = idx + 1,
                bytes = slideBytes,
                slideRels = slideRels,
                slideRelTypes = slideRelTypes,
                entries = entries,
                notes = notesText,
                slideWidthEmu = slideWidthEmu,
                decodeBitmap = decodeBitmap,
              )
            )
          }
        }
      }

    return OfficeContent.PowerPointDeck(
      slides = slides,
      slideAspectRatio = slideAspectRatio,
    )
  }

  private fun parsePresentationMeta(
    bytes: ByteArray,
    presRels: Map<String, String>,
  ): Pair<List<String>, Pair<Long, Long>> {
    val paths = mutableListOf<String>()
    var slideWidth = 12_192_000L
    var slideHeight = 6_858_000L
    val parser = newParser(bytes)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      if (event == XmlPullParser.START_TAG) {
        when (parser.name?.substringAfter(':')) {
          "sldId" -> {
            val rId = attr(parser, "id")
            presRels[rId]?.let { paths.add(it) }
          }
          "sldSz" -> {
            val cx = attr(parser, "cx").toLongOrNull()
            val cy = attr(parser, "cy").toLongOrNull()
            if (cx != null && cx > 0L) slideWidth = cx
            if (cy != null && cy > 0L) slideHeight = cy
          }
        }
      }
      event = parser.next()
    }
    return paths to (slideWidth to slideHeight)
  }

  private fun parseSlideXml(
    slideNumber: Int,
    bytes: ByteArray,
    slideRels: Map<String, String>,
    slideRelTypes: Map<String, String>,
    entries: Map<String, ByteArray>,
    notes: String,
    slideWidthEmu: Long,
    decodeBitmap: (ByteArray, Int) -> Bitmap?,
  ): PptSlide {
    var titleText = ""
    var slideBgArgb: Int? = null
    var hasAudioClip = false
    val elements = mutableListOf<PptSlideElement>()

    val parser = newParser(bytes)
    var inBg = false
    var spDepth = 0
    var inTxBody = false
    var isTitleShape = false
    var shapeY = 0L

    var inPic = false
    var picName = ""
    var picDescr = ""
    var picHasMedia = false
    var picEmbedId = ""
    var picCx = 0L
    var picY = 0L

    var inTable = false
    var inTableRow = false
    var inTableCell = false
    var tableY = 0L
    val currentTable = mutableListOf<MutableList<String>>()
    var currentRow = mutableListOf<String>()
    var currentCellText = StringBuilder()

    var inParagraph = false
    var currentLevel = 0
    var currentAlign = TextAlign.START
    var currentRtl: Boolean? = null
    var bulletMode = BulletMode.INHERIT
    var bulletChar = ""
    var autoNumIndex = 1
    var inPPr = false
    var inRun = false
    var inRunProps = false
    var runBold = false
    var runItalic = false
    var runUnderline = false
    var runColorHex: String? = null
    var runText = StringBuilder()
    val currentRuns = mutableListOf<StyledRun>()

    var inAlternateFallback = 0
    var rtlCharsTotal = 0
    var ltrCharsTotal = 0
    var orderCounter = 0L

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          if (name == "Fallback") {
            inAlternateFallback++
          } else if (inAlternateFallback == 0) {
            when (name) {
              "bg" -> inBg = true
              "srgbClr" -> {
                val hex = attr(parser, "val")
                if (inBg && slideBgArgb == null) {
                  slideBgArgb = parseArgbHex(hex)
                } else if (inRunProps && hex.length == 6) {
                  runColorHex = hex
                }
              }
              "sp" -> {
                spDepth++
                isTitleShape = false
                shapeY = (++orderCounter) * 1000L
              }
              "pic" -> {
                inPic = true
                picName = ""
                picDescr = ""
                picHasMedia = false
                picEmbedId = ""
                picCx = 0L
                picY = (++orderCounter) * 1000L
              }
              "cNvPr" -> if (inPic) {
                picName = attr(parser, "name")
                picDescr = attr(parser, "descr")
              }
              "audioFile", "wavAudioFile", "videoFile", "audioCd", "quickTimeFile" -> {
                hasAudioClip = true
                if (inPic) picHasMedia = true
              }
              "off" -> {
                val y = attr(parser, "y").toLongOrNull()
                if (y != null && y >= 0L) {
                  if (inPic) picY = y
                  else if (spDepth > 0 && !inTable) shapeY = y
                  else if (inTable) tableY = y
                }
              }
              "ext" -> if (inPic) {
                val cx = attr(parser, "cx").toLongOrNull()
                if (cx != null && cx > 0L) picCx = cx
              }
              "ph" -> if (spDepth > 0) {
                val phType = attr(parser, "type")
                if (phType == "title" || phType == "ctrTitle") {
                  isTitleShape = true
                }
              }
              "txBody" -> {
                inTxBody = true
                autoNumIndex = 1
              }
              "tbl" -> {
                inTable = true
                tableY = if (shapeY > 0L) shapeY else (++orderCounter) * 1000L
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
                currentAlign = TextAlign.START
                currentRtl = null
                bulletMode = BulletMode.INHERIT
                bulletChar = ""
                currentRuns.clear()
              }
              "pPr" -> if (inParagraph) {
                inPPr = true
                currentLevel = attr(parser, "lvl").toIntOrNull()?.coerceIn(0, 4) ?: 0
                currentAlign =
                  when (attr(parser, "algn").lowercase(Locale.ROOT)) {
                    "ctr" -> TextAlign.CENTER
                    "r" -> TextAlign.END
                    "l" -> TextAlign.START
                    else -> TextAlign.START
                  }
                val rtlAttr = attr(parser, "rtl")
                if (rtlAttr.isNotEmpty()) {
                  currentRtl = rtlAttr == "1" || rtlAttr.equals("true", ignoreCase = true)
                }
              }
              "buNone" -> if (inPPr) bulletMode = BulletMode.NONE
              "buChar" -> if (inPPr) {
                bulletMode = BulletMode.CHAR
                bulletChar = attr(parser, "char")
              }
              "buAutoNum" -> if (inPPr) {
                bulletMode = BulletMode.NUMBERED
                val startAt = attr(parser, "startAt").toIntOrNull()
                if (startAt != null && autoNumIndex == 1) autoNumIndex = startAt
              }
              "r" -> if (inParagraph) {
                inRun = true
                runBold = false
                runItalic = false
                runUnderline = false
                runColorHex = null
                runText = StringBuilder()
              }
              "rPr" -> if (inRun || inParagraph) {
                inRunProps = true
                val b = attr(parser, "b")
                val i = attr(parser, "i")
                val u = attr(parser, "u")
                if (b == "1" || b == "true") runBold = true
                if (i == "1" || i == "true") runItalic = true
                if (u.isNotEmpty() && u != "none") runUnderline = true
              }
              "t" -> if (inParagraph) {
                runText.append(parser.nextText())
              }
              "br" -> if (inParagraph) {
                if (inRun) runText.append('\n')
                else currentRuns.add(StyledRun("\n"))
              }
              "blip" -> if (inPic && !inBg) {
                val embed = attr(parser, "embed")
                if (embed.isNotEmpty()) {
                  val relType = slideRelTypes[embed].orEmpty()
                  if (relType.contains("audio") || relType.contains("video")) {
                    picHasMedia = true
                  } else {
                    picEmbedId = embed
                  }
                }
              }
            }
          }
        }
        XmlPullParser.END_TAG -> {
          if (name == "Fallback") {
            if (inAlternateFallback > 0) inAlternateFallback--
          } else if (inAlternateFallback == 0) {
            when (name) {
              "bg" -> inBg = false
              "pPr" -> inPPr = false
              "rPr" -> inRunProps = false
              "r" -> if (inRun) {
                val txt = runText.toString()
                if (txt.isNotEmpty()) {
                  currentRuns.add(
                    StyledRun(
                      text = txt,
                      bold = runBold,
                      italic = runItalic,
                      underline = runUnderline,
                      colorHex = runColorHex,
                    )
                  )
                }
                inRun = false
              }
              "p" -> if (inParagraph) {
                val fullText = currentRuns.joinToString("") { it.text }.trim()
                if (fullText.isNotEmpty()) {
                  if (containsRtlText(fullText)) rtlCharsTotal++ else if (fullText.any { it.isLetter() }) ltrCharsTotal++
                  if (inTableCell) {
                    if (currentCellText.isNotEmpty()) currentCellText.append('\n')
                    currentCellText.append(fullText)
                  } else if (isTitleShape && titleText.isEmpty()) {
                    titleText = fullText
                  } else {
                    val isParaRtl = currentRtl ?: containsRtlText(fullText)
                    val prefix =
                      resolvePptBulletPrefix(
                        bulletMode = bulletMode,
                        bulletChar = bulletChar,
                        level = currentLevel,
                        rawText = fullText,
                        isTitle = isTitleShape,
                        autoNumber = autoNumIndex,
                      )
                    if (bulletMode == BulletMode.NUMBERED) autoNumIndex++
                    elements.add(
                      PptSlideElement.TextBlock(
                        runs = currentRuns.toList(),
                        level = currentLevel,
                        bulletPrefix = prefix,
                        align = currentAlign,
                        isRtl = isParaRtl,
                        isTitle = isTitleShape,
                        yOrder = shapeY,
                      )
                    )
                  }
                }
                inParagraph = false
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
                  elements.add(
                    PptSlideElement.TableElement(
                      rows = currentTable.toList(),
                      yOrder = tableY,
                    )
                  )
                }
                inTable = false
              }
              "txBody" -> inTxBody = false
              "pic" -> if (inPic) {
                val looksLikeAudioPlaceholder =
                  picHasMedia ||
                    isLikelyAudioPlaceholder(picName, picDescr, slideRelTypes)
                if (!looksLikeAudioPlaceholder && picEmbedId.isNotEmpty()) {
                  val mediaPath = slideRels[picEmbedId]
                  val imgBytes = mediaPath?.let { entries[it] }
                  val imageCount = elements.count { it is PptSlideElement.ImageElement }
                  if (imgBytes != null && imageCount < 6) {
                    decodeBitmap(imgBytes, 1080)?.let { bmp ->
                      // Filter tiny 1x1 tracking pixels / invisible spacer images
                      if (bmp.width >= 36 && bmp.height >= 36) {
                        val widthFrac =
                          if (picCx > 0L && slideWidthEmu > 0L) {
                            (picCx.toFloat() / slideWidthEmu.toFloat()).coerceIn(0.22f, 1.0f)
                          } else {
                            1.0f
                          }
                        elements.add(
                          PptSlideElement.ImageElement(
                            bitmap = bmp,
                            widthFraction = widthFrac,
                            yOrder = picY,
                          )
                        )
                      }
                    }
                  }
                }
                inPic = false
              }
              "sp" -> {
                if (spDepth > 0) spDepth--
                if (spDepth == 0) isTitleShape = false
              }
            }
          }
        }
      }
      event = parser.next()
    }

    val sortedElements = elements.sortedBy { it.yOrder }
    val firstTextBlock = sortedElements.firstOrNull { it is PptSlideElement.TextBlock } as? PptSlideElement.TextBlock
    val resolvedTitle: String
    val finalElements: List<PptSlideElement>

    if (titleText.isNotEmpty()) {
      resolvedTitle = titleText
      finalElements = sortedElements
    } else if (firstTextBlock != null) {
      resolvedTitle = firstTextBlock.runs.joinToString("") { it.text }.trim()
      finalElements = sortedElements.filterNot { it === firstTextBlock }
    } else {
      resolvedTitle = "Slide $slideNumber"
      finalElements = sortedElements
    }

    val slideIsRtl = containsRtlText(resolvedTitle) || rtlCharsTotal > ltrCharsTotal

    return PptSlide(
      slideNumber = slideNumber,
      title = resolvedTitle,
      elements = finalElements,
      notes = notes,
      bgColorArgb = slideBgArgb,
      hasAudioClip = hasAudioClip,
      isRtl = slideIsRtl,
    )
  }

  private fun resolvePptBulletPrefix(
    bulletMode: BulletMode,
    bulletChar: String,
    level: Int,
    rawText: String,
    isTitle: Boolean,
    autoNumber: Int,
  ): String? {
    if (isTitle) return null
    if (bulletMode == BulletMode.NONE) return null
    if (textAlreadyHasLeadingMarker(rawText)) return null
    return when (bulletMode) {
      BulletMode.NONE -> null
      BulletMode.NUMBERED -> "$autoNumber."
      BulletMode.CHAR -> normalizeBulletChar(bulletChar)
      BulletMode.INHERIT -> if (level > 0) "◦" else null
    }
  }

  internal fun parseBulletResolutionForTest(
    hasBuNone: Boolean,
    buChar: String?,
    hasAutoNum: Boolean,
    level: Int,
    rawText: String,
  ): String? {
    val mode =
      when {
        hasBuNone -> BulletMode.NONE
        hasAutoNum -> BulletMode.NUMBERED
        buChar != null -> BulletMode.CHAR
        else -> BulletMode.INHERIT
      }
    return resolvePptBulletPrefix(
      bulletMode = mode,
      bulletChar = buChar.orEmpty(),
      level = level,
      rawText = rawText,
      isTitle = false,
      autoNumber = 1,
    )
  }

  private fun textAlreadyHasLeadingMarker(text: String): Boolean {
    val trimmed = text.trimStart()
    if (trimmed.isEmpty()) return false
    val first = trimmed[0]
    if (first in listOf('•', '◦', '▪', '▫', '►', '▸', '✓', '✔', '✗', '=', '*', '+', '—', '–', '-', ':')) {
      return true
    }
    return Regex("^\\d+[.)\\-]\\s*.*").matches(trimmed) ||
      Regex("^[أابتثجحخدذرزسشصضطظعغفقكلمنهوي][\\-.)]\\s+.*").matches(trimmed)
  }

  private fun normalizeBulletChar(raw: String): String {
    if (raw.isBlank()) return "•"
    val ch = raw.trim()[0]
    // Private-use / Wingdings / Symbol characters used by PowerPoint map cleanly to standard bullets
    if (ch.code >= 0xF000 || ch == 'n' || ch == 'q' || ch == 'l' || ch == 'u' || ch == 'v') {
      return "•"
    }
    return ch.toString()
  }

  private fun isLikelyAudioPlaceholder(
    name: String,
    descr: String,
    slideRelTypes: Map<String, String>,
  ): Boolean {
    val combined = "$name $descr".lowercase(Locale.ROOT)
    val slideHasMediaRel =
      slideRelTypes.values.any { it.contains("audio") || it.contains("video") || it.contains("media") }
    if (!slideHasMediaRel) return false
    return combined.contains("audio") ||
      combined.contains("sound") ||
      combined.contains("media") ||
      combined.contains("speaker") ||
      combined.contains("صوت")
  }

  private fun extractAllPptText(bytes: ByteArray): String {
    val lines = mutableListOf<String>()
    val parser = newParser(bytes)
    var inP = false
    var inSldNumShape = false
    var sb = StringBuilder()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      val name = parser.name?.substringAfter(':') ?: ""
      when (event) {
        XmlPullParser.START_TAG -> {
          when {
            name == "sp" -> inSldNumShape = false
            name == "ph" && attr(parser, "type") == "sldNum" -> inSldNumShape = true
            name == "p" && !inSldNumShape -> {
              inP = true
              sb = StringBuilder()
            }
            inP && name == "t" -> sb.append(parser.nextText())
          }
        }
        XmlPullParser.END_TAG -> {
          if (name == "sp") inSldNumShape = false
          else if (name == "p" && inP) {
            val txt = sb.toString().trim()
            if (txt.isNotEmpty() && txt.toIntOrNull() == null && !Regex("^[\\d.#\\s]+$").matches(txt)) {
              lines.add(txt)
            }
            inP = false
          }
        }
      }
      event = parser.next()
    }
    return lines.joinToString("\n")
  }
}
