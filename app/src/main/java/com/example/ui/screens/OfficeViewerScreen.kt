package com.example.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.DocSwiftApplication
import com.example.R
import com.example.engine.OfficeContent
import com.example.engine.OfficeXmlUtils
import com.example.engine.TextAlign as DocTextAlign
import com.example.engine.WordBlock
import com.example.model.DocumentItem
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.NightBackground
import com.example.ui.theme.NightBorder
import com.example.ui.theme.NightSurface
import com.example.ui.theme.NightSurfaceElevated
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
  val readerAltSurface = if (nightMode) NightSurfaceElevated else MaterialTheme.colorScheme.surfaceVariant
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
                  is OfficeContent.LegacyFallbackDocument -> "${c.extension} Legacy Preview"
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
            placeholder = { Text("Filter or search inside document…") },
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
                nightMode = nightMode,
                surfaceColor = readerSurface,
                altSurfaceColor = readerAltSurface,
                textColor = readerText,
                borderColor = readerBorder,
              )
            is OfficeContent.ExcelWorkbook ->
              ExcelReaderView(
                workbook = active,
                query = searchQuery,
                nightMode = nightMode,
                surfaceColor = readerSurface,
                altSurfaceColor = readerAltSurface,
                textColor = readerText,
                mutedColor = readerMuted,
                borderColor = readerBorder,
              )
            is OfficeContent.PowerPointDeck ->
              PptReaderView(
                deck = active,
                horizontalPager = pptHorizontalPager,
                query = searchQuery,
                nightMode = nightMode,
                surfaceColor = readerSurface,
                altSurfaceColor = readerAltSurface,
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
            is OfficeContent.LegacyFallbackDocument ->
              LegacyFallbackView(
                doc = active,
                surfaceColor = readerSurface,
                textColor = readerText,
                mutedColor = readerMuted,
                borderColor = readerBorder,
              )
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
  nightMode: Boolean,
  surfaceColor: Color,
  altSurfaceColor: Color,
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
            is WordBlock.ImageBlock -> true
          }
        }
      }
    }

  SelectionContainer {
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      modifier = Modifier.fillMaxSize().widthIn(max = 820.dp),
    ) {
      if (filteredBlocks.isEmpty()) {
        item {
          Text(
            text = "No readable text blocks found in this Word document.",
            style = MaterialTheme.typography.bodyLarge,
            color = textColor,
            modifier = Modifier.padding(24.dp),
          )
        }
      }
      items(filteredBlocks) { block ->
        when (block) {
          is WordBlock.Heading -> {
            val style =
              when (block.level) {
                1 -> MaterialTheme.typography.headlineMedium
                2 -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleMedium
              }
            val align = resolveTextAlign(block.align, block.isRtl)
            val direction = if (block.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
              Text(
                text = block.text,
                style =
                  style.copy(
                    textDirection = if (block.isRtl) TextDirection.Rtl else TextDirection.Content,
                  ),
                color = textColor,
                fontWeight = FontWeight.Bold,
                textAlign = align,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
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
            val direction = if (block.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            val indentDp =
              if (block.isBullet) (10 + block.indentLevel * 14).dp else (block.indentLevel * 14).dp
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
              Text(
                text = annotated,
                style =
                  MaterialTheme.typography.bodyLarge.copy(
                    textDirection = if (block.isRtl) TextDirection.Rtl else TextDirection.Content,
                  ),
                color = textColor,
                textAlign = resolveTextAlign(block.align, block.isRtl),
                modifier = Modifier.fillMaxWidth().padding(start = indentDp),
              )
            }
          }
          is WordBlock.ImageBlock -> {
            if (block.isSmallIcon) {
              Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                Image(
                  bitmap = block.bitmap.asImageBitmap(),
                  contentDescription = block.description,
                  contentScale = ContentScale.Fit,
                  modifier = Modifier.widthIn(max = 88.dp).heightIn(max = 88.dp),
                )
              }
            } else {
              Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceColor),
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Image(
                  bitmap = block.bitmap.asImageBitmap(),
                  contentDescription = block.description,
                  contentScale = ContentScale.Fit,
                  modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(6.dp),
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
    }
  }
}

@Composable
internal fun OoxmlTableView(
  rows: List<List<String>>,
  surfaceColor: Color,
  headerSurfaceColor: Color,
  textColor: Color,
  borderColor: Color,
) {
  val colCount = remember(rows) { rows.maxOfOrNull { it.size } ?: 0 }
  if (colCount == 0) return

  val colWidthsDp =
    remember(rows, colCount) {
      IntArray(colCount) { col ->
        val maxLen =
          rows.maxOfOrNull { row ->
            row.getOrNull(col)?.lines()?.maxOfOrNull { it.length } ?: 0
          } ?: 6
        (maxLen * 8 + 26).coerceIn(88, 230)
      }
    }

  val isTableRtl =
    remember(rows) {
      rows.any { row -> row.any { OfficeXmlUtils.containsRtlText(it) } }
    }

  CompositionLocalProvider(
    LocalLayoutDirection provides (if (isTableRtl) LayoutDirection.Rtl else LayoutDirection.Ltr)
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .border(1.dp, borderColor, RoundedCornerShape(8.dp))
          .background(surfaceColor, RoundedCornerShape(8.dp)),
    ) {
      rows.forEachIndexed { rowIdx, row ->
        Row(
          modifier =
            Modifier
              .height(IntrinsicSize.Max)
              .background(if (rowIdx == 0) headerSurfaceColor else surfaceColor),
        ) {
          for (colIdx in 0 until colCount) {
            val cell = row.getOrNull(colIdx).orEmpty()
            val cellIsRtl = OfficeXmlUtils.containsRtlText(cell)
            Box(
              modifier =
                Modifier
                  .width(colWidthsDp[colIdx].dp)
                  .fillMaxHeight()
                  .border(0.5.dp, borderColor)
                  .padding(horizontal = 10.dp, vertical = 8.dp),
              contentAlignment = if (cellIsRtl) Alignment.CenterStart else Alignment.CenterStart,
            ) {
              Text(
                text = cell,
                style =
                  MaterialTheme.typography.bodyMedium.copy(
                    textDirection = if (cellIsRtl) TextDirection.Rtl else TextDirection.Content,
                  ),
                fontWeight = if (rowIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = if (cellIsRtl) TextAlign.Right else TextAlign.Start,
                color = textColor,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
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
        val rtl = OfficeXmlUtils.containsRtlText(text)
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
            style =
              MaterialTheme.typography.bodyMedium.copy(
                textDirection = if (rtl) TextDirection.Rtl else TextDirection.Content,
              ),
            fontFamily = if (rtl) MaterialTheme.typography.bodyMedium.fontFamily else JetBrainsMonoFamily,
            textAlign = if (rtl) TextAlign.Right else TextAlign.Start,
            color = textColor,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@Composable
private fun LegacyFallbackView(
  doc: OfficeContent.LegacyFallbackDocument,
  surfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
) {
  SelectionContainer {
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.fillMaxSize().widthIn(max = 800.dp),
    ) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = surfaceColor),
          border = BorderStroke(1.dp, borderColor),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "${doc.extension} Legacy Format Notice",
              style = MaterialTheme.typography.titleMedium,
              color = textColor,
            )
            Text(text = doc.notice, style = MaterialTheme.typography.bodyMedium, color = mutedColor)
          }
        }
      }
      items(doc.extractedLines) { line ->
        val rtl = OfficeXmlUtils.containsRtlText(line)
        Text(
          text = line,
          style =
            MaterialTheme.typography.bodyMedium.copy(
              textDirection = if (rtl) TextDirection.Rtl else TextDirection.Content,
            ),
          textAlign = if (rtl) TextAlign.Right else TextAlign.Start,
          color = textColor,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }
}

private fun resolveTextAlign(align: DocTextAlign, isRtl: Boolean): TextAlign =
  when (align) {
    DocTextAlign.CENTER -> TextAlign.Center
    DocTextAlign.END -> if (isRtl) TextAlign.Left else TextAlign.Right
    DocTextAlign.START -> if (isRtl) TextAlign.Right else TextAlign.Start
  }
