package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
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
import com.example.engine.OfficeXmlUtils
import com.example.engine.PptSlide
import com.example.engine.PptSlideElement
import com.example.engine.TextAlign as DocTextAlign
import com.example.ui.theme.InkSlate
import com.example.ui.theme.NightBorder
import com.example.ui.theme.NightSurface
import com.example.ui.theme.NightSurfaceElevated
import com.example.ui.theme.NightTextPrimary
import com.example.ui.theme.NightTextSecondary
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SurfaceVariantLight
import kotlin.math.abs

@Composable
internal fun PptReaderView(
  deck: OfficeContent.PowerPointDeck,
  horizontalPager: Boolean,
  isLandscape: Boolean,
  onToggleLandscape: () -> Unit,
  onToggleNightMode: () -> Unit,
  onShare: () -> Unit,
  query: String,
  nightMode: Boolean,
  surfaceColor: Color,
  altSurfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
) {
  val context = LocalContext.current
  val configuration = LocalConfiguration.current
  val isSystemLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

  var isPageLayout by rememberSaveable { mutableStateOf(true) }
  var mobileTextScale by rememberSaveable { mutableFloatStateOf(1.0f) }
  var showControls by remember { mutableStateOf(true) }

  var zoomScale by remember { mutableFloatStateOf(1f) }
  var panX by remember { mutableFloatStateOf(0f) }
  var panY by remember { mutableFloatStateOf(0f) }

  DisposableEffect(isLandscape) {
    val activity = context.findActivity()
    if (isLandscape) {
      activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
      activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    onDispose {
      activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
  }

  BackHandler(enabled = isLandscape) {
    onToggleLandscape()
  }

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

  val useHorizontalPager = horizontalPager || isLandscape || isSystemLandscape
  val pagerState = rememberPagerState(pageCount = { slides.size })
  val backdropColor =
    when {
      isLandscape || isSystemLandscape -> if (nightMode) Color(0xFF070A12) else Color(0xFF1E293B)
      isPageLayout -> if (nightMode) Color(0xFF0A0E17) else Color(0xFFE2E8F0)
      else -> Color.Transparent
    }

  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(backdropColor)
        .pointerInput(isPageLayout, isLandscape) {
          detectTapGestures(
            onTap = { showControls = !showControls },
            onDoubleTap = {
              if (isPageLayout) {
                if (zoomScale > 1.1f) {
                  zoomScale = 1f
                  panX = 0f
                  panY = 0f
                } else {
                  zoomScale = 2.0f
                }
              }
            },
          )
        }
        .pointerInput(isPageLayout) {
          if (!isPageLayout) return@pointerInput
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
  ) {
    if (useHorizontalPager) {
      Column(
        modifier =
          Modifier
            .fillMaxSize()
            .graphicsLayer {
              if (isPageLayout) {
                scaleX = zoomScale
                scaleY = zoomScale
                translationX = panX
                translationY = panY
              }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        HorizontalPager(
          state = pagerState,
          userScrollEnabled = zoomScale <= 1.05f,
          contentPadding =
            if (isLandscape || isSystemLandscape) PaddingValues(horizontal = 24.dp, vertical = 10.dp)
            else PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 78.dp),
          pageSpacing = 14.dp,
          modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { idx ->
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (isPageLayout) {
              val frameModifier =
                if (isLandscape || isSystemLandscape) {
                  Modifier.fillMaxHeight().aspectRatio(deck.slideAspectRatio, matchHeightConstraintsFirst = true)
                } else {
                  // Allow tall lecture slides to expand comfortably in portrait instead of clipping bottom lines
                  Modifier.fillMaxWidth().heightIn(min = 215.dp)
                }
              SlideCard(
                slide = slides[idx],
                totalSlides = deck.slides.size,
                isCanvasMode = true,
                textScale = 1f,
                nightMode = nightMode,
                surfaceColor = surfaceColor,
                scrollableInternally = true,
                modifier = frameModifier,
              )
            } else {
              SlideCard(
                slide = slides[idx],
                totalSlides = deck.slides.size,
                isCanvasMode = false,
                textScale = mobileTextScale,
                nightMode = nightMode,
                surfaceColor = surfaceColor,
                scrollableInternally = true,
                modifier = Modifier.fillMaxSize(),
              )
            }
          }
        }
      }

      AnimatedVisibility(
        visible = showControls,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (isLandscape) {
            Surface(
              shape = CircleShape,
              color = altSurfaceColor.copy(alpha = 0.92f),
              border = BorderStroke(0.5.dp, borderColor),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleNightMode, modifier = Modifier.size(36.dp)) {
                  Icon(
                    imageVector = if (nightMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                    contentDescription = "Toggle night mode",
                    tint = textColor,
                    modifier = Modifier.size(18.dp),
                  )
                }
                IconButton(onClick = onToggleLandscape, modifier = Modifier.size(36.dp)) {
                  Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Exit Landscape",
                    tint = textColor,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }
          Surface(
            shape = CircleShape,
            color = altSurfaceColor.copy(alpha = 0.92f),
            border = BorderStroke(0.5.dp, borderColor),
          ) {
            Text(
              text = "${pagerState.currentPage + 1} / ${slides.size}",
              style = MaterialTheme.typography.labelMedium,
              color = textColor,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
          }
        }
      }
    } else {
      LazyColumn(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        userScrollEnabled = zoomScale <= 1.05f,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
          Modifier
            .fillMaxSize()
            .widthIn(max = 820.dp)
            .align(Alignment.TopCenter)
            .graphicsLayer {
              if (isPageLayout) {
                scaleX = zoomScale
                scaleY = zoomScale
                translationX = panX
                translationY = panY
              }
            },
      ) {
        items(slides, key = { it.slideNumber }) { slide ->
          val cardModifier =
            if (isPageLayout) {
              Modifier.fillMaxWidth().heightIn(min = 215.dp)
            } else {
              Modifier.fillMaxWidth()
            }
          SlideCard(
            slide = slide,
            totalSlides = deck.slides.size,
            isCanvasMode = isPageLayout,
            textScale = mobileTextScale,
            nightMode = nightMode,
            surfaceColor = surfaceColor,
            scrollableInternally = false,
            modifier = cardModifier,
          )
        }
      }
    }

    AnimatedVisibility(
      visible = showControls,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp),
    ) {
      FloatingReaderPill(
        isPageLayout = isPageLayout,
        onTogglePageLayout = {
          isPageLayout = !isPageLayout
          zoomScale = 1f
          panX = 0f
          panY = 0f
        },
        showLandscapeToggle = true,
        isLandscape = isLandscape,
        onToggleLandscape = {
          zoomScale = 1f
          panX = 0f
          panY = 0f
          onToggleLandscape()
        },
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
private fun SlideCard(
  slide: PptSlide,
  totalSlides: Int,
  isCanvasMode: Boolean,
  textScale: Float,
  nightMode: Boolean,
  surfaceColor: Color,
  scrollableInternally: Boolean,
  modifier: Modifier = Modifier,
) {
  val basePaper = if (nightMode) NightSurface else Color.White
  val cardContainer =
    remember(slide.bgColorArgb, nightMode, basePaper) {
      val argb = slide.bgColorArgb ?: return@remember basePaper
      val bg = Color(argb)
      if (nightMode) {
        bg.copy(alpha = 0.16f).compositeOver(basePaper)
      } else {
        bg
      }
    }

  // Always derive high-contrast ink colors from the actual rendered card background
  val isCardDark = isColorDark(cardContainer)
  val cardTextColor = if (isCardDark) NightTextPrimary else InkSlate
  val cardMutedColor = if (isCardDark) NightTextSecondary else SlateMuted
  val cardAltSurface = if (isCardDark) NightSurfaceElevated else SurfaceVariantLight
  val cardBorderColor = if (isCardDark) NightBorder else Color(0xFFCBD5E1)

  Card(
    shape = RoundedCornerShape(if (isCanvasMode) 10.dp else 18.dp),
    colors = CardDefaults.cardColors(containerColor = cardContainer),
    elevation = CardDefaults.cardElevation(defaultElevation = if (isCanvasMode) 4.dp else 1.dp),
    border = BorderStroke(1.dp, cardBorderColor),
    modifier = modifier,
  ) {
    SelectionContainer {
      val scrollModifier =
        if (scrollableInternally) Modifier.verticalScroll(rememberScrollState()) else Modifier
      Column(
        modifier =
          Modifier
            .fillMaxWidth()
            .then(scrollModifier)
            .padding(if (isCanvasMode) 14.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCanvasMode) 6.dp else 10.dp),
      ) {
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
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
          }
          if (slide.hasAudioClip) {
            Surface(
              color = cardAltSurface,
              shape = RoundedCornerShape(6.dp),
              border = BorderStroke(0.5.dp, cardBorderColor),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                  contentDescription = null,
                  tint = cardMutedColor,
                  modifier = Modifier.size(13.dp),
                )
                Text(
                  text = "Audio slide",
                  style = MaterialTheme.typography.labelSmall,
                  color = cardMutedColor,
                )
              }
            }
          }
        }

        val titleRtl = OfficeXmlUtils.containsRtlText(slide.title) || slide.isRtl
        val titleStyle =
          if (isCanvasMode) {
            MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp, lineHeight = 19.sp)
          } else {
            MaterialTheme.typography.headlineMedium.copy(
              fontSize = (22f * textScale).sp,
              lineHeight = (28f * textScale).sp,
            )
          }
        Text(
          text = slide.title,
          style =
            titleStyle.copy(
              textDirection = if (titleRtl) TextDirection.Rtl else TextDirection.Content,
            ),
          color = cardTextColor,
          fontWeight = FontWeight.Bold,
          textAlign = if (titleRtl) TextAlign.Right else TextAlign.Start,
          modifier = Modifier.fillMaxWidth(),
        )

        slide.elements.forEach { element ->
          when (element) {
            is PptSlideElement.ImageElement -> {
              Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                contentAlignment = Alignment.Center,
              ) {
                Image(
                  bitmap = element.bitmap.asImageBitmap(),
                  contentDescription = "Slide ${slide.slideNumber} visual",
                  contentScale = ContentScale.Fit,
                  modifier =
                    Modifier
                      .fillMaxWidth(element.widthFraction)
                      .heightIn(max = if (isCanvasMode) 150.dp else 260.dp)
                      .clip(RoundedCornerShape(8.dp))
                      .background(cardAltSurface.copy(alpha = 0.35f)),
                )
              }
            }
            is PptSlideElement.TextBlock -> {
              SlideTextBlock(
                block = element,
                isCanvasMode = isCanvasMode,
                textScale = textScale,
                cardBgColor = cardContainer,
                textColor = cardTextColor,
              )
            }
            is PptSlideElement.TableElement -> {
              OoxmlStringTableView(
                rows = element.rows,
                surfaceColor = cardContainer,
                headerSurfaceColor = cardAltSurface,
                textColor = cardTextColor,
                borderColor = cardBorderColor,
              )
            }
          }
        }

        if (slide.notes.isNotBlank() && !isCanvasMode) {
          Spacer(modifier = Modifier.height(6.dp))
          HorizontalDivider(color = cardBorderColor)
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
                fontSize = (13.5f * textScale).sp,
                textDirection = if (notesRtl) TextDirection.Rtl else TextDirection.Content,
              ),
            textAlign = if (notesRtl) TextAlign.Right else TextAlign.Start,
            color = cardMutedColor,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }
  }
}

@Composable
private fun SlideTextBlock(
  block: PptSlideElement.TextBlock,
  isCanvasMode: Boolean,
  textScale: Float,
  cardBgColor: Color,
  textColor: Color,
) {
  val indent = (block.level * (if (isCanvasMode) 9 else 14)).dp
  val direction = if (block.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
  val annotated =
    buildAnnotatedString {
      if (!block.bulletPrefix.isNullOrBlank()) {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
          append("${block.bulletPrefix}  ")
        }
      }
      block.runs.forEach { run ->
        val safeRunColor = resolveContrastSafeRunColor(run.colorHex, cardBgColor)
        withStyle(
          SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
            textDecoration =
              if (run.underline) TextDecoration.Underline else TextDecoration.None,
            color = safeRunColor ?: Color.Unspecified,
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

  val baseStyle =
    if (isCanvasMode) {
      MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp, lineHeight = 16.sp)
    } else {
      MaterialTheme.typography.bodyLarge.copy(
        fontSize = (15.5f * textScale).sp,
        lineHeight = (22.5f * textScale).sp,
      )
    }

  CompositionLocalProvider(LocalLayoutDirection provides direction) {
    Text(
      text = annotated,
      style =
        baseStyle.copy(
          textDirection = if (block.isRtl) TextDirection.Rtl else TextDirection.Content,
        ),
      color = textColor,
      textAlign = textAlign,
      modifier = Modifier.fillMaxWidth().padding(start = indent),
    )
  }
}

private tailrec fun Context.findActivity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }
