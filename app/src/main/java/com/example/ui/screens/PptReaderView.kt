package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.engine.OfficeContent
import com.example.engine.OfficeXmlUtils
import com.example.engine.PptSlide
import com.example.engine.PptSlideElement
import com.example.engine.TextAlign as DocTextAlign

@Composable
internal fun PptReaderView(
  deck: OfficeContent.PowerPointDeck,
  horizontalPager: Boolean,
  query: String,
  nightMode: Boolean,
  surfaceColor: Color,
  altSurfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
) {
  val slides =
    remember(deck.slides, query) {
      if (query.isBlank()) deck.slides
      else {
        val q = query.lowercase()
        deck.slides.filter { it.matchesQuery(q) }
      }
    }

  if (slides.isEmpty()) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      Text("No matching slides.", color = mutedColor)
    }
    return
  }

  if (horizontalPager) {
    val pagerState = rememberPagerState(pageCount = { slides.size })
    Column(modifier = Modifier.fillMaxSize()) {
      HorizontalPager(
        state = pagerState,
        contentPadding = PaddingValues(16.dp),
        pageSpacing = 12.dp,
        modifier = Modifier.weight(1f).fillMaxWidth(),
      ) { idx ->
        SlideCard(
          slide = slides[idx],
          totalSlides = deck.slides.size,
          nightMode = nightMode,
          surfaceColor = surfaceColor,
          altSurfaceColor = altSurfaceColor,
          textColor = textColor,
          mutedColor = mutedColor,
          borderColor = borderColor,
          modifier = Modifier.fillMaxSize(),
        )
      }
      Text(
        text = "Slide ${pagerState.currentPage + 1} of ${slides.size}",
        style = MaterialTheme.typography.labelMedium,
        color = mutedColor,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp),
      )
    }
  } else {
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
      modifier = Modifier.fillMaxSize().widthIn(max = 820.dp),
    ) {
      items(slides, key = { it.slideNumber }) { slide ->
        SlideCard(
          slide = slide,
          totalSlides = deck.slides.size,
          nightMode = nightMode,
          surfaceColor = surfaceColor,
          altSurfaceColor = altSurfaceColor,
          textColor = textColor,
          mutedColor = mutedColor,
          borderColor = borderColor,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }
}

@Composable
private fun SlideCard(
  slide: PptSlide,
  totalSlides: Int,
  nightMode: Boolean,
  surfaceColor: Color,
  altSurfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
  modifier: Modifier = Modifier,
) {
  val cardContainer =
    remember(slide.bgColorArgb, nightMode, surfaceColor) {
      val argb = slide.bgColorArgb ?: return@remember surfaceColor
      val bg = Color(argb)
      if (nightMode) {
        bg.copy(alpha = 0.14f).compositeOver(surfaceColor)
      } else {
        bg
      }
    }

  Card(
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = cardContainer),
    border = BorderStroke(1.dp, borderColor),
    modifier = modifier,
  ) {
    SelectionContainer {
      LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Surface(
              color = MaterialTheme.colorScheme.primaryContainer,
              shape = RoundedCornerShape(6.dp),
            ) {
              Text(
                text = "SLIDE ${slide.slideNumber} / $totalSlides",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
            if (slide.hasAudioClip) {
              Surface(
                color = altSurfaceColor,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(0.5.dp, borderColor),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = null,
                    tint = mutedColor,
                    modifier = Modifier.size(14.dp),
                  )
                  Text(
                    text = "Audio slide",
                    style = MaterialTheme.typography.labelSmall,
                    color = mutedColor,
                  )
                }
              }
            }
          }
        }

        item {
          val titleRtl = OfficeXmlUtils.containsRtlText(slide.title) || slide.isRtl
          Text(
            text = slide.title,
            style =
              MaterialTheme.typography.headlineMedium.copy(
                textDirection = if (titleRtl) TextDirection.Rtl else TextDirection.Content,
              ),
            color = textColor,
            fontWeight = FontWeight.Bold,
            textAlign = if (titleRtl) TextAlign.Right else TextAlign.Start,
            modifier = Modifier.fillMaxWidth(),
          )
        }

        items(slide.elements) { element ->
          when (element) {
            is PptSlideElement.ImageElement -> {
              Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
              ) {
                Image(
                  bitmap = element.bitmap.asImageBitmap(),
                  contentDescription = "Slide ${slide.slideNumber} visual",
                  contentScale = ContentScale.Fit,
                  modifier =
                    Modifier
                      .fillMaxWidth(element.widthFraction)
                      .heightIn(max = 260.dp)
                      .clip(RoundedCornerShape(10.dp))
                      .background(altSurfaceColor.copy(alpha = 0.4f)),
                )
              }
            }
            is PptSlideElement.TextBlock -> {
              SlideTextBlock(
                block = element,
                nightMode = nightMode,
                textColor = textColor,
              )
            }
            is PptSlideElement.TableElement -> {
              OoxmlTableView(
                rows = element.rows,
                surfaceColor = surfaceColor,
                headerSurfaceColor = altSurfaceColor,
                textColor = textColor,
                borderColor = borderColor,
              )
            }
          }
        }

        if (slide.notes.isNotBlank()) {
          item {
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = borderColor)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text = "SPEAKER NOTES",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
            val notesRtl = OfficeXmlUtils.containsRtlText(slide.notes)
            Text(
              text = slide.notes,
              style =
                MaterialTheme.typography.bodyMedium.copy(
                  textDirection = if (notesRtl) TextDirection.Rtl else TextDirection.Content,
                ),
              textAlign = if (notesRtl) TextAlign.Right else TextAlign.Start,
              color = mutedColor,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SlideTextBlock(
  block: PptSlideElement.TextBlock,
  nightMode: Boolean,
  textColor: Color,
) {
  val indent = (block.level * 14).dp
  val direction = if (block.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
  val annotated =
    buildAnnotatedString {
      if (!block.bulletPrefix.isNullOrBlank()) {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
          append("${block.bulletPrefix}  ")
        }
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

  val textAlign =
    when (block.align) {
      DocTextAlign.CENTER -> TextAlign.Center
      DocTextAlign.END -> if (block.isRtl) TextAlign.Left else TextAlign.Right
      DocTextAlign.START -> if (block.isRtl) TextAlign.Right else TextAlign.Start
    }

  CompositionLocalProvider(LocalLayoutDirection provides direction) {
    Text(
      text = annotated,
      style =
        MaterialTheme.typography.bodyLarge.copy(
          textDirection = if (block.isRtl) TextDirection.Rtl else TextDirection.Content,
        ),
      color = textColor,
      textAlign = textAlign,
      modifier = Modifier.fillMaxWidth().padding(start = indent),
    )
  }
}
