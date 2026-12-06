package com.example.model

import java.util.Locale

enum class DocCategory(val label: String) {
  ALL("All"),
  PDF("PDF"),
  WORD("Word"),
  EXCEL("Excel"),
  PPT("PPT"),
  TEXT("Text"),
}

data class DocumentItem(
  val id: String,
  val uriString: String,
  val name: String,
  val extension: String,
  val sizeBytes: Long,
  val lastModifiedMillis: Long,
  val category: DocCategory,
  val mimeType: String,
  val sourceLabel: String = "Device",
  val lastOpenedMillis: Long = 0L,
) {
  val formattedSize: String
    get() = formatBytes(sizeBytes)
}

data class DocumentDetails(
  val name: String,
  val extension: String,
  val mimeType: String,
  val sizeFormatted: String,
  val lastModifiedMillis: Long,
  val uriString: String,
  val sourceLabel: String,
)

object DocTypeResolver {
  val supportedExtensions =
    setOf("pdf", "docx", "doc", "xlsx", "xls", "pptx", "ppt", "txt", "md", "csv", "log")

  val openDocumentMimeTypes =
    arrayOf(
      "application/pdf",
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      "application/msword",
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      "application/vnd.ms-excel",
      "application/vnd.openxmlformats-officedocument.presentationml.presentation",
      "application/vnd.ms-powerpoint",
      "text/plain",
      "text/csv",
      "text/markdown",
    )

  fun categoryFor(extension: String, mimeType: String): DocCategory {
    val ext = extension.lowercase(Locale.ROOT)
    val mime = mimeType.lowercase(Locale.ROOT)
    return when {
      ext == "pdf" || mime == "application/pdf" -> DocCategory.PDF
      ext == "docx" || ext == "doc" || mime.contains("word") -> DocCategory.WORD
      ext == "xlsx" || ext == "xls" || mime.contains("sheet") || mime.contains("excel") ->
        DocCategory.EXCEL
      ext == "pptx" || ext == "ppt" || mime.contains("presentation") || mime.contains("powerpoint") ->
        DocCategory.PPT
      ext in setOf("txt", "md", "csv", "log") || mime.startsWith("text/") -> DocCategory.TEXT
      else -> DocCategory.TEXT
    }
  }

  fun extensionFromNameOrMime(name: String, mimeType: String): String {
    val dotIdx = name.lastIndexOf('.')
    if (dotIdx in 1 until name.length - 1) {
      return name.substring(dotIdx + 1).lowercase(Locale.ROOT)
    }
    return when {
      mimeType == "application/pdf" -> "pdf"
      mimeType.contains("wordprocessingml") -> "docx"
      mimeType == "application/msword" -> "doc"
      mimeType.contains("spreadsheetml") -> "xlsx"
      mimeType.contains("ms-excel") -> "xls"
      mimeType.contains("presentationml") -> "pptx"
      mimeType.contains("ms-powerpoint") -> "ppt"
      mimeType == "text/csv" -> "csv"
      mimeType == "text/markdown" -> "md"
      else -> "txt"
    }
  }

  fun isSupported(name: String, mimeType: String): Boolean {
    val ext = extensionFromNameOrMime(name, mimeType)
    return ext in supportedExtensions || mimeType in openDocumentMimeTypes
  }
}

fun formatBytes(bytes: Long): String {
  if (bytes <= 0L) return "0 B"
  val units = arrayOf("B", "KB", "MB", "GB")
  var value = bytes.toDouble()
  var idx = 0
  while (value >= 1024.0 && idx < units.lastIndex) {
    value /= 1024.0
    idx++
  }
  return if (idx == 0) "${bytes} B" else String.format(Locale.US, "%.1f %s", value, units[idx])
}
