package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.PdfSearchMatch
import com.example.engine.PdfSession
import com.example.model.DocumentItem
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// Eye-comfort inversion matrix for PDF Night Reading Mode
private val NightReadingColorFilter =
  ColorFilter.colorMatrix(
    ColorMatrix(
      floatArrayOf(
        -0.92f, 0f, 0f, 0f, 238f,
        0f, -0.92f, 0f, 0f, 236f,
        0f, 0f, -0.90f, 0f, 230f,
        0f, 0f, 0f, 1f, 0f,
      )
    )
  )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
  doc: DocumentItem,
  initialNightMode: Boolean,
  initialVerticalScroll: Boolean,
  onBack: () -> Unit,
  onShare: () -> Unit,
  onNightModeChanged: (Boolean) -> Unit,
  onScrollDirectionChanged: (Boolean) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val session = remember(doc.uriString) { PdfSession(context, Uri.parse(doc.uriString)) }

  var pageCount by remember { mutableIntStateOf(0) }
  var isLoading by remember { mutableStateOf(true) }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  var nightMode by remember(initialNightMode) { mutableStateOf(initialNightMode) }
  var verticalScroll by remember(initialVerticalScroll) { mutableStateOf(initialVerticalScroll) }
  var showChrome by remember { mutableStateOf(true) }

  // Pinch-to-zoom & pan state
  var zoomScale by remember { mutableFloatStateOf(1f) }
  var panX by remember { mutableFloatStateOf(0f) }
  var panY by remember { mutableFloatStateOf(0f) }

  // In-PDF search state
  var showSearch by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var searchMatches by remember { mutableStateOf<List<PdfSearchMatch>>(emptyList()) }
  var isSearching by remember { mutableStateOf(false) }

  val listState = rememberLazyListState()
  val pagerState = rememberPagerState(pageCount = { pageCount.coerceAtLeast(1) })

  val currentPageIndex by remember(verticalScroll, pageCount) {
    derivedStateOf {
      if (pageCount == 0) 0
      else if (verticalScroll) listState.firstVisibleItemIndex.coerceIn(0, pageCount - 1)
      else pagerState.currentPage.coerceIn(0, pageCount - 1)
    }
  }

  DisposableEffect(session) {
    onDispose { session.close() }
  }

  LaunchedEffect(session) {
    isLoading = true
    errorMessage = null
    session.open()
      .onSuccess { count ->
        pageCount = count
        isLoading = false
      }
      .onFailure { err ->
        errorMessage = err.localizedMessage ?: "Failed to open PDF document."
        isLoading = false
      }
  }

  LaunchedEffect(searchQuery, showSearch, pageCount) {
    if (showSearch && searchQuery.isNotBlank() && pageCount > 0) {
      isSearching = true
      searchMatches = session.searchText(searchQuery)
      isSearching = false
    } else {
      searchMatches = emptyList()
    }
  }

  fun jumpToPage(targetIndex: Int) {
    val safeIndex = targetIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    scope.launch {
      if (verticalScroll) {
        listState.scrollToItem(safeIndex)
      } else {
        pagerState.animateScrollToPage(safeIndex)
      }
    }
  }

  val viewerBg = if (nightMode) Color(0xFF0B0F19) else Color(0xFFE2E8F0)

  Scaffold(
    contentWindowInsets = WindowInsets.safeDrawing,
    containerColor = viewerBg,
    topBar = {
      AnimatedVisibility(visible = showChrome) {
        Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
          TopAppBar(
            colors =
              TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
              ),
            navigationIcon = {
              IconButton(onClick = onBack, modifier = Modifier.testTag("pdf_back_button")) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                  contentDescription = stringResource(R.string.cd_back),
                )
              }
            },
            title = {
              Column {
                Text(
                  text = doc.name,
                  style = MaterialTheme.typography.titleMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                if (pageCount > 0) {
                  Text(
                    text = "Page ${currentPageIndex + 1} of $pageCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            },
            actions = {
              IconButton(
                onClick = { showSearch = !showSearch },
                modifier = Modifier.testTag("pdf_search_toggle"),
              ) {
                Icon(
                  imageVector = Icons.Filled.Search,
                  contentDescription = stringResource(R.string.cd_search_in_doc),
                )
              }
              IconButton(
                onClick = {
                  val next = !verticalScroll
                  verticalScroll = next
                  onScrollDirectionChanged(next)
                },
                modifier = Modifier.testTag("pdf_scroll_toggle"),
              ) {
                Icon(
                  imageVector = if (verticalScroll) Icons.Filled.SwapHoriz else Icons.Filled.SwapVert,
                  contentDescription = stringResource(R.string.cd_scroll_direction),
                )
              }
              IconButton(
                onClick = {
                  val next = !nightMode
                  nightMode = next
                  onNightModeChanged(next)
                },
                modifier = Modifier.testTag("pdf_night_toggle"),
              ) {
                Icon(
                  imageVector = if (nightMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                  contentDescription = stringResource(R.string.cd_night_mode),
                )
              }
              IconButton(onClick = onShare, modifier = Modifier.testTag("pdf_share_button")) {
                Icon(
                  imageVector = Icons.Filled.Share,
                  contentDescription = stringResource(R.string.action_share),
                )
              }
            },
          )

          AnimatedVisibility(visible = showSearch) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Find text in PDF…") },
                singleLine = true,
                trailingIcon = {
                  IconButton(
                    onClick = {
                      searchQuery = ""
                      showSearch = false
                    }
                  ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close search")
                  }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("pdf_search_input"),
              )
              if (isSearching) {
                Text(
                  text = "Scanning PDF text streams…",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              } else if (searchQuery.isNotBlank()) {
                if (searchMatches.isEmpty()) {
                  Text(
                    text = "No text matches found (scanned/image PDFs require OCR).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                } else {
                  LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(searchMatches) { match ->
                      AssistChip(
                        onClick = { jumpToPage(match.pageIndex) },
                        label = {
                          Text(
                            text = "P.${match.pageIndex + 1}: ${match.snippet}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(180.dp),
                          )
                        },
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    },
    bottomBar = {
      AnimatedVisibility(visible = showChrome && pageCount > 1) {
        Surface(
          tonalElevation = 3.dp,
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
          modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text(
              text = "${currentPageIndex + 1}",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
            Slider(
              value = currentPageIndex.toFloat(),
              onValueChange = { value -> jumpToPage(value.roundToInt()) },
              valueRange = 0f..(pageCount - 1).toFloat(),
              modifier = Modifier.weight(1f).testTag("pdf_page_slider"),
            )
            Text(
              text = "$pageCount",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (zoomScale > 1.05f) {
              IconButton(
                onClick = {
                  zoomScale = 1f
                  panX = 0f
                  panY = 0f
                },
              ) {
                Icon(Icons.Outlined.ZoomOutMap, contentDescription = "Reset zoom")
              }
            }
          }
        }
      }
    },
  ) { innerPadding ->
    BoxWithConstraints(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .pointerInput(Unit) {
            detectTapGestures(
              onTap = { showChrome = !showChrome },
              onDoubleTap = {
                if (zoomScale > 1.1f) {
                  zoomScale = 1f
                  panX = 0f
                  panY = 0f
                } else {
                  zoomScale = 2.2f
                }
              },
            )
          }
          .pointerInput(Unit) {
            // Two-finger pinch anytime; single-finger pan only when zoomed > 1.05f so LazyColumn scrolls normally at 1x
            awaitEachGesture {
              awaitFirstDown(requireUnconsumed = false)
              var isZooming = false
              do {
                val event = awaitPointerEvent()
                val pointerCount = event.changes.count { it.pressed }
                if (pointerCount >= 2 || zoomScale > 1.05f) {
                  val zoomChange = event.calculateZoom()
                  val panChange = event.calculatePan()
                  if (pointerCount >= 2 && (abs(zoomChange - 1f) > 0.01f || event.calculateCentroidSize() > 0f)) {
                    isZooming = true
                  }
                  if (isZooming || zoomScale > 1.05f) {
                    val newScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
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
      contentAlignment = Alignment.Center,
    ) {
      val containerWidthPx = with(LocalDensity.current) { maxWidth.toPx().roundToInt() }

      when {
        isLoading -> {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            CircularProgressIndicator()
            Text("Rendering PDF…", style = MaterialTheme.typography.bodyMedium)
          }
        }
        errorMessage != null -> {
          Text(
            text = errorMessage ?: "Unable to render PDF.",
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(24.dp),
          )
        }
        pageCount > 0 -> {
          val contentModifier =
            Modifier
              .fillMaxSize()
              .graphicsLayer {
                scaleX = zoomScale
                scaleY = zoomScale
                translationX = panX
                translationY = panY
              }

          val renderWidthPx =
            ((containerWidthPx * zoomScale.coerceAtMost(2.5f)).roundToInt()).coerceIn(480, 2200)

          if (verticalScroll) {
            LazyColumn(
              state = listState,
              contentPadding = PaddingValues(vertical = 12.dp, horizontal = 8.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
              userScrollEnabled = zoomScale <= 1.05f,
              modifier = contentModifier,
            ) {
              items(pageCount, key = { it }) { pageIndex ->
                PdfPageCard(
                  session = session,
                  pageIndex = pageIndex,
                  renderWidthPx = renderWidthPx,
                  nightMode = nightMode,
                )
              }
            }
          } else {
            HorizontalPager(
              state = pagerState,
              userScrollEnabled = zoomScale <= 1.05f,
              pageSpacing = 12.dp,
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
              modifier = contentModifier,
            ) { pageIndex ->
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                PdfPageCard(
                  session = session,
                  pageIndex = pageIndex,
                  renderWidthPx = renderWidthPx,
                  nightMode = nightMode,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PdfPageCard(
  session: PdfSession,
  pageIndex: Int,
  renderWidthPx: Int,
  nightMode: Boolean,
) {
  val aspectRatio = remember(pageIndex) { session.getPageAspectRatio(pageIndex) }
  var bitmap by remember(pageIndex, renderWidthPx) { mutableStateOf<Bitmap?>(null) }

  LaunchedEffect(pageIndex, renderWidthPx) {
    bitmap = session.renderPage(pageIndex, renderWidthPx)
  }

  Surface(
    shadowElevation = 2.dp,
    shape = RoundedCornerShape(6.dp),
    color = if (nightMode) Color(0xFF141820) else Color.White,
    modifier =
      Modifier
        .fillMaxWidth()
        .aspectRatio(aspectRatio.coerceIn(0.4f, 2.2f))
        .clip(RoundedCornerShape(6.dp)),
  ) {
    val activeBitmap = bitmap
    if (activeBitmap != null && !activeBitmap.isRecycled) {
      Image(
        bitmap = activeBitmap.asImageBitmap(),
        contentDescription = "PDF Page ${pageIndex + 1}",
        contentScale = ContentScale.Fit,
        colorFilter = if (nightMode) NightReadingColorFilter else null,
        modifier = Modifier.fillMaxSize(),
      )
    } else {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
      }
    }
  }
}
