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
}
