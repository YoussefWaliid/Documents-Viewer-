package com.example.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.DocSwiftApplication
import com.example.R
import com.example.engine.ExcelSheet
import com.example.engine.OfficeContent
import com.example.engine.PptSlide
import com.example.engine.WordBlock
import com.example.model.DocumentItem
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.NightBackground
import com.example.ui.theme.NightBorder
import com.example.ui.theme.NightSurface
import com.example.ui.theme.NightTextPrimary
import com.example.ui.theme.NightTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficeViewerScreen(
  doc: DocumentItem,
  initialNightMode: Boolean,
  onBack: () -> Unit,
  onShare: () -> Unit,
) {
  val context = LocalContext.current
  val engine = remember { (context.applicationContext as DocSwiftApplication).container.officeEngine }

  var content by remember { mutableStateOf<OfficeContent?>(null) }
  var isLoading by remember { mutableStateOf(true) }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  var nightMode by remember(initialNightMode) { mutableStateOf(initialNightMode) }
  var showSearch by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var pptHorizontalPager by remember { mutableStateOf(true) }

  LaunchedEffect(doc.uriString) {
    isLoading = true
    errorMessage = null
    engine.parse(Uri.parse(doc.uriString), doc.extension)
      .onSuccess { parsed ->
        content = parsed
        isLoading = false
      }
      .onFailure { err ->
        errorMessage = err.localizedMessage ?: "Failed to parse ${doc.extension.uppercase()} file."
        isLoading = false
      }
  }

  val readerBg = if (nightMode) NightBackground else MaterialTheme.colorScheme.background
  val readerSurface = if (nightMode) NightSurface else MaterialTheme.colorScheme.surface
  val readerText = if (nightMode) NightTextPrimary else MaterialTheme.colorScheme.onSurface
  val readerMuted = if (nightMode) NightTextSecondary else MaterialTheme.colorScheme.onSurfaceVariant
  val readerBorder = if (nightMode) NightBorder else MaterialTheme.colorScheme.outlineVariant

  Scaffold(
    contentWindowInsets = WindowInsets.safeDrawing,
    containerColor = readerBg,
    topBar = {
      Column {
        TopAppBar(
          navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.testTag("office_back_button")) {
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
              val subtitle =
                when (val c = content) {
                  is OfficeContent.WordDocument -> "${c.wordCount} words • DOCX"
                  is OfficeContent.ExcelWorkbook -> "${c.sheets.size} sheet(s) • XLSX"
                  is OfficeContent.PowerPointDeck -> "${c.slides.size} slide(s) • PPTX"
                  is OfficeContent.PlainText -> "${c.lines.size} lines • ${doc.extension.uppercase()}"
                  else -> doc.extension.uppercase()
                }
              Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          },
          actions = {
            if (content is OfficeContent.PowerPointDeck) {
              IconButton(onClick = { pptHorizontalPager = !pptHorizontalPager }) {
                Icon(
                  imageVector = if (pptHorizontalPager) Icons.Filled.SwapVert else Icons.Filled.SwapHoriz,
                  contentDescription = "Toggle slide layout",
                )
              }
            }
            IconButton(onClick = { showSearch = !showSearch }) {
              Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = stringResource(R.string.cd_search_in_doc),
              )
            }
            IconButton(onClick = { nightMode = !nightMode }) {
              Icon(
                imageVector = if (nightMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                contentDescription = stringResource(R.string.cd_night_mode),
              )
            }
            IconButton(onClick = onShare) {
              Icon(
                imageVector = Icons.Filled.Share,
                contentDescription = stringResource(R.string.action_share),
              )
            }
          },
        )
        AnimatedVisibility(visible = showSearch) {
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Filter or highlight inside document…") },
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
            modifier =
              Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("office_search_input"),
          )
        }
      }
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      when {
        isLoading -> {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              CircularProgressIndicator()
              Text("Opening ${doc.extension.uppercase()}…", color = readerText)
            }
          }
        }
        errorMessage != null -> {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
              text = errorMessage ?: "Unable to read document.",
              color = MaterialTheme.colorScheme.error,
              modifier = Modifier.padding(24.dp),
            )
          }
        }
        else -> {
          when (val active = content) {
            is OfficeContent.WordDocument ->
              WordReaderView(
                doc = active,
                query = searchQuery,
                surfaceColor = readerSurface,
                textColor = readerText,
                borderColor = readerBorder,
              )
            is OfficeContent.ExcelWorkbook ->
              ExcelReaderView(
                workbook = active,
                query = searchQuery,
                surfaceColor = readerSurface,
                textColor = readerText,
                mutedColor = readerMuted,
                borderColor = readerBorder,
              )
            is OfficeContent.PowerPointDeck ->
              PptReaderView(
                deck = active,
                horizontalPager = pptHorizontalPager,
                query = searchQuery,
                surfaceColor = readerSurface,
                textColor = readerText,
                mutedColor = readerMuted,
                borderColor = readerBorder,
              )
            is OfficeContent.PlainText ->
              PlainTextReaderView(
                textDoc = active,
                query = searchQuery,
                textColor = readerText,
                mutedColor = readerMuted,
              )
            is OfficeContent.UnsupportedLegacy ->
              Box(
                modifier = Modifier.fillMaxSize().padding(28.dp),
                contentAlignment = Alignment.Center,
              ) {
                Card(
                  colors = CardDefaults.cardColors(containerColor = readerSurface),
                  border = BorderStroke(1.dp, readerBorder),
                ) {
                  Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Text(
                      text = "${active.extension} Legacy Format",
                      style = MaterialTheme.typography.titleLarge,
                      color = readerText,
                    )
                    Text(
                      text = active.message,
                      style = MaterialTheme.typography.bodyMedium,
                      color = readerMuted,
                    )
                  }
                }
              }
            null -> Unit
          }
        }
      }
    }
  }
}

@Composable
private fun WordReaderView(
  doc: OfficeContent.WordDocument,
  query: String,
  surfaceColor: Color,
  textColor: Color,
  borderColor: Color,
) {
  val filteredBlocks =
    remember(doc.blocks, query) {
      if (query.isBlank()) doc.blocks
      else {
        val q = query.lowercase()
        doc.blocks.filter { block ->
          when (block) {
            is WordBlock.Heading -> block.text.lowercase().contains(q)
            is WordBlock.Paragraph -> block.runs.joinToString("") { it.text }.lowercase().contains(q)
            is WordBlock.Table -> block.rows.flatten().any { it.lowercase().contains(q) }
          }
        }
      }
    }

  SelectionContainer {
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      modifier = Modifier.fillMaxSize().widthIn(max = 780.dp),
    ) {
      items(filteredBlocks) { block ->
        when (block) {
          is WordBlock.Heading -> {
            val style =
              when (block.level) {
                1 -> MaterialTheme.typography.headlineMedium
                2 -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleMedium
              }
            Text(
              text = block.text,
              style = style,
              color = textColor,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(top = 6.dp),
            )
          }
          is WordBlock.Paragraph -> {
            val annotated =
              buildAnnotatedString {
                if (block.isBullet) {
                  withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("•  ") }
                }
                block.runs.forEach { run ->
                  withStyle(
                    SpanStyle(
                      fontWeight = if (run.bold) FontWeight.Bold else FontWeight.Normal,
                      fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
                      textDecoration =
                        if (run.underline) TextDecoration.Underline else TextDecoration.None,
                    )
                  ) {
                    append(run.text)
                  }
                }
              }
            Text(
              text = annotated,
              style = MaterialTheme.typography.bodyLarge,
              color = textColor,
              modifier = Modifier.padding(start = if (block.isBullet) 8.dp else 0.dp),
            )
          }
          is WordBlock.Table -> {
            Column(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .horizontalScroll(rememberScrollState())
                  .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                  .background(surfaceColor, RoundedCornerShape(8.dp)),
            ) {
              block.rows.forEachIndexed { rowIdx, row ->
                Row {
                  row.forEach { cell ->
                    Text(
                      text = cell,
                      style = MaterialTheme.typography.bodyMedium,
                      fontWeight = if (rowIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                      color = textColor,
                      modifier =
                        Modifier
                          .widthIn(min = 100.dp, max = 220.dp)
                          .border(0.5.dp, borderColor)
                          .padding(8.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ExcelReaderView(
  workbook: OfficeContent.ExcelWorkbook,
  query: String,
  surfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
) {
  if (workbook.sheets.isEmpty()) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      Text("Workbook has no sheets.", color = mutedColor)
    }
    return
  }

  var selectedSheetIndex by remember { mutableIntStateOf(0) }
  val activeSheet = workbook.sheets[selectedSheetIndex.coerceIn(0, workbook.sheets.lastIndex)]

  Column(modifier = Modifier.fillMaxSize()) {
    if (workbook.sheets.size > 1) {
      ScrollableTabRow(selectedTabIndex = selectedSheetIndex, edgePadding = 12.dp) {
        workbook.sheets.forEachIndexed { idx, sheet ->
          Tab(
            selected = idx == selectedSheetIndex,
            onClick = { selectedSheetIndex = idx },
            text = { Text(sheet.name, maxLines = 1) },
          )
        }
      }
    }

    SpreadsheetGrid(
      sheet = activeSheet,
      query = query,
      surfaceColor = surfaceColor,
      textColor = textColor,
      mutedColor = mutedColor,
      borderColor = borderColor,
    )
  }
}

@Composable
private fun SpreadsheetGrid(
  sheet: ExcelSheet,
  query: String,
  surfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
) {
  val horizontalScroll = rememberScrollState()
  val cellWidth = 128.dp
  val rowNumWidth = 48.dp

  val displayedRows =
    remember(sheet.rows, query) {
      val indexed = sheet.rows.mapIndexed { idx, row -> (idx + 1) to row }
      if (query.isBlank()) indexed
      else {
        val q = query.lowercase()
        indexed.filter { (_, row) -> row.any { it.lowercase().contains(q) } }
      }
    }

  Column(modifier = Modifier.fillMaxSize()) {
    // Sticky column header row (A, B, C...)
    Row(
      modifier =
        Modifier
          .fillMaxWidth()
          .background(surfaceColor)
          .horizontalScroll(horizontalScroll),
    ) {
      Box(
        modifier =
          Modifier
            .width(rowNumWidth)
            .height(34.dp)
            .border(0.5.dp, borderColor),
        contentAlignment = Alignment.Center,
      ) {
        Text("#", style = MaterialTheme.typography.labelSmall, color = mutedColor)
      }
      sheet.columnHeaders.forEach { colName ->
        Box(
          modifier =
            Modifier
              .width(cellWidth)
              .height(34.dp)
              .border(0.5.dp, borderColor),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = colName,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
      items(displayedRows, key = { it.first }) { (rowNum, rowCells) ->
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .horizontalScroll(horizontalScroll),
        ) {
          Box(
            modifier =
              Modifier
                .width(rowNumWidth)
                .height(40.dp)
                .background(surfaceColor)
                .border(0.5.dp, borderColor),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = rowNum.toString(),
              style = MaterialTheme.typography.labelSmall,
              color = mutedColor,
            )
          }
          rowCells.forEach { value ->
            Box(
              modifier =
                Modifier
                  .width(cellWidth)
                  .height(40.dp)
                  .border(0.5.dp, borderColor)
                  .padding(horizontal = 8.dp),
              contentAlignment = Alignment.CenterStart,
            ) {
              Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = JetBrainsMonoFamily,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PptReaderView(
  deck: OfficeContent.PowerPointDeck,
  horizontalPager: Boolean,
  query: String,
  surfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
) {
  val slides =
    remember(deck.slides, query) {
      if (query.isBlank()) deck.slides
      else {
        val q = query.lowercase()
        deck.slides.filter { slide ->
          slide.title.lowercase().contains(q) ||
            slide.bodyParagraphs.any { it.lowercase().contains(q) } ||
            slide.notes.lowercase().contains(q)
        }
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
          totalSlides = slides.size,
          surfaceColor = surfaceColor,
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
      modifier = Modifier.fillMaxSize().widthIn(max = 780.dp),
    ) {
      items(slides, key = { it.slideNumber }) { slide ->
        SlideCard(
          slide = slide,
          totalSlides = deck.slides.size,
          surfaceColor = surfaceColor,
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
  surfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
  modifier: Modifier = Modifier,
) {
  Card(
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = surfaceColor),
    border = BorderStroke(1.dp, borderColor),
    modifier = modifier,
  ) {
    LazyColumn(
      contentPadding = PaddingValues(20.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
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
        }
      }
      item {
        Text(
          text = slide.title,
          style = MaterialTheme.typography.headlineMedium,
          color = textColor,
        )
      }
      items(slide.bodyParagraphs) { paragraph ->
        Text(
          text = "•  $paragraph",
          style = MaterialTheme.typography.bodyLarge,
          color = textColor,
        )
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
          Text(
            text = slide.notes,
            style = MaterialTheme.typography.bodyMedium,
            color = mutedColor,
          )
        }
      }
    }
  }
}

@Composable
private fun PlainTextReaderView(
  textDoc: OfficeContent.PlainText,
  query: String,
  textColor: Color,
  mutedColor: Color,
) {
  val lines =
    remember(textDoc.lines, query) {
      val indexed = textDoc.lines.mapIndexed { idx, line -> (idx + 1) to line }
      if (query.isBlank()) indexed
      else {
        val q = query.lowercase()
        indexed.filter { (_, line) -> line.lowercase().contains(q) }
      }
    }

  SelectionContainer {
    LazyColumn(
      contentPadding = PaddingValues(14.dp),
      verticalArrangement = Arrangement.spacedBy(3.dp),
      modifier = Modifier.fillMaxSize().widthIn(max = 860.dp),
    ) {
      itemsIndexed(lines, key = { _, item -> item.first }) { _, (lineNum, text) ->
        Row(modifier = Modifier.fillMaxWidth()) {
          Text(
            text = lineNum.toString().padStart(4, ' '),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFamily,
            color = mutedColor,
            modifier = Modifier.width(44.dp),
          )
          Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = JetBrainsMonoFamily,
            color = textColor,
          )
        }
      }
    }
  }
}
