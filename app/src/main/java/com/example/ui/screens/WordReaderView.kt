package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.OfficeContent
import com.example.engine.TextAlign as DocTextAlign
import com.example.engine.WordBlock
import kotlin.math.abs
import kotlin.math.ceil

@Composable
internal fun WordReaderView(
  doc: OfficeContent.WordDocument,
  query: String,
  nightMode: Boolean,
  surfaceColor: Color,
  altSurfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
  onShare: () -> Unit,
) {
  var isPageLayout by rememberSaveable { mutableStateOf(false) }
  var mobileTextScale by rememberSaveable { mutableFloatStateOf(1.0f) }
  var showFloatingBar by remember { mutableStateOf(true) }

  // Pinch-to-zoom & pan state for Page Layout mode
  var zoomScale by remember { mutableFloatStateOf(1f) }
  var panX by remember { mutableFloatStateOf(0f) }
  var panY by remember { mutableFloatStateOf(0f) }

  val filteredBlocks =
    remember(doc.blocks, query) {
      if (query.isBlank()) {
        doc.blocks
      } else {
        val q = query.lowercase()
        doc.blocks.filter { block ->
          when (block) {
            is WordBlock.Heading -> block.text.lowercase().contains(q)
            is WordBlock.Paragraph -> block.runs.joinToString("") { it.text }.lowercase().contains(q)
            is WordBlock.Table -> block.rows.flatten().any { it.lowercase().contains(q) }
            is WordBlock.ImageBlock -> true
            is WordBlock.PageBreak -> false
          }
        }
      }
    }

  val pages =
    remember(filteredBlocks, isPageLayout) {
      if (isPageLayout) paginateWordBlocks(filteredBlocks) else emptyList()
    }

  Box(modifier = Modifier.fillMaxSize()) {
    if (isPageLayout) {
      // Print / Page Layout Mode (authentic A4 scaled pages with pinch-to-zoom)
      val pageBackdrop = if (nightMode) Color(0xFF0A0E17) else Color(0xFFE2E8F0)
      val paperSurface = if (nightMode) Color(0xFF131823) else Color.White

      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .background(pageBackdrop)
            .pointerInput(Unit) {
              detectTapGestures(
                onTap = { showFloatingBar = !showFloatingBar },
                onDoubleTap = {
                  if (zoomScale > 1.1f) {
                    zoomScale = 1f
                    panX = 0f
                    panY = 0f
                  } else {
                    zoomScale = 2.0f
                  }
                },
              )
            }
            .pointerInput(Unit) {
              awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var isZooming = false
                do {
                  val event = awaitPointerEvent()
                  val pointerCount = event.changes.count { it.pressed }
                  if (pointerCount >= 2 || zoomScale > 1.05f) {
                    val zoomChange = event.calculateZoom()
                    val panChange = event.calculatePan()
                    if (
                      pointerCount >= 2 &&
                        (abs(zoomChange - 1f) > 0.01f || event.calculateCentroidSize() > 0f)
                    ) {
                      isZooming = true
                    }
                    if (isZooming || zoomScale > 1.05f) {
                      val newScale = (zoomScale * zoomChange).coerceIn(1f, 3.5f)
                      val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                      val maxOffsetY = (size.height * (newScale - 1f)) / 2f
                      zoomScale = newScale
                      if (newScale <= 1.02f) {
                        panX = 0f
                        panY = 0f
                      } else {
                        panX = (panX + panChange.x).coerceIn(-maxOffsetX, maxOffsetX)
                        panY = (panY + panChange.y).coerceIn(-maxOffsetY, maxOffsetY)
                      }
                      event.changes.forEach { change ->
                        if (change.positionChanged()) change.consume()
                      }
                    }
                  }
                } while (event.changes.any { it.pressed })
              }
            },
        contentAlignment = Alignment.TopCenter,
      ) {
        if (pages.isEmpty()) {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
              text = "No readable content found in this Word document.",
              style = MaterialTheme.typography.bodyLarge,
              color = textColor,
              modifier = Modifier.padding(24.dp),
            )
          }
        } else {
          LazyColumn(
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            userScrollEnabled = zoomScale <= 1.05f,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
              Modifier
                .fillMaxSize()
                .graphicsLayer {
                  scaleX = zoomScale
                  scaleY = zoomScale
                  translationX = panX
                  translationY = panY
                },
          ) {
            itemsIndexed(pages) { pageIdx, pageBlocks ->
              WordPrintPageCard(
                pageBlocks = pageBlocks,
                pageNumber = pageIdx + 1,
                totalPages = pages.size,
                nightMode = nightMode,
                paperColor = paperSurface,
                altSurfaceColor = altSurfaceColor,
                textColor = textColor,
                mutedColor = mutedColor,
                borderColor = borderColor,
              )
            }
          }
        }
      }
    } else {
      // Mobile Reflow Mode (comfortable full-width reading)
      SelectionContainer {
        LazyColumn(
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
          modifier =
            Modifier
              .fillMaxSize()
              .widthIn(max = 820.dp)
              .align(Alignment.TopCenter),
        ) {
          val nonBreakBlocks = filteredBlocks.filterNot { it is WordBlock.PageBreak }
          if (nonBreakBlocks.isEmpty()) {
            item {
              Text(
                text = "No readable text blocks found in this Word document.",
                style = MaterialTheme.typography.bodyLarge,
                color = textColor,
                modifier = Modifier.padding(24.dp),
              )
            }
          }
          items(nonBreakBlocks) { block ->
            RenderWordBlock(
              block = block,
              compactPageMode = false,
              textScale = mobileTextScale,
              nightMode = nightMode,
              surfaceColor = surfaceColor,
              altSurfaceColor = altSurfaceColor,
              textColor = textColor,
              borderColor = borderColor,
            )
          }
        }
      }
    }

    // Floating Capsule Toolbar (Page Layout <-> Mobile Reflow + Text Scale/Zoom + Share)
    AnimatedVisibility(
      visible = showFloatingBar,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
    ) {
      FloatingReaderPill(
        isPageLayout = isPageLayout,
        onTogglePageLayout = {
          isPageLayout = !isPageLayout
          zoomScale = 1f
          panX = 0f
          panY = 0f
        },
        showLandscapeToggle = false,
        isLandscape = false,
        onToggleLandscape = {},
        showZoomReset = isPageLayout && zoomScale > 1.05f,
        onResetZoom = {
          zoomScale = 1f
          panX = 0f
          panY = 0f
        },
        onCycleTextScale = {
          mobileTextScale =
            when {
              mobileTextScale < 1.08f -> 1.16f
              mobileTextScale < 1.25f -> 1.32f
              else -> 1.0f
            }
        },
        onShare = onShare,
        surfaceColor = altSurfaceColor,
        borderColor = borderColor,
        textColor = textColor,
      )
    }
  }
}

@Composable
private fun WordPrintPageCard(
  pageBlocks: List<WordBlock>,
  pageNumber: Int,
  totalPages: Int,
  nightMode: Boolean,
  paperColor: Color,
  altSurfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
) {
  Surface(
    shape = RoundedCornerShape(6.dp),
    color = paperColor,
    shadowElevation = 2.dp,
    border = BorderStroke(0.75.dp, borderColor),
    modifier = Modifier.fillMaxWidth().widthIn(max = 680.dp).heightIn(min = 500.dp),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
      verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      pageBlocks.forEach { block ->
        RenderWordBlock(
          block = block,
          compactPageMode = true,
          textScale = 1f,
          nightMode = nightMode,
          surfaceColor = paperColor,
          altSurfaceColor = altSurfaceColor,
          textColor = textColor,
          borderColor = borderColor,
        )
      }
      Spacer(modifier = Modifier.height(10.dp))
      HorizontalDivider(color = borderColor.copy(alpha = 0.45f))
      Text(
        text = "Page $pageNumber of $totalPages",
        style = MaterialTheme.typography.labelSmall,
        color = mutedColor,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
      )
    }
  }
}

@Composable
private fun RenderWordBlock(
  block: WordBlock,
  compactPageMode: Boolean,
  textScale: Float,
  nightMode: Boolean,
  surfaceColor: Color,
  altSurfaceColor: Color,
  textColor: Color,
  borderColor: Color,
) {
  when (block) {
    is WordBlock.PageBreak -> Unit
    is WordBlock.Heading -> {
      val baseStyle =
        if (compactPageMode) {
          when (block.level) {
            1 -> MaterialTheme.typography.titleMedium.copy(fontSize = 13.sp, lineHeight = 17.sp)
            2 -> MaterialTheme.typography.titleSmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp)
            else -> MaterialTheme.typography.labelLarge.copy(fontSize = 10.5.sp, lineHeight = 14.sp)
          }
        } else {
          when (block.level) {
            1 -> MaterialTheme.typography.headlineMedium.copy(fontSize = (22f * textScale).sp, lineHeight = (28f * textScale).sp)
            2 -> MaterialTheme.typography.titleLarge.copy(fontSize = (18f * textScale).sp, lineHeight = (24f * textScale).sp)
            else -> MaterialTheme.typography.titleMedium.copy(fontSize = (15.5f * textScale).sp, lineHeight = (22f * textScale).sp)
          }
        }
      val align = resolveWordTextAlign(block.align, block.isRtl)
      val direction = if (block.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
      CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Text(
          text = block.text,
          style =
            baseStyle.copy(
              textDirection = if (block.isRtl) TextDirection.Rtl else TextDirection.Content,
            ),
          color = textColor,
          fontWeight = FontWeight.Bold,
          textAlign = align,
          modifier = Modifier.fillMaxWidth().padding(top = if (compactPageMode) 4.dp else 8.dp),
        )
      }
    }
    is WordBlock.Paragraph -> {
      val annotated =
        buildAnnotatedString {
          if (block.isBullet) {
            val marker = block.bulletPrefix ?: "•"
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("$marker  ") }
          }
          block.runs.forEach { run ->
            val parsedColor =
              if (!nightMode && run.colorHex != null) {
                runCatching { Color(android.graphics.Color.parseColor("#${run.colorHex}")) }
                  .getOrNull()
              } else null
            withStyle(
              SpanStyle(
                fontWeight = if (run.bold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
                textDecoration =
                  if (run.underline) TextDecoration.Underline else TextDecoration.None,
                color = parsedColor ?: Color.Unspecified,
              )
            ) {
              append(run.text)
            }
          }
        }
      val bodyStyle =
        if (compactPageMode) {
          MaterialTheme.typography.bodyMedium.copy(fontSize = 9.5.sp, lineHeight = 13.5.sp)
        } else {
          MaterialTheme.typography.bodyLarge.copy(
            fontSize = (15.5f * textScale).sp,
            lineHeight = (23f * textScale).sp,
          )
        }
      val direction = if (block.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
      val indentPerLevel = if (compactPageMode) 8 else 14
      val baseBulletIndent = if (compactPageMode) 6 else 10
      val indentDp =
        if (block.isBullet) (baseBulletIndent + block.indentLevel * indentPerLevel).dp
        else (block.indentLevel * indentPerLevel).dp
      CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Text(
          text = annotated,
          style =
            bodyStyle.copy(
              textDirection = if (block.isRtl) TextDirection.Rtl else TextDirection.Content,
            ),
          color = textColor,
          textAlign = resolveWordTextAlign(block.align, block.isRtl),
          modifier = Modifier.fillMaxWidth().padding(start = indentDp),
        )
      }
    }
    is WordBlock.ImageBlock -> {
      val maxImgHeight = if (compactPageMode) 180.dp else 420.dp
      if (block.isSmallIcon) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
          Image(
            bitmap = block.bitmap.asImageBitmap(),
            contentDescription = block.description,
            contentScale = ContentScale.Fit,
            modifier = Modifier.widthIn(max = if (compactPageMode) 56.dp else 88.dp).heightIn(max = 88.dp),
          )
        }
      } else {
        Card(
          shape = RoundedCornerShape(if (compactPageMode) 6.dp else 12.dp),
          colors = CardDefaults.cardColors(containerColor = surfaceColor),
          border = BorderStroke(1.dp, borderColor),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Image(
            bitmap = block.bitmap.asImageBitmap(),
            contentDescription = block.description,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().heightIn(max = maxImgHeight).padding(6.dp),
          )
        }
      }
    }
    is WordBlock.Table -> {
      OoxmlTableView(
        rows = block.rows,
        surfaceColor = surfaceColor,
        headerSurfaceColor = altSurfaceColor,
        textColor = textColor,
        borderColor = borderColor,
      )
    }
  }
}

@Composable
internal fun FloatingReaderPill(
  isPageLayout: Boolean,
  onTogglePageLayout: () -> Unit,
  showLandscapeToggle: Boolean,
  isLandscape: Boolean,
  onToggleLandscape: () -> Unit,
  showZoomReset: Boolean,
  onResetZoom: () -> Unit,
  onCycleTextScale: () -> Unit,
  onShare: () -> Unit,
  surfaceColor: Color,
  borderColor: Color,
  textColor: Color,
) {
  Surface(
    shape = CircleShape,
    color = surfaceColor.copy(alpha = 0.96f),
    tonalElevation = 6.dp,
    shadowElevation = 8.dp,
    border = BorderStroke(1.dp, borderColor),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      // Page Layout <-> Mobile Reflow Toggle (matching Word / PPT mobile switch)
      Surface(
        onClick = onTogglePageLayout,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.testTag("toggle_page_mobile_view"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = if (isPageLayout) Icons.Filled.Smartphone else Icons.Filled.Description,
            contentDescription = if (isPageLayout) "Switch to Mobile View" else "Switch to Page Layout",
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = if (isPageLayout) "Mobile" else "Page",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }

      if (showLandscapeToggle) {
        IconButton(
          onClick = onToggleLandscape,
          modifier = Modifier.testTag("ppt_landscape_toggle"),
        ) {
          Icon(
            imageVector = Icons.Filled.ScreenRotation,
            contentDescription = if (isLandscape) "Exit Landscape" else "Landscape Mode",
            tint = if (isLandscape) MaterialTheme.colorScheme.primary else textColor,
          )
        }
      }

      if (showZoomReset) {
        IconButton(onClick = onResetZoom) {
          Icon(
            imageVector = Icons.Outlined.ZoomOutMap,
            contentDescription = "Reset zoom",
            tint = MaterialTheme.colorScheme.primary,
          )
        }
      } else if (!isPageLayout) {
        IconButton(
          onClick = onCycleTextScale,
          modifier = Modifier.testTag("cycle_text_scale"),
        ) {
          Icon(
            imageVector = Icons.Filled.FormatSize,
            contentDescription = "Adjust text size",
            tint = textColor,
          )
        }
      }

      IconButton(onClick = onShare) {
        Icon(
          imageVector = Icons.Filled.Share,
          contentDescription = "Share document",
          tint = textColor,
        )
      }
    }
  }
}

internal fun paginateWordBlocks(
  blocks: List<WordBlock>,
  maxWeightPerPage: Float = 42f,
): List<List<WordBlock>> {
  if (blocks.isEmpty()) return emptyList()
  val pages = mutableListOf<List<WordBlock>>()
  var currentPage = mutableListOf<WordBlock>()
  var currentWeight = 0f

  fun flushPage() {
    if (currentPage.isNotEmpty()) {
      pages.add(currentPage.toList())
      currentPage = mutableListOf()
      currentWeight = 0f
    }
  }

  for (block in blocks) {
    if (block is WordBlock.PageBreak) {
      flushPage()
      continue
    }
    val weight = estimateWordBlockWeight(block)
    val avoidOrphanHeading = block is WordBlock.Heading && currentWeight > maxWeightPerPage * 0.85f
    if (currentPage.isNotEmpty() && (currentWeight + weight > maxWeightPerPage || avoidOrphanHeading)) {
      flushPage()
    }
    currentPage.add(block)
    currentWeight += weight
  }
  flushPage()
  return pages
}

private fun estimateWordBlockWeight(block: WordBlock): Float =
  when (block) {
    is WordBlock.PageBreak -> 0f
    is WordBlock.Heading -> 2.4f + ceil(block.text.length / 55f)
    is WordBlock.Paragraph -> {
      val txt = block.runs.joinToString("") { it.text }
      val newlines = txt.count { it == '\n' }
      1.15f + ceil(txt.length / 66f) + newlines * 0.9f
    }
    is WordBlock.ImageBlock -> if (block.isSmallIcon) 3f else 13f
    is WordBlock.Table -> (block.rows.size * 1.65f + 2f).coerceAtMost(34f)
  }

private fun resolveWordTextAlign(align: DocTextAlign, isRtl: Boolean): TextAlign =
  when (align) {
    DocTextAlign.CENTER -> TextAlign.Center
    DocTextAlign.END -> if (isRtl) TextAlign.Left else TextAlign.Right
    DocTextAlign.START -> if (isRtl) TextAlign.Right else TextAlign.Start
  }
