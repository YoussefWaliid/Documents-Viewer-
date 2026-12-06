package com.example.engine

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

class ReadOnlyDocumentUriException(message: String, cause: Throwable? = null) :
  Exception(message, cause)

/**
 * Lightweight, lossless OOXML editor that patches modified paragraphs/table cells in DOCX
 * and modified sheet cells in XLSX while preserving all styles, themes, media, and formulas.
 */
object OfficeEditSaver {

  suspend fun saveDocx(
    context: Context,
    sourceUri: Uri,
    targetUri: Uri,
    blockEdits: Map<String, String>,
    tableCellEdits: Map<Triple<Int, Int, Int>, String>,
    appendedParagraphs: List<String>,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val entries = readAllZipEntries(context, sourceUri)
        val docBytes =
          entries["word/document.xml"]
            ?: throw IllegalStateException("Missing word/document.xml")
        val updatedDoc =
          patchDocxDocumentXml(
            docBytes = docBytes,
            blockEdits = blockEdits,
            tableCellEdits = tableCellEdits,
            appendedParagraphs = appendedParagraphs,
          )
        entries["word/document.xml"] = updatedDoc
        writeZipEntries(context, targetUri, entries)
      }
    }

  suspend fun saveXlsx(
    context: Context,
    sourceUri: Uri,
    targetUri: Uri,
    sheetZipPaths: List<String>,
    cellEdits: Map<Triple<Int, Int, Int>, String>,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        val entries = readAllZipEntries(context, sourceUri)
        val editsBySheet = cellEdits.entries.groupBy { it.key.first }
        editsBySheet.forEach { (sheetIdx, sheetEntries) ->
          val path = sheetZipPaths.getOrNull(sheetIdx) ?: return@forEach
          val sheetBytes = entries[path] ?: return@forEach
          val perSheetMap = sheetEntries.associate { (k, v) -> (k.second to k.third) to v }
          entries[path] = patchXlsxWorksheetXml(sheetBytes, perSheetMap)
        }
        writeZipEntries(context, targetUri, entries)
      }
    }

  private fun readAllZipEntries(context: Context, uri: Uri): LinkedHashMap<String, ByteArray> {
    val map = linkedMapOf<String, ByteArray>()
    context.contentResolver.openInputStream(uri)?.use { stream ->
      ZipInputStream(stream).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
          if (!entry.isDirectory) {
            map[entry.name] = zip.readBytes()
          }
          zip.closeEntry()
          entry = zip.nextEntry
        }
      }
    } ?: throw IllegalStateException("Unable to read original document.")
    return map
  }

  private fun writeZipEntries(
    context: Context,
    targetUri: Uri,
    entries: Map<String, ByteArray>,
  ) {
    val outStream =
      try {
        if (targetUri.scheme == "file" && !targetUri.path.isNullOrBlank()) {
          FileOutputStream(File(targetUri.path!!), false)
        } else {
          context.contentResolver.openOutputStream(targetUri, "wt")
            ?: context.contentResolver.openOutputStream(targetUri, "w")
            ?: throw ReadOnlyDocumentUriException("Document URI is read-only.")
        }
      } catch (e: SecurityException) {
        throw ReadOnlyDocumentUriException("Write permission denied on source URI.", e)
      } catch (e: UnsupportedOperationException) {
        throw ReadOnlyDocumentUriException("Provider does not allow overwriting.", e)
      } catch (e: IllegalArgumentException) {
        throw ReadOnlyDocumentUriException("Read-only content URI.", e)
      }

    try {
      outStream.use { raw ->
        ZipOutputStream(raw).use { zos ->
          entries.forEach { (name, bytes) ->
            zos.putNextEntry(ZipEntry(name))
            zos.write(bytes)
            zos.closeEntry()
          }
        }
      }
    } catch (e: SecurityException) {
      throw ReadOnlyDocumentUriException("Write permission denied.", e)
    }
  }

  internal fun patchDocxDocumentXml(
    docBytes: ByteArray,
    blockEdits: Map<String, String>,
    tableCellEdits: Map<Triple<Int, Int, Int>, String>,
    appendedParagraphs: List<String>,
  ): ByteArray {
    val dom = parseDom(docBytes)
    var paraCounter = 0
    var tableCounter = 0

    fun walk(element: Element, tableDepth: Int, paraDepth: Int) {
      val local = element.tagName.substringAfter(':')
      if (local in setOf("Fallback", "instrText", "delText", "del", "moveFrom")) {
        return
      }
      when {
        local == "tbl" && tableDepth == 0 -> {
          val tIdx = tableCounter++
          val hasTableEdits = tableCellEdits.keys.any { it.first == tIdx }
          if (hasTableEdits) {
            patchTableElement(dom, element, tIdx, tableCellEdits)
          }
          return
        }
        local == "p" && tableDepth == 0 && paraDepth == 0 -> {
          val editId = "p:${paraCounter++}"
          val updated = blockEdits[editId]
          if (updated != null) {
            replaceParagraphTextPreservingStyle(dom, element, updated)
          }
        }
      }

      val nextTableDepth = if (local == "tbl") tableDepth + 1 else tableDepth
      val nextParaDepth = if (local == "p" && tableDepth == 0) paraDepth + 1 else paraDepth

      val children = element.childNodes
      for (i in 0 until children.length) {
        val child = children.item(i)
        if (child is Element) {
          walk(child, nextTableDepth, nextParaDepth)
        }
      }
    }

    walk(dom.documentElement, tableDepth = 0, paraDepth = 0)

    if (appendedParagraphs.isNotEmpty()) {
      val body = findDirectChild(dom.documentElement, "body") ?: dom.documentElement
      val sectPr = findDirectChild(body, "sectPr")
      appendedParagraphs.forEach { text ->
        if (text.isNotBlank()) {
          val p = dom.createElement("w:p")
          if (OfficeXmlUtils.containsRtlText(text)) {
            val pPr = dom.createElement("w:pPr")
            pPr.appendChild(dom.createElement("w:bidi"))
            p.appendChild(pPr)
          }
          val r = dom.createElement("w:r")
          val t = dom.createElement("w:t")
          t.setAttribute("xml:space", "preserve")
          t.textContent = text
          r.appendChild(t)
          p.appendChild(r)
          if (sectPr != null) {
            body.insertBefore(p, sectPr)
          } else {
            body.appendChild(p)
          }
        }
      }
    }

    return serializeDom(dom)
  }

  private fun patchTableElement(
    dom: Document,
    tblElement: Element,
    tableIndex: Int,
    tableCellEdits: Map<Triple<Int, Int, Int>, String>,
  ) {
    val trElements = directChildrenByLocalName(tblElement, "tr")
    var nonBlankRowIdx = 0
    for (tr in trElements) {
      val tcs = directChildrenByLocalName(tr, "tc")
      val rowHasText = tcs.any { extractTextFromElement(it).isNotBlank() }
      if (!rowHasText) continue
      val currentRowIdx = nonBlankRowIdx++
      for ((colIdx, tc) in tcs.withIndex()) {
        val edited = tableCellEdits[Triple(tableIndex, currentRowIdx, colIdx)] ?: continue
        val firstP = findDirectChild(tc, "p")
        if (firstP != null) {
          // Remove extra paragraphs inside cell and place updated text into first <w:p>
          val extraPs = directChildrenByLocalName(tc, "p").drop(1)
          extraPs.forEach { tc.removeChild(it) }
          replaceParagraphTextPreservingStyle(dom, firstP, edited)
        } else {
          val p = dom.createElement("w:p")
          val r = dom.createElement("w:r")
          val t = dom.createElement("w:t")
          t.setAttribute("xml:space", "preserve")
          t.textContent = edited
          r.appendChild(t)
          p.appendChild(r)
          tc.appendChild(p)
        }
      }
    }
  }

  private fun replaceParagraphTextPreservingStyle(
    dom: Document,
    pElement: Element,
    newText: String,
  ) {
    var preservedPPr: Element? = null
    var preservedRPr: Element? = null
    val childrenToRemove = mutableListOf<Element>()

    val children = pElement.childNodes
    for (i in 0 until children.length) {
      val child = children.item(i)
      if (child is Element) {
        val local = child.tagName.substringAfter(':')
        if (local == "pPr" && preservedPPr == null) {
          preservedPPr = child
        } else {
          if (local == "r" && preservedRPr == null) {
            preservedRPr = findDirectChild(child, "rPr")?.cloneNode(true) as? Element
          }
          childrenToRemove.add(child)
        }
      }
    }
    childrenToRemove.forEach { pElement.removeChild(it) }

    val lines = newText.split('\n')
    val r = dom.createElement("w:r")
    if (preservedRPr != null) {
      r.appendChild(preservedRPr)
    }
    lines.forEachIndexed { idx, line ->
      if (idx > 0) {
        r.appendChild(dom.createElement("w:br"))
      }
      val t = dom.createElement("w:t")
      t.setAttribute("xml:space", "preserve")
      t.textContent = line
      r.appendChild(t)
    }
    pElement.appendChild(r)
  }

  internal fun patchXlsxWorksheetXml(
    sheetBytes: ByteArray,
    cellEdits: Map<Pair<Int, Int>, String>,
  ): ByteArray {
    if (cellEdits.isEmpty()) return sheetBytes
    val dom = parseDom(sheetBytes)
    val sheetData =
      findDirectChild(dom.documentElement, "sheetData")
        ?: dom.createElement("sheetData").also { dom.documentElement.appendChild(it) }

    val existingRows = mutableMapOf<Int, Element>()
    directChildrenByLocalName(sheetData, "row").forEach { rowEl ->
      val rNum = rowEl.getAttribute("r").toIntOrNull()
      if (rNum != null) existingRows[rNum] = rowEl
    }

    cellEdits.forEach { (coordPair, newValue) ->
      val (rowNum, colIdx) = coordPair
      if (rowNum <= 0 || colIdx < 0) return@forEach
      val rowEl =
        existingRows[rowNum]
          ?: dom.createElement("row").apply {
            setAttribute("r", rowNum.toString())
            insertRowSorted(sheetData, this, rowNum)
            existingRows[rowNum] = this
          }

      val coordRef = "${indexToColumnName(colIdx)}$rowNum"
      val existingCell =
        directChildrenByLocalName(rowEl, "c").firstOrNull {
          it.getAttribute("r").equals(coordRef, ignoreCase = true)
        }
      val cellEl =
        existingCell
          ?: dom.createElement("c").apply {
            setAttribute("r", coordRef)
            insertCellSorted(rowEl, this, colIdx)
          }

      // Clear previous <v>, <is>, <f>
      val toRemove = mutableListOf<Element>()
      val cChildren = cellEl.childNodes
      for (i in 0 until cChildren.length) {
        val child = cChildren.item(i)
        if (child is Element && child.tagName.substringAfter(':') in setOf("v", "is", "f")) {
          toRemove.add(child)
        }
      }
      toRemove.forEach { cellEl.removeChild(it) }

      val trimmed = newValue.trim()
      val numericVal = trimmed.toDoubleOrNull()
      val treatAsNumeric =
        numericVal != null &&
          numericVal.isFinite() &&
          !(trimmed.startsWith("0") && trimmed.length > 1 && trimmed[1].isDigit()) &&
          !trimmed.startsWith("+")

      if (trimmed.isEmpty()) {
        cellEl.removeAttribute("t")
      } else if (treatAsNumeric) {
        cellEl.removeAttribute("t")
        val vEl = dom.createElement("v")
        vEl.textContent = trimmed
        cellEl.appendChild(vEl)
      } else {
        cellEl.setAttribute("t", "inlineStr")
        val isEl = dom.createElement("is")
        val tEl = dom.createElement("t")
        tEl.setAttribute("xml:space", "preserve")
        tEl.textContent = newValue
        isEl.appendChild(tEl)
        cellEl.appendChild(isEl)
      }
    }

    return serializeDom(dom)
  }

  private fun insertRowSorted(sheetData: Element, newRow: Element, targetRowNum: Int) {
    val rows = directChildrenByLocalName(sheetData, "row")
    val before = rows.firstOrNull { (it.getAttribute("r").toIntOrNull() ?: Int.MAX_VALUE) > targetRowNum }
    if (before != null) sheetData.insertBefore(newRow, before) else sheetData.appendChild(newRow)
  }

  private fun insertCellSorted(rowEl: Element, newCell: Element, targetColIdx: Int) {
    val cells = directChildrenByLocalName(rowEl, "c")
    val before =
      cells.firstOrNull {
        val cRef = it.getAttribute("r")
        val cCol = columnRefToIndex(cRef)
        cCol > targetColIdx
      }
    if (before != null) rowEl.insertBefore(newCell, before) else rowEl.appendChild(newCell)
  }

  private fun parseDom(bytes: ByteArray): Document {
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
    return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
  }

  private fun serializeDom(doc: Document): ByteArray {
    val transformer =
      TransformerFactory.newInstance().newTransformer().apply {
        setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        setOutputProperty(OutputKeys.INDENT, "no")
      }
    val out = ByteArrayOutputStream()
    transformer.transform(DOMSource(doc), StreamResult(out))
    return out.toByteArray()
  }

  private fun findDirectChild(parent: Element, localName: String): Element? {
    val children = parent.childNodes
    for (i in 0 until children.length) {
      val item = children.item(i)
      if (item is Element && item.tagName.substringAfter(':') == localName) return item
    }
    return null
  }

  private fun directChildrenByLocalName(parent: Element, localName: String): List<Element> {
    val list = mutableListOf<Element>()
    val children = parent.childNodes
    for (i in 0 until children.length) {
      val item = children.item(i)
      if (item is Element && item.tagName.substringAfter(':') == localName) list.add(item)
    }
    return list
  }

  private fun extractTextFromElement(el: Element): String {
    val sb = StringBuilder()
    fun walk(node: Element) {
      if (node.tagName.substringAfter(':') == "t") {
        sb.append(node.textContent.orEmpty())
      }
      val children = node.childNodes
      for (i in 0 until children.length) {
        val child = children.item(i)
        if (child is Element) walk(child)
      }
    }
    walk(el)
    return sb.toString()
  }

  private fun columnRefToIndex(ref: String): Int {
    var col = 0
    for (ch in ref) {
      if (ch in 'A'..'Z') col = col * 26 + (ch - 'A' + 1)
      else if (ch in 'a'..'z') col = col * 26 + (ch - 'a' + 1)
      else break
    }
    return if (col > 0) col - 1 else Int.MAX_VALUE
  }

  private fun indexToColumnName(index: Int): String {
    var n = index
    val sb = StringBuilder()
    while (n >= 0) {
      sb.insert(0, ('A' + (n % 26)))
      n = n / 26 - 1
    }
    return sb.toString()
  }
}
