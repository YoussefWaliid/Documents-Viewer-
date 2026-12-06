package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.engine.ExcelCell
import com.example.engine.ExcelSheet
import com.example.engine.OfficeContent
import com.example.engine.OfficeXmlUtils
import com.example.engine.TextAlign as DocTextAlign
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
internal fun ExcelReaderView(
  workbook: OfficeContent.ExcelWorkbook,
  query: String,
  nightMode: Boolean,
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

  var selectedSheetIndex by remember { mutableIntStateOf(0) }
  val activeSheet = workbook.sheets[selectedSheetIndex.coerceIn(0, workbook.sheets.lastIndex)]
  var selectedCellCoord by remember(selectedSheetIndex) { mutableStateOf<String?>(null) }
  var selectedCellValue by remember(selectedSheetIndex) { mutableStateOf<String?>(null) }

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

    // Cell Inspector / Formula Bar
    Surface(
      color = altSurfaceColor,
      border = BorderStroke(0.5.dp, borderColor),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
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
        val inspectText = selectedCellValue
        val inspectIsRtl = inspectText != null && OfficeXmlUtils.containsRtlText(inspectText)
        Text(
          text = inspectText ?: "Tap any cell to inspect full text",
          style =
            MaterialTheme.typography.bodyMedium.copy(
              textDirection = if (inspectIsRtl) TextDirection.Rtl else TextDirection.Content,
            ),
          color = if (inspectText != null) textColor else mutedColor,
          maxLines = 4,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
      }
    }

    SpreadsheetGrid(
      sheet = activeSheet,
      query = query,
      nightMode = nightMode,
      selectedCoord = selectedCellCoord,
      onCellTap = { coord, display ->
        selectedCellCoord = coord
        selectedCellValue = display
      },
      surfaceColor = surfaceColor,
      altSurfaceColor = altSurfaceColor,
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
  nightMode: Boolean,
  selectedCoord: String?,
  onCellTap: (String, String) -> Unit,
  surfaceColor: Color,
  altSurfaceColor: Color,
  textColor: Color,
  mutedColor: Color,
  borderColor: Color,
) {
  val horizontalScroll = rememberScrollState()
  val rowNumWidth = 46.dp
  val gridDirection = if (sheet.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

  val displayedRows =
    remember(sheet.rows, query) {
      if (query.isBlank()) sheet.rows
      else {
        val q = query.lowercase()
        sheet.rows.filter { row ->
          row.cells.any { it.value.lowercase().contains(q) || it.rawValue.lowercase().contains(q) }
        }
      }
    }

  CompositionLocalProvider(LocalLayoutDirection provides gridDirection) {
    Column(modifier = Modifier.fillMaxSize()) {
      // Sticky column header row (# pinned, A, B, C... synced with horizontal scroll)
      Row(
        modifier = Modifier.fillMaxWidth().background(altSurfaceColor),
      ) {
        Box(
          modifier =
            Modifier
              .width(rowNumWidth)
              .height(34.dp)
              .background(altSurfaceColor)
              .border(0.5.dp, borderColor),
          contentAlignment = Alignment.Center,
        ) {
          Text("#", style = MaterialTheme.typography.labelSmall, color = mutedColor)
        }
        Row(
          modifier = Modifier.weight(1f).horizontalScroll(horizontalScroll),
        ) {
          sheet.columnHeaders.forEachIndexed { colIdx, colName ->
            val w = sheet.columnWidthsDp.getOrElse(colIdx) { 110 }.dp
            Box(
              modifier =
                Modifier
                  .width(w)
                  .height(34.dp)
                  .border(0.5.dp, borderColor),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = colName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }

      LazyColumn(modifier = Modifier.fillMaxSize()) {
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
            // Pinned row number cell (always matches row height)
            Box(
              modifier =
                Modifier
                  .width(rowNumWidth)
                  .fillMaxHeight()
                  .heightIn(min = 40.dp)
                  .background(altSurfaceColor)
                  .border(0.5.dp, borderColor),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = row.rowNumber.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = mutedColor,
              )
            }

            // Horizontally scrollable data cells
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
                val cellWidthDp =
                  (colIdx until (colIdx + span)).sumOf { sheet.columnWidthsDp.getOrElse(it) { 110 } }
                val colName = sheet.columnHeaders.getOrElse(colIdx) { "" }
                val coord = "$colName${row.rowNumber}"
                val isSelected = selectedCoord == coord

                ExcelCellBox(
                  cell = cell,
                  widthDp = cellWidthDp,
                  isSelected = isSelected,
                  isSheetRtl = sheet.isRtl,
                  nightMode = nightMode,
                  borderColor = borderColor,
                  textColor = textColor,
                  surfaceColor = surfaceColor,
                  onClick = {
                    val fullInspect =
                      if (cell.rawValue.isNotBlank() && cell.rawValue != cell.value) {
                        "${cell.value}  (${cell.rawValue})"
                      } else {
                        cell.value
                      }
                    onCellTap(coord, fullInspect)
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
  widthDp: Int,
  isSelected: Boolean,
  isSheetRtl: Boolean,
  nightMode: Boolean,
  borderColor: Color,
  textColor: Color,
  surfaceColor: Color,
  onClick: () -> Unit,
) {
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

  val hasRtl = remember(cell.value) { OfficeXmlUtils.containsRtlText(cell.value) }
  val boxAlignment =
    when {
      cell.colSpan > 1 && cell.align == DocTextAlign.START -> Alignment.Center
      cell.align == DocTextAlign.CENTER -> Alignment.Center
      cell.align == DocTextAlign.END -> Alignment.CenterEnd
      cell.isNumeric -> Alignment.CenterEnd
      isSheetRtl || hasRtl -> Alignment.CenterStart
      else -> Alignment.CenterStart
    }
  val composeTextAlign =
    when {
      cell.colSpan > 1 && cell.align == DocTextAlign.START -> TextAlign.Center
      cell.align == DocTextAlign.CENTER -> TextAlign.Center
      cell.align == DocTextAlign.END -> TextAlign.Right
      cell.isNumeric -> TextAlign.End
      hasRtl -> TextAlign.Right
      else -> TextAlign.Start
    }

  val bgModifier =
    when {
      isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
      cellFill != Color.Transparent -> cellFill
      else -> Color.Transparent
    }

  val customTextColor =
    if (!nightMode && cell.textColorArgb != null) Color(cell.textColorArgb) else textColor

  Box(
    modifier =
      Modifier
        .width(widthDp.dp)
        .fillMaxHeight()
        .heightIn(min = 40.dp)
        .background(bgModifier)
        .border(
          width = if (isSelected) 1.5.dp else 0.5.dp,
          color = if (isSelected) MaterialTheme.colorScheme.primary else borderColor,
        )
        .clickable(onClick = onClick)
        .padding(horizontal = 8.dp, vertical = 6.dp),
    contentAlignment = boxAlignment,
  ) {
    Text(
      text = cell.value,
      style =
        MaterialTheme.typography.bodyMedium.copy(
          textDirection = if (hasRtl) TextDirection.Rtl else TextDirection.Content,
        ),
      fontFamily = if (cell.isNumeric && !hasRtl) JetBrainsMonoFamily else MaterialTheme.typography.bodyMedium.fontFamily,
      fontWeight = if (cell.isBold || cell.colSpan > 1) FontWeight.SemiBold else FontWeight.Normal,
      color = customTextColor,
      textAlign = composeTextAlign,
      maxLines = 5,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
