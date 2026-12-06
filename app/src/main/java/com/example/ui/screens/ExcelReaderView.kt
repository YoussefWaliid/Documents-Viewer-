package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.ExcelCell
import com.example.engine.ExcelSheet
import com.example.engine.OfficeContent
import com.example.engine.OfficeXmlUtils
import com.example.engine.TextAlign as DocTextAlign
import com.example.ui.theme.JetBrainsMonoFamily
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun ExcelReaderView(
  workbook: OfficeContent.ExcelWorkbook,
  query: String,
  nightMode: Boolean,
  isEditMode: Boolean,
  canEdit: Boolean,
  editedCells: Map<Triple<Int, Int, Int>, String>,
  onEditCell: (sheetIndex: Int, rowNumber: Int, colIdx: Int, newValue: String) -> Unit,
  surfaceColor: Color,
  altSurfaceColor: Color,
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

  var selectedSheetIndex by rememberSaveable { mutableIntStateOf(0) }
  val safeSheetIdx = selectedSheetIndex.coerceIn(0, workbook.sheets.lastIndex)
  val activeSheet = workbook.sheets[safeSheetIdx]

  var selectedCellCoord by remember(safeSheetIdx) { mutableStateOf<String?>(null) }
  var selectedRowCol by remember(safeSheetIdx) { mutableStateOf<Pair<Int, Int>?>(null) }
  var selectedCellValue by remember(safeSheetIdx) { mutableStateOf<String?>(null) }
  var editingTarget by remember { mutableStateOf<Triple<Int, Int, String>?>(null) } // rowNum, colIdx, coord
  var editingInputText by remember { mutableStateOf("") }

  var zoomScale by rememberSaveable { mutableFloatStateOf(1.0f) }

  Box(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
      if (workbook.sheets.size > 1) {
        ScrollableTabRow(selectedTabIndex = safeSheetIdx, edgePadding = 12.dp) {
          workbook.sheets.forEachIndexed { idx, sheet ->
            Tab(
              selected = idx == safeSheetIdx,
              onClick = { selectedSheetIndex = idx },
              text = { Text(sheet.name, maxLines = 1) },
            )
          }
        }
      }

      // Cell Inspector / Formula Bar + Quick Edit trigger
      Surface(
        color = altSurfaceColor,
        border = BorderStroke(0.5.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(6.dp),
          ) {
            Text(
              text = selectedCellCoord ?: "fx",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
          }
          val liveSelectedText =
            selectedRowCol?.let { (r, c) ->
              editedCells[Triple(safeSheetIdx, r, c)] ?: selectedCellValue
            }
          val inspectIsRtl = liveSelectedText != null && OfficeXmlUtils.containsRtlText(liveSelectedText)
          Text(
            text = liveSelectedText ?: if (isEditMode) "Tap any cell to edit" else "Tap any cell to inspect",
            style =
              MaterialTheme.typography.bodyMedium.copy(
                textDirection = if (inspectIsRtl) TextDirection.Rtl else TextDirection.Content,
              ),
            color = if (liveSelectedText != null) textColor else mutedColor,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          if (canEdit && selectedRowCol != null && selectedCellCoord != null) {
            IconButton(
              onClick = {
                val (r, c) = selectedRowCol!!
                editingTarget = Triple(r, c, selectedCellCoord!!)
                editingInputText =
                  editedCells[Triple(safeSheetIdx, r, c)]
                    ?: activeSheet.rows.firstOrNull { it.rowNumber == r }?.cells?.getOrNull(c)?.rawValue
                    ?: ""
              },
              modifier = Modifier.size(34.dp).testTag("excel_edit_cell_button"),
            ) {
              Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = "Edit cell",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }

      SpreadsheetGrid(
        sheet = activeSheet,
        sheetIndex = safeSheetIdx,
        query = query,
        zoomScale = zoomScale,
        onZoomChange = { next -> zoomScale = next.coerceIn(0.65f, 2.2f) },
        nightMode = nightMode,
        editedCells = editedCells,
        selectedCoord = selectedCellCoord,
        onCellTap = { coord, rowNum, colIdx, display, rawForEdit ->
          selectedCellCoord = coord
          selectedRowCol = rowNum to colIdx
          selectedCellValue = display
          if (isEditMode && canEdit) {
            editingTarget = Triple(rowNum, colIdx, coord)
            editingInputText = editedCells[Triple(safeSheetIdx, rowNum, colIdx)] ?: rawForEdit
          }
        },
        surfaceColor = surfaceColor,
        altSurfaceColor = altSurfaceColor,
        textColor = textColor,
        mutedColor = mutedColor,
        borderColor = borderColor,
      )
    }

    // Compact Floating Zoom Pill (- | 100% | +)
    Surface(
      shape = CircleShape,
      color = altSurfaceColor.copy(alpha = 0.94f),
      tonalElevation = 6.dp,
      shadowElevation = 6.dp,
      border = BorderStroke(1.dp, borderColor),
      modifier =
        Modifier
          .align(Alignment.BottomEnd)
          .navigationBarsPadding()
          .padding(end = 14.dp, bottom = 14.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
      ) {
        IconButton(
          onClick = { zoomScale = (zoomScale - 0.15f).coerceIn(0.65f, 2.2f) },
          modifier = Modifier.size(36.dp).testTag("excel_zoom_out"),
        ) {
          Icon(
            imageVector = Icons.Filled.Remove,
            contentDescription = "Zoom out",
            tint = textColor,
            modifier = Modifier.size(18.dp),
          )
        }
        Text(
          text = "${(zoomScale * 100).roundToInt()}%",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
          modifier =
            Modifier
              .clickable { zoomScale = 1.0f }
              .padding(horizontal = 6.dp, vertical = 6.dp),
        )
        IconButton(
          onClick = { zoomScale = (zoomScale + 0.15f).coerceIn(0.65f, 2.2f) },
          modifier = Modifier.size(36.dp).testTag("excel_zoom_in"),
        ) {
          Icon(
            imageVector = Icons.Filled.Add,
            contentDescription = "Zoom in",
            tint = textColor,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }

  val activeEdit = editingTarget
  if (activeEdit != null) {
    val (rowNum, colIdx, coordLabel) = activeEdit
    val inputIsRtl = OfficeXmlUtils.containsRtlText(editingInputText)
    AlertDialog(
      onDismissRequest = { editingTarget = null },
      title = { Text("Edit Cell $coordLabel") },
      text = {
        OutlinedTextField(
          value = editingInputText,
          onValueChange = { editingInputText = it },
          label = { Text("Cell value") },
          textStyle =
            MaterialTheme.typography.bodyLarge.copy(
              textDirection = if (inputIsRtl) TextDirection.Rtl else TextDirection.Content,
            ),
          maxLines = 5,
          modifier = Modifier.fillMaxWidth().testTag("excel_cell_editor_input"),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onEditCell(safeSheetIdx, rowNum, colIdx, editingInputText)
            selectedCellValue = editingInputText
            editingTarget = null
          },
          modifier = Modifier.testTag("excel_cell_save_button"),
        ) {
          Text("Apply")
        }
      },
      dismissButton = {
        TextButton(onClick = { editingTarget = null }) {
          Text("Cancel")
        }
      },
    )
  }
}

@Composable
private fun SpreadsheetGrid(
  sheet: ExcelSheet,
  sheetIndex: Int,
  query: String,
  zoomScale: Float,
  onZoomChange: (Float) -> Unit,
  nightMode: Boolean,
  editedCells: Map<Triple<Int, Int, Int>, String>,
  selectedCoord: String?,
  onCellTap: (coord: String, rowNum: Int, colIdx: Int, display: String, rawForEdit: String) -> Unit,
  surfaceColor: Color,
  altSurfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
) {
  val horizontalScroll = rememberScrollState()
  val rowNumWidth = (46f * zoomScale).dp
  val headerHeight = (34f * zoomScale).dp
  val minRowHeight = (40f * zoomScale).dp
  val gridDirection = if (sheet.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

  val displayedRows =
    remember(sheet.rows, query, editedCells, sheetIndex) {
      if (query.isBlank()) sheet.rows
      else {
        val q = query.lowercase()
        sheet.rows.filter { row ->
          row.cells.withIndex().any { (colIdx, cell) ->
            val effective = editedCells[Triple(sheetIndex, row.rowNumber, colIdx)] ?: cell.value
            effective.lowercase().contains(q) || cell.rawValue.lowercase().contains(q)
          }
        }
      }
    }

  CompositionLocalProvider(LocalLayoutDirection provides gridDirection) {
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .pointerInput(zoomScale) {
            awaitEachGesture {
              awaitFirstDown(requireUnconsumed = false)
              var currentScale = zoomScale
              do {
                val event = awaitPointerEvent()
                val pointerCount = event.changes.count { it.pressed }
                if (pointerCount >= 2) {
                  val zoomChange = event.calculateZoom()
                  if (abs(zoomChange - 1f) > 0.005f || event.calculateCentroidSize() > 0f) {
                    currentScale = (currentScale * zoomChange).coerceIn(0.65f, 2.2f)
                    onZoomChange(currentScale)
                    event.changes.forEach { it.consume() }
                  }
                }
              } while (event.changes.any { it.pressed })
            }
          },
    ) {
      // Sticky column header row (# pinned, A, B, C... synced with horizontal scroll)
      Row(
        modifier = Modifier.fillMaxWidth().background(altSurfaceColor),
      ) {
        Box(
          modifier =
            Modifier
              .width(rowNumWidth)
              .height(headerHeight)
              .background(altSurfaceColor)
              .border(0.5.dp, borderColor),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = "#",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = (10f * zoomScale).sp),
            color = mutedColor,
          )
        }
        Row(
          modifier = Modifier.weight(1f).horizontalScroll(horizontalScroll),
        ) {
          sheet.columnHeaders.forEachIndexed { colIdx, colName ->
            val w = (sheet.columnWidthsDp.getOrElse(colIdx) { 110 } * zoomScale).dp
            Box(
              modifier =
                Modifier
                  .width(w)
                  .height(headerHeight)
                  .border(0.5.dp, borderColor),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = colName,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = (11f * zoomScale).sp),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }

      LazyColumn(
        contentPadding = PaddingValues(bottom = 80.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        itemsIndexed(displayedRows, key = { _, row -> row.rowNumber }) { visualIdx, row ->
          val rowBg =
            if (visualIdx % 2 == 1) altSurfaceColor.copy(alpha = 0.35f) else surfaceColor

          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max)
                .background(rowBg),
          ) {
            Box(
              modifier =
                Modifier
                  .width(rowNumWidth)
                  .fillMaxHeight()
                  .heightIn(min = minRowHeight)
                  .background(altSurfaceColor)
                  .border(0.5.dp, borderColor),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = row.rowNumber.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = (10f * zoomScale).sp),
                color = mutedColor,
              )
            }

            Row(
              modifier = Modifier.weight(1f).fillMaxHeight().horizontalScroll(horizontalScroll),
            ) {
              var colIdx = 0
              while (colIdx < row.cells.size) {
                val cell = row.cells[colIdx]
                if (cell.isMergedShadow) {
                  colIdx++
                  continue
                }
                val span = cell.colSpan.coerceIn(1, row.cells.size - colIdx)
                val baseWidthDp =
                  (colIdx until (colIdx + span)).sumOf { sheet.columnWidthsDp.getOrElse(it) { 110 } }
                val scaledWidthDp = baseWidthDp * zoomScale
                val colName = sheet.columnHeaders.getOrElse(colIdx) { "" }
                val coord = "$colName${row.rowNumber}"
                val isSelected = selectedCoord == coord
                val editedVal = editedCells[Triple(sheetIndex, row.rowNumber, colIdx)]

                ExcelCellBox(
                  cell = cell,
                  overrideValue = editedVal,
                  widthDp = scaledWidthDp,
                  minRowHeightDp = 40f * zoomScale,
                  zoomScale = zoomScale,
                  isSelected = isSelected,
                  isEdited = editedVal != null,
                  isSheetRtl = sheet.isRtl,
                  nightMode = nightMode,
                  borderColor = borderColor,
                  textColor = textColor,
                  surfaceColor = surfaceColor,
                  onClick = {
                    val effective = editedVal ?: cell.value
                    val fullInspect =
                      if (editedVal == null && cell.rawValue.isNotBlank() && cell.rawValue != cell.value) {
                        "${cell.value}  (${cell.rawValue})"
                      } else {
                        effective
                      }
                    val rawForEdit = editedVal ?: cell.rawValue.ifBlank { cell.value }
                    onCellTap(coord, row.rowNumber, colIdx, fullInspect, rawForEdit)
                  },
                )
                colIdx += span
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ExcelCellBox(
  cell: ExcelCell,
  overrideValue: String?,
  widthDp: Float,
  minRowHeightDp: Float,
  zoomScale: Float,
  isSelected: Boolean,
  isEdited: Boolean,
  isSheetRtl: Boolean,
  nightMode: Boolean,
  borderColor: Color,
  textColor: Color,
  surfaceColor: Color,
  onClick: () -> Unit,
) {
  val shownText = overrideValue ?: cell.value
  val cellFill =
    remember(cell.bgColorArgb, nightMode, surfaceColor) {
      val argb = cell.bgColorArgb ?: return@remember Color.Transparent
      val raw = Color(argb)
      if (nightMode) {
        raw.copy(alpha = 0.24f).compositeOver(surfaceColor)
      } else {
        raw
      }
    }

  val hasRtl = remember(shownText) { OfficeXmlUtils.containsRtlText(shownText) }
  val isNumeric =
    if (overrideValue != null) overrideValue.trim().toDoubleOrNull() != null else cell.isNumeric

  val boxAlignment =
    when {
      cell.colSpan > 1 && cell.align == DocTextAlign.START -> Alignment.Center
      cell.align == DocTextAlign.CENTER -> Alignment.Center
      cell.align == DocTextAlign.END -> Alignment.CenterEnd
      isNumeric -> Alignment.CenterEnd
      isSheetRtl || hasRtl -> Alignment.CenterStart
      else -> Alignment.CenterStart
    }
  val composeTextAlign =
    when {
      cell.colSpan > 1 && cell.align == DocTextAlign.START -> TextAlign.Center
      cell.align == DocTextAlign.CENTER -> TextAlign.Center
      cell.align == DocTextAlign.END -> TextAlign.Right
      isNumeric -> TextAlign.End
      hasRtl -> TextAlign.Right
      else -> TextAlign.Start
    }

  val bgModifier =
    when {
      isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
      isEdited -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
      cellFill != Color.Transparent -> cellFill
      else -> Color.Transparent
    }

  val customTextColor =
    if (cell.textColorArgb != null && !isEdited) {
      val parsed = Color(cell.textColorArgb)
      val bg = if (cellFill != Color.Transparent) cellFill else surfaceColor
      val isBgDark = isColorDark(bg)
      val lum = parsed.luminanceCompat()
      if ((!isBgDark && lum > 0.65f) || (isBgDark && lum < 0.25f)) textColor else parsed
    } else {
      textColor
    }

  Box(
    modifier =
      Modifier
        .width(widthDp.dp)
        .fillMaxHeight()
        .heightIn(min = minRowHeightDp.dp)
        .background(bgModifier)
        .border(
          width = if (isSelected) 1.5.dp else 0.5.dp,
          color = if (isSelected) MaterialTheme.colorScheme.primary else borderColor,
        )
        .clickable(onClick = onClick)
        .padding(horizontal = (8f * zoomScale).dp, vertical = (6f * zoomScale).dp),
    contentAlignment = boxAlignment,
  ) {
    Text(
      text = shownText,
      style =
        MaterialTheme.typography.bodyMedium.copy(
          fontSize = (13f * zoomScale).sp,
          lineHeight = (18f * zoomScale).sp,
          textDirection = if (hasRtl) TextDirection.Rtl else TextDirection.Content,
        ),
      fontFamily =
        if (isNumeric && !hasRtl) JetBrainsMonoFamily
        else MaterialTheme.typography.bodyMedium.fontFamily,
      fontWeight = if (cell.isBold || cell.colSpan > 1 || isEdited) FontWeight.SemiBold else FontWeight.Normal,
      color = customTextColor,
      textAlign = composeTextAlign,
      maxLines = 5,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
