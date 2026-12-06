package com.example

import com.example.engine.PdfTextExtractor
import com.example.model.DocCategory
import com.example.model.DocTypeResolver
import com.example.updater.GitHubUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocSwiftUnitTest {

  @Test
  fun semVerComparison_detectsNewerRelease() {
    assertTrue(GitHubUpdateManager.compareSemVer("v1.0.1", "1.0.0") > 0)
    assertTrue(GitHubUpdateManager.compareSemVer("v2.0.0", "1.9.9") > 0)
    assertEquals(0, GitHubUpdateManager.compareSemVer("v1.0.0", "1.0.0"))
    assertTrue(GitHubUpdateManager.compareSemVer("v1.0.0", "1.1.0") < 0)
  }

  @Test
  fun docTypeResolver_categorizesFormatsAccurately() {
    assertEquals(DocCategory.PDF, DocTypeResolver.categoryFor("pdf", "application/pdf"))
    assertEquals(
      DocCategory.WORD,
      DocTypeResolver.categoryFor(
        "docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      ),
    )
    assertEquals(
      DocCategory.EXCEL,
      DocTypeResolver.categoryFor(
        "xlsx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      ),
    )
    assertEquals(
      DocCategory.PPT,
      DocTypeResolver.categoryFor(
        "pptx",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
      ),
    )
    assertEquals(DocCategory.TEXT, DocTypeResolver.categoryFor("txt", "text/plain"))
  }

  @Test
  fun pdfTextExtractor_extractsLiteralAndArrayStreams() {
    val fakePdf =
      """
      1 0 obj
      << /Length 44 >>
      stream
      BT /F1 12 Tf 72 712 Td (Quarterly Report) Tj [(2026) -50 ( Summary)] TJ ET
      endstream
      endobj
      """
        .trimIndent()
        .toByteArray(Charsets.ISO_8859_1)

    val pages = PdfTextExtractor.extractPages(fakePdf, 1)
    assertEquals(1, pages.size)
    assertTrue(pages[0].contains("Quarterly Report"))
    assertTrue(pages[0].contains("2026 Summary"))
  }

  @Test
  fun xlsxFormatting_cleansFloatNoiseAndAppliesNumFmt() {
    assertEquals(
      "429.14",
      com.example.engine.XlsxParser.formatNumericOrDateCell(
        raw = "429.13720000000003",
        formatCode = "#,##0.00",
        isDate = false,
      ),
    )
    assertEquals(
      "429.1372",
      com.example.engine.XlsxParser.formatNumericOrDateCell(
        raw = "429.13720000000003",
        formatCode = "",
        isDate = false,
      ),
    )
    assertEquals(
      "25.0%",
      com.example.engine.XlsxParser.formatNumericOrDateCell(
        raw = "0.25",
        formatCode = "0.0%",
        isDate = false,
      ),
    )
    assertEquals(
      "2023-01-24",
      com.example.engine.XlsxParser.formatNumericOrDateCell(
        raw = "44950",
        formatCode = "yyyy-mm-dd",
        isDate = true,
      ),
    )
  }

  @Test
  fun pptxBullets_preventsDoubleMarkersAndRespectsBuNone() {
    // Text already starting with '=' must not receive an extra bullet
    assertEquals(
      null,
      com.example.engine.PptxParser.parseBulletResolutionForTest(
        hasBuNone = false,
        buChar = "•",
        hasAutoNum = false,
        level = 0,
        rawText = "= سمة من صفات الإنسان",
      ),
    )
    // Explicit buNone suppresses bullets
    assertEquals(
      null,
      com.example.engine.PptxParser.parseBulletResolutionForTest(
        hasBuNone = true,
        buChar = null,
        hasAutoNum = false,
        level = 1,
        rawText = "Plain paragraph",
      ),
    )
    // Explicit buChar without leading marker adds bullet
    assertEquals(
      "•",
      com.example.engine.PptxParser.parseBulletResolutionForTest(
        hasBuNone = false,
        buChar = "\uF076",
        hasAutoNum = false,
        level = 0,
        rawText = "أهمية الاتصال",
      ),
    )
  }

  @Test
  fun rtlDetection_identifiesArabicAndLatinAccurately() {
    assertTrue(com.example.engine.OfficeXmlUtils.containsRtlText("كشف أصناف السجاد التركى"))
    assertTrue(!com.example.engine.OfficeXmlUtils.containsRtlText("Quarterly Report 2026"))
  }

  @Test
  fun wordPagination_splitsAtExplicitPageBreaks() {
    val blocks =
      listOf(
        com.example.engine.WordBlock.Heading(level = 1, text = "Page 1 Title"),
        com.example.engine.WordBlock.Paragraph(
          runs = listOf(com.example.engine.StyledRun("First section body")),
        ),
        com.example.engine.WordBlock.PageBreak,
        com.example.engine.WordBlock.Heading(level = 1, text = "Page 2 Title"),
      )
    val pages = com.example.ui.screens.paginateWordBlocks(blocks)
    assertEquals(2, pages.size)
    assertEquals(2, pages[0].size)
    assertEquals(1, pages[1].size)
  }

  @Test
  fun officeEditSaver_patchesDocxParagraphsTablesAndAppendedText() {
    val sampleDocXml =
      """
      <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
      <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
        <w:body>
          <w:p><w:r><w:t>Original Heading</w:t></w:r></w:p>
          <w:tbl>
            <w:tr>
              <w:tc><w:p><w:r><w:t>1.</w:t></w:r></w:p></w:tc>
              <w:tc><w:p><w:r><w:t>Old Question</w:t></w:r></w:p></w:tc>
            </w:tr>
          </w:tbl>
          <w:sectPr/>
        </w:body>
      </w:document>
      """
        .trimIndent()
        .toByteArray(Charsets.UTF_8)

    val patched =
      com.example.engine.OfficeEditSaver.patchDocxDocumentXml(
        docBytes = sampleDocXml,
        blockEdits = mapOf("p:0" to "Updated Heading"),
        tableCellEdits = mapOf(Triple(0, 0, 1) to "Updated Question"),
        appendedParagraphs = listOf("ملاحظة جديدة"),
      )

    val resultText = patched.toString(Charsets.UTF_8)
    assertTrue(resultText.contains("Updated Heading"))
    assertTrue(resultText.contains("Updated Question"))
    assertTrue(resultText.contains("ملاحظة جديدة"))
    assertTrue(!resultText.contains("Original Heading"))
    assertTrue(!resultText.contains("Old Question"))
    assertTrue(resultText.indexOf("ملاحظة جديدة") < resultText.indexOf("sectPr"))
  }

  @Test
  fun officeEditSaver_patchesXlsxNumericAndArabicInlineCells() {
    val sampleSheetXml =
      """
      <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
      <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
        <sheetData>
          <row r="3">
            <c r="A3"><v>1</v></c>
            <c r="B3" t="s"><v>0</v></c>
          </row>
        </sheetData>
      </worksheet>
      """
        .trimIndent()
        .toByteArray(Charsets.UTF_8)

    val patched =
      com.example.engine.OfficeEditSaver.patchXlsxWorksheetXml(
        sheetBytes = sampleSheetXml,
        cellEdits = mapOf((3 to 0) to "42", (3 to 1) to "صنف محدث"),
      )

    val resultText = patched.toString(Charsets.UTF_8)
    assertTrue(resultText.contains("<v>42</v>"))
    assertTrue(resultText.contains("inlineStr"))
    assertTrue(resultText.contains("صنف محدث"))
  }
}
