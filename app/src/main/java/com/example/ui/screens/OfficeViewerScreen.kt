package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.DocSwiftApplication
import com.example.R
import com.example.engine.OfficeContent
import com.example.engine.OfficeEditSaver
import com.example.engine.OfficeXmlUtils
import com.example.engine.ReadOnlyDocumentUriException
import com.example.engine.WordTableCell
import com.example.model.DocumentItem
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.NightBackground
import com.example.ui.theme.NightBorder
import com.example.ui.theme.NightSurface
import com.example.ui.theme.NightSurfaceElevated
import com.example.ui.theme.NightTextPrimary
import com.example.ui.theme.NightTextSecondary
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficeViewerScreen(
  doc: DocumentItem,
  initialNightMode: Boolean,
  onBack: () -> Unit,
  onShare: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }
  val engine = remember { (context.applicationContext as DocSwiftApplication).container.officeEngine }

  var activeUriString by rememberSaveable(doc.uriString) { mutableStateOf(doc.uriString) }
  var reloadTrigger by remember { mutableIntStateOf(0) }

  var content by remember { mutableStateOf<OfficeContent?>(null) }
  var isLoading by remember { mutableStateOf(true) }
  var isSaving by remember { mutableStateOf(false) }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  var nightMode by remember(initialNightMode) { mutableStateOf(initialNightMode) }
  var showSearch by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var pptHorizontalPager by rememberSaveable { mutableStateOf(true) }
  var pptLandscapeMode by rememberSaveable { mutableStateOf(false) }

  // Editing state for DOCX & XLSX
  val extLower = remember(doc.extension) { doc.extension.lowercase(Locale.ROOT) }
  val supportsEditing = extLower == "docx" || extLower == "xlsx"
  var isEditMode by rememberSaveable { mutableStateOf(false) }
  var showDiscardPrompt by remember { mutableStateOf(false) }

  val wordBlockEdits = remember(doc.uriString) { mutableStateMapOf<String, String>() }
  val wordTableCellEdits = remember(doc.uriString) { mutableStateMapOf<Triple<Int, Int, Int>, String>() }
  var wordAppendedParagraphs by remember(doc.uriString) { mutableStateOf<List<String>>(emptyList()) }
  val excelCellEdits = remember(doc.uriString) { mutableStateMapOf<Triple<Int, Int, Int>, String>() }

  val hasUnsavedChanges =
    wordBlockEdits.isNotEmpty() ||
      wordTableCellEdits.isNotEmpty() ||
      wordAppendedParagraphs.isNotEmpty() ||
      excelCellEdits.isNotEmpty()

  fun clearUnsavedEdits() {
    wordBlockEdits.clear()
    wordTableCellEdits.clear()
    wordAppendedParagraphs = emptyList()
    excelCellEdits.clear()
  }

  suspend fun performSave(targetUri: Uri, isCopy: Boolean) {
    val sourceUri = Uri.parse(activeUriString)
    isSaving = true
    val result =
      when (val active = content) {
        is OfficeContent.WordDocument ->
          OfficeEditSaver.saveDocx(
            context = context,
            sourceUri = sourceUri,
            targetUri = targetUri,
            blockEdits = wordBlockEdits.toMap(),
            tableCellEdits = wordTableCellEdits.toMap(),
            appendedParagraphs = wordAppendedParagraphs,
          )
        is OfficeContent.ExcelWorkbook ->
          OfficeEditSaver.saveXlsx(
            context = context,
            sourceUri = sourceUri,
            targetUri = targetUri,
            sheetZipPaths = active.sheets.map { it.zipPath },
            cellEdits = excelCellEdits.toMap(),
          )
        else -> Result.failure(IllegalStateException("Editing is supported for DOCX and XLSX files."))
      }
    isSaving = false

    result
      .onSuccess {
        activeUriString = targetUri.toString()
        clearUnsavedEdits()
        isEditMode = false
        reloadTrigger++
        snackbarHostState.showSnackbar(
          if (isCopy) "Saved edited copy successfully" else "Changes saved to file"
        )
      }
      .onFailure { err ->
        if (err !is ReadOnlyDocumentUriException) {
          snackbarHostState.showSnackbar(err.localizedMessage ?: "Failed to save changes.")
        }
      }
  }

  val saveAsLauncher =
    rememberLauncherForActivityResult(
      ActivityResultContracts.CreateDocument(
        if (extLower == "xlsx") {
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        } else {
          "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        }
      )
    ) { targetUri ->
      if (targetUri != null) {
        scope.launch { performSave(targetUri, isCopy = true) }
      }
    }

  fun triggerSave() {
    if (!hasUnsavedChanges || isSaving) return
    scope.launch {
      val sourceUri = Uri.parse(activeUriString)
      val active = content
      isSaving = true
      val directResult =
        when (active) {
          is OfficeContent.WordDocument ->
            OfficeEditSaver.saveDocx(
              context = context,
              sourceUri = sourceUri,
              targetUri = sourceUri,
              blockEdits = wordBlockEdits.toMap(),
              tableCellEdits = wordTableCellEdits.toMap(),
              appendedParagraphs = wordAppendedParagraphs,
            )
          is OfficeContent.ExcelWorkbook ->
            OfficeEditSaver.saveXlsx(
              context = context,
              sourceUri = sourceUri,
              targetUri = targetUriCompat(sourceUri),
              sheetZipPaths = active.sheets.map { it.zipPath },
              cellEdits = excelCellEdits.toMap(),
            )
          else -> Result.failure(IllegalStateException("Unsupported edit type"))
        }
      isSaving = false

      directResult
        .onSuccess {
          clearUnsavedEdits()
          isEditMode = false
          reloadTrigger++
          snackbarHostState.showSnackbar("Changes saved to file")
        }
        .onFailure { err ->
          if (err is ReadOnlyDocumentUriException) {
            saveAsLauncher.launch("Edited_${doc.name}")
          } else {
            snackbarHostState.showSnackbar(err.localizedMessage ?: "Unable to save directly; choose location")
            saveAsLauncher.launch("Edited_${doc.name}")
          }
        }
    }
  }

  LaunchedEffect(activeUriString, reloadTrigger) {
    isLoading = true
    errorMessage = null
    engine.parse(Uri.parse(activeUriString), doc.extension)
      .onSuccess { parsed ->
        content = parsed
        isLoading = false
      }
      .onFailure { err ->
        errorMessage = err.localizedMessage ?: "Failed to parse ${doc.extension.uppercase()} file."
        isLoading = false
      }
  }

  BackHandler(enabled = hasUnsavedChanges && !pptLandscapeMode) {
    showDiscardPrompt = true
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
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      if (!(content is OfficeContent.PowerPointDeck && pptLandscapeMode)) {
        Column {
          TopAppBar(
            navigationIcon = {
              IconButton(
                onClick = {
                  if (hasUnsavedChanges) showDiscardPrompt = true else onBack()
                },
                modifier = Modifier.testTag("office_back_button"),
              ) {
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
                    is OfficeContent.WordDocument ->
                      "${c.wordCount} words • DOCX" + if (hasUnsavedChanges) " • Unsaved" else ""
                    is OfficeContent.ExcelWorkbook ->
                      "${c.sheets.size} sheet(s) • XLSX" + if (hasUnsavedChanges) " • Unsaved" else ""
                    is OfficeContent.PowerPointDeck -> "${c.slides.size} slide(s) • PPTX"
                    is OfficeContent.PlainText -> "${c.lines.size} lines • ${doc.extension.uppercase()}"
                    is OfficeContent.LegacyFallbackDocument -> "${c.extension} Legacy Preview"
                    else -> doc.extension.uppercase()
                  }
                Text(
                  text = subtitle,
                  style = MaterialTheme.typography.labelSmall,
                  color =
                    if (hasUnsavedChanges) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            },
            actions = {
              if (supportsEditing && content != null) {
                if (hasUnsavedChanges) {
                  IconButton(
                    onClick = ::triggerSave,
                    enabled = !isSaving,
                    modifier = Modifier.testTag("office_save_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Filled.Save,
                      contentDescription = "Save changes",
                      tint = MaterialTheme.colorScheme.primary,
                    )
                  }
                }
                IconButton(
                  onClick = { isEditMode = !isEditMode },
                  modifier = Modifier.testTag("office_edit_toggle"),
                ) {
                  Icon(
                    imageVector = if (isEditMode) Icons.Filled.Check else Icons.Filled.Edit,
                    contentDescription = if (isEditMode) "Done editing" else "Edit document",
                    tint =
                      if (isEditMode) MaterialTheme.colorScheme.primary
                      else MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
              if (content is OfficeContent.PowerPointDeck) {
                IconButton(onClick = { pptLandscapeMode = !pptLandscapeMode }) {
                  Icon(
                    imageVector = Icons.Filled.ScreenRotation,
                    contentDescription = "Landscape presentation mode",
                  )
                }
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
                isEditMode = isEditMode,
                canEdit = supportsEditing,
                blockEdits = wordBlockEdits,
                tableCellEdits = wordTableCellEdits,
                appendedParagraphs = wordAppendedParagraphs,
                onEditBlock = { id, newText -> wordBlockEdits[id] = newText },
                onEditTableCell = { tIdx, rIdx, cIdx, newText ->
                  wordTableCellEdits[Triple(tIdx, rIdx, cIdx)] = newText
                },
                onAddParagraph = { newText ->
                  wordAppendedParagraphs = wordAppendedParagraphs + newText
                },
                onUpdateAppendedParagraph = { idx, newText ->
                  wordAppendedParagraphs =
                    wordAppendedParagraphs.toMutableList().apply {
                      if (idx in indices) set(idx, newText)
                    }
                },
                surfaceColor = readerSurface,
                altSurfaceColor = readerAltSurface,
                textColor = readerText,
                mutedColor = readerMuted,
                borderColor = readerBorder,
                onShare = onShare,
              )
            is OfficeContent.ExcelWorkbook ->
              ExcelReaderView(
                workbook = active,
                query = searchQuery,
                nightMode = nightMode,
                isEditMode = isEditMode,
                canEdit = supportsEditing,
                editedCells = excelCellEdits,
                onEditCell = { sheetIdx, rowNum, colIdx, newVal ->
                  excelCellEdits[Triple(sheetIdx, rowNum, colIdx)] = newVal
                },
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
                isLandscape = pptLandscapeMode,
                onToggleLandscape = { pptLandscapeMode = !pptLandscapeMode },
                onToggleNightMode = { nightMode = !nightMode },
                onShare = onShare,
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

  if (showDiscardPrompt) {
    AlertDialog(
      onDismissRequest = { showDiscardPrompt = false },
      title = { Text("Unsaved Changes") },
      text = { Text("You have edited this document. Would you like to save your changes before leaving?") },
      confirmButton = {
        Button(
          onClick = {
            showDiscardPrompt = false
            triggerSave()
          }
        ) {
          Text("Save")
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            showDiscardPrompt = false
            clearUnsavedEdits()
            onBack()
          }
        ) {
          Text("Discard")
        }
      },
    )
  }
}

private fun targetUriCompat(uri: Uri): Uri = uri

@Composable
internal fun OoxmlStringTableView(
  rows: List<List<String>>,
  surfaceColor: Color,
  headerSurfaceColor: Color,
  textColor: Color,
  borderColor: Color,
) {
  val mapped =
    remember(rows) {
      rows.map { row -> row.map { WordTableCell(text = it, colSpan = 1) } }
    }
  OoxmlWordTableView(
    rows = mapped,
    tableIndex = -1,
    isCompact = false,
    isEditMode = false,
    tableCellEdits = emptyMap(),
    onCellClick = { _, _, _ -> },
    surfaceColor = surfaceColor,
    headerSurfaceColor = headerSurfaceColor,
    textColor = textColor,
    borderColor = borderColor,
  )
}

@Composable
internal fun OoxmlWordTableView(
  rows: List<List<WordTableCell>>,
  tableIndex: Int,
  isCompact: Boolean,
  isEditMode: Boolean,
  tableCellEdits: Map<Triple<Int, Int, Int>, String>,
  onCellClick: (rowIdx: Int, colIdx: Int, currentText: String) -> Unit,
  surfaceColor: Color,
  headerSurfaceColor: Color,
  textColor: Color,
  borderColor: Color,
) {
  val colCount = remember(rows) { rows.maxOfOrNull { row -> row.sumOf { it.colSpan } } ?: 0 }
  if (colCount == 0) return

  val isTableRtl =
    remember(rows) {
      rows.any { row -> row.any { OfficeXmlUtils.containsRtlText(it.text) } }
    }

  // Compute unmerged single-column weights so short number columns stay narrow (e.g. "1.")
  // and question/description columns receive generous space without clipping off the right edge.
  val colWeights =
    remember(rows, colCount) {
      FloatArray(colCount) { col ->
        var maxChars = 4
        for (row in rows) {
          var cursor = 0
          for (cell in row) {
            if (cursor == col && cell.colSpan == 1) {
              val longest = cell.text.lines().maxOfOrNull { it.length } ?: 0
              if (longest > maxChars) maxChars = longest
            }
            cursor += cell.colSpan
          }
        }
        maxChars.coerceIn(4, 38).toFloat()
      }
    }

  BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
    val fitToWidth = colCount <= 3
    val availableDp = maxWidth
    val sumWeights = colWeights.sum().coerceAtLeast(1f)
    val fontStyle =
      if (isCompact) MaterialTheme.typography.bodyMedium.copy(fontSize = 9.5.sp, lineHeight = 13.sp)
      else MaterialTheme.typography.bodyMedium

    CompositionLocalProvider(
      LocalLayoutDirection provides (if (isTableRtl) LayoutDirection.Rtl else LayoutDirection.Ltr)
    ) {
      val tableModifier =
        if (fitToWidth) {
          Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .background(surfaceColor, RoundedCornerShape(8.dp))
        } else {
          Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .background(surfaceColor, RoundedCornerShape(8.dp))
        }

      Column(modifier = tableModifier) {
        rows.forEachIndexed { rowIdx, row ->
          Row(
            modifier =
              Modifier
                .let { if (fitToWidth) it.fillMaxWidth() else it }
                .height(IntrinsicSize.Max)
                .background(if (rowIdx == 0) headerSurfaceColor else surfaceColor),
          ) {
            var colCursor = 0
            row.forEachIndexed { cellIdx, cell ->
              val span = cell.colSpan.coerceIn(1, (colCount - colCursor).coerceAtLeast(1))
              val editKey = Triple(tableIndex, rowIdx, cellIdx)
              val shownText = tableCellEdits[editKey] ?: cell.text
              val cellIsRtl = OfficeXmlUtils.containsRtlText(shownText)
              val isCellEdited = editKey in tableCellEdits

              val spanWeight =
                (colCursor until (colCursor + span)).sumOf { colWeights[it].toDouble() }.toFloat()

              val cellModifier =
                if (fitToWidth) {
                  val proportionalDp = (availableDp * (spanWeight / sumWeights)).coerceAtLeast(42.dp)
                  Modifier.weight(spanWeight).widthIn(min = 38.dp).coerceUnused(proportionalDp)
                } else {
                  val fixedDp = (spanWeight * 8f + 26f).coerceIn(72f, 230f).dp
                  Modifier.width(fixedDp)
                }

              Box(
                modifier =
                  cellModifier
                    .fillMaxHeight()
                    .background(
                      if (isCellEdited) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                      else Color.Transparent
                    )
                    .border(0.5.dp, borderColor)
                    .let {
                      if (isEditMode && tableIndex >= 0) {
                        it.clickable { onCellClick(rowIdx, cellIdx, shownText) }
                      } else it
                    }
                    .padding(horizontal = if (isCompact) 7.dp else 10.dp, vertical = if (isCompact) 6.dp else 8.dp),
                contentAlignment = Alignment.CenterStart,
              ) {
                Text(
                  text = shownText,
                  style =
                    fontStyle.copy(
                      textDirection = if (cellIsRtl) TextDirection.Rtl else TextDirection.Content,
                    ),
                  fontWeight = if (rowIdx == 0 || span > 1) FontWeight.SemiBold else FontWeight.Normal,
                  textAlign = if (cellIsRtl) TextAlign.Right else TextAlign.Start,
                  color = textColor,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
              colCursor += span
            }
          }
        }
      }
    }
  }
}

private fun Modifier.coerceUnused(@Suppress("UNUSED_PARAMETER") unused: androidx.compose.ui.unit.Dp): Modifier =
  this

internal fun Color.luminanceCompat(): Float =
  0.2126f * red + 0.7152f * green + 0.0722f * blue

internal fun isColorDark(color: Color): Boolean = color.luminanceCompat() < 0.45f

internal fun resolveContrastSafeRunColor(hex: String?, bgColor: Color): Color? {
  if (hex.isNullOrBlank()) return null
  val parsed =
    runCatching { Color(android.graphics.Color.parseColor("#${hex.trim().removePrefix("#")}")) }
      .getOrNull() ?: return null
  val bgDark = isColorDark(bgColor)
  val lum = parsed.luminanceCompat()
  if (!bgDark && lum > 0.62f) return null
  if (bgDark && lum < 0.25f) return null
  return parsed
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
