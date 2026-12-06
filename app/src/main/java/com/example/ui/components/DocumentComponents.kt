package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.model.DocCategory
import com.example.model.DocumentDetails
import com.example.model.DocumentItem
import com.example.model.formatBytes
import com.example.ui.UpdateDialogState
import com.example.ui.theme.ExcelEmerald
import com.example.ui.theme.ExcelEmeraldBg
import com.example.ui.theme.PdfCrimson
import com.example.ui.theme.PdfCrimsonBg
import com.example.ui.theme.PptAmber
import com.example.ui.theme.PptAmberBg
import com.example.ui.theme.TextSlate
import com.example.ui.theme.TextSlateBg
import com.example.ui.theme.WordCobalt
import com.example.ui.theme.WordCobaltBg
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FileTypeBadge(
  extension: String,
  category: DocCategory,
  modifier: Modifier = Modifier,
) {
  val (bgColor, fgColor, label) =
    when (category) {
      DocCategory.PDF -> Triple(PdfCrimsonBg, PdfCrimson, "PDF")
      DocCategory.WORD -> Triple(WordCobaltBg, WordCobalt, extension.uppercase().take(4))
      DocCategory.EXCEL -> Triple(ExcelEmeraldBg, ExcelEmerald, extension.uppercase().take(4))
      DocCategory.PPT -> Triple(PptAmberBg, PptAmber, extension.uppercase().take(4))
      else -> Triple(TextSlateBg, TextSlate, extension.uppercase().take(4).ifBlank { "TXT" })
    }

  Box(
    modifier =
      modifier
        .size(width = 48.dp, height = 48.dp)
        .clip(RoundedCornerShape(12.dp))
        .background(bgColor),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = fgColor,
      fontWeight = FontWeight.Bold,
      maxLines = 1,
    )
  }
}

@Composable
fun DocumentActionsDropdown(
  expanded: Boolean,
  onDismiss: () -> Unit,
  onShare: () -> Unit,
  onRename: () -> Unit,
  onDetails: () -> Unit,
  onDelete: () -> Unit,
) {
  DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
    DropdownMenuItem(
      text = { Text("Share") },
      leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
      onClick = {
        onDismiss()
        onShare()
      },
    )
    DropdownMenuItem(
      text = { Text("Rename") },
      leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = null) },
      onClick = {
        onDismiss()
        onRename()
      },
    )
    DropdownMenuItem(
      text = { Text("File details") },
      leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
      onClick = {
        onDismiss()
        onDetails()
      },
    )
    HorizontalDivider()
    DropdownMenuItem(
      text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
      leadingIcon = {
        Icon(
          Icons.Outlined.Delete,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.error,
        )
      },
      onClick = {
        onDismiss()
        onDelete()
      },
    )
  }
}

@Composable
fun DocumentDetailsDialog(
  details: DocumentDetails,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("File Details", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DetailRow("Name", details.name)
        DetailRow("Format", details.extension)
        DetailRow("Size", details.sizeFormatted)
        DetailRow("Modified", formatDateTime(details.lastModifiedMillis))
        DetailRow("Source", details.sourceLabel)
        DetailRow("MIME", details.mimeType)
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.testTag("details_close_button")) {
        Text("Close")
      }
    },
  )
}

@Composable
private fun DetailRow(label: String, value: String) {
  Column {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurface,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
fun RenameDocumentDialog(
  doc: DocumentItem,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  val baseName = remember(doc) { doc.name.substringBeforeLast('.') }
  var text by remember(doc) { mutableStateOf(baseName) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Rename Document") },
    text = {
      OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("File name") },
        singleLine = true,
        suffix = { Text(".${doc.extension}") },
        modifier = Modifier.fillMaxWidth().testTag("rename_input"),
      )
    },
    confirmButton = {
      Button(
        onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
        enabled = text.isNotBlank(),
        modifier = Modifier.testTag("rename_confirm_button"),
      ) {
        Text("Rename")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
fun DeleteConfirmDialog(
  doc: DocumentItem,
  onDismiss: () -> Unit,
  onConfirm: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Delete Document?") },
    text = {
      Text(
        "Remove \"${doc.name}\" permanently from storage? This action cannot be undone.",
        style = MaterialTheme.typography.bodyMedium,
      )
    },
    confirmButton = {
      Button(
        onClick = onConfirm,
        modifier = Modifier.testTag("delete_confirm_button"),
      ) {
        Text("Delete")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
fun UpdateDialogHost(
  state: UpdateDialogState,
  onDismiss: () -> Unit,
  onDownload: (com.example.updater.GitHubReleaseInfo) -> Unit,
  onCancelDownload: () -> Unit,
  onInstall: (File) -> Unit,
  onOpenUnknownSourcesSettings: () -> Unit,
) {
  when (state) {
    UpdateDialogState.Hidden -> Unit
    UpdateDialogState.Checking -> {
      AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Checking for Updates") },
        text = {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
            Text("Checking GitHub Releases…", style = MaterialTheme.typography.bodyMedium)
          }
        },
        confirmButton = {
          TextButton(onClick = onDismiss) { Text("Cancel") }
        },
      )
    }
    is UpdateDialogState.UpToDate -> {
      AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
          Icon(
            Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
        },
        title = { Text("You're Up to Date") },
        text = {
          Text(
            "DocSwift v${state.currentVersion} is the latest available release.",
            style = MaterialTheme.typography.bodyMedium,
          )
        },
        confirmButton = {
          Button(onClick = onDismiss) { Text("Done") }
        },
      )
    }
    is UpdateDialogState.Error -> {
      AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
          Icon(
            Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
          )
        },
        title = { Text("Update Failed") },
        text = { Text(state.message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
          Button(onClick = onDismiss) { Text("Close") }
        },
      )
    }
    is UpdateDialogState.Available -> {
      val rel = state.release
      val formattedNotes = remember(rel.changelogBody) { formatReleaseNotes(rel.changelogBody) }

      Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
      ) {
        Surface(
          shape = RoundedCornerShape(24.dp),
          color = MaterialTheme.colorScheme.surface,
          tonalElevation = 6.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        ) {
          Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier =
                  Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Outlined.SystemUpdate,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "New Update Ready",
                  style = MaterialTheme.typography.titleLarge,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = "DocSwift ${rel.tagName}",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              if (rel.apkSizeBytes > 0L) {
                Surface(
                  color = MaterialTheme.colorScheme.surfaceVariant,
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Text(
                    text = formatBytes(rel.apkSizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  )
                }
              }
            }

            // Version pill bar
            Surface(
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Text(
                  text = "v${BuildConfig.VERSION_NAME}",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                  text = rel.tagName,
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }

            // Clean formatted release notes
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = "WHAT'S NEW",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Box(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
              ) {
                Text(
                  text = formattedNotes,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
              ) {
                Text("Later")
              }
              Button(
                onClick = { onDownload(rel) },
                modifier = Modifier.weight(1.3f).testTag("update_now_button"),
              ) {
                Icon(
                  imageVector = Icons.Filled.Download,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Update Now")
              }
            }
          }
        }
      }
    }
    is UpdateDialogState.Downloading -> {
      Dialog(
        onDismissRequest = {},
        properties = DialogProperties(usePlatformDefaultWidth = false),
      ) {
        Surface(
          shape = RoundedCornerShape(24.dp),
          color = MaterialTheme.colorScheme.surface,
          tonalElevation = 6.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        ) {
          Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 3.dp)
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Downloading ${state.release.tagName}",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text =
                    if (state.bytesRead == 0L) "Connecting to GitHub Releases…"
                    else "Downloading APK package…",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }

            if (state.bytesRead > 0L && state.totalBytes > 0L) {
              LinearProgressIndicator(
                progress = { state.fraction },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "${formatBytes(state.bytesRead)} / ${formatBytes(state.totalBytes)}",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "${(state.fraction * 100).toInt()}%",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            } else {
              LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.End,
            ) {
              TextButton(onClick = onCancelDownload) {
                Text("Cancel")
              }
            }
          }
        }
      }
    }
    is UpdateDialogState.ReadyToInstall -> {
      AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ready to Install") },
        text = {
          Text(
            "${state.release.apkAssetName} downloaded cleanly. Tap Install to launch the Android installer.",
            style = MaterialTheme.typography.bodyMedium,
          )
        },
        confirmButton = {
          Button(
            onClick = { onInstall(state.apkFile) },
            modifier = Modifier.testTag("install_apk_button"),
          ) {
            Text("Install APK")
          }
        },
        dismissButton = {
          TextButton(onClick = onDismiss) { Text("Later") }
        },
      )
    }
    is UpdateDialogState.NeedsUnknownSourcesPermission -> {
      AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Allow App Installs") },
        text = {
          Text(
            "Android requires permission to install APK updates from DocSwift. Enable \"Allow from this source\" in Settings, then return to install.",
            style = MaterialTheme.typography.bodyMedium,
          )
        },
        confirmButton = {
          Button(onClick = onOpenUnknownSourcesSettings) {
            Text("Open Settings")
          }
        },
        dismissButton = {
          OutlinedButton(onClick = { onInstall(state.apkFile) }) {
            Text("Retry Install")
          }
        },
      )
    }
  }
}

private fun formatReleaseNotes(raw: String): AnnotatedString {
  if (raw.isBlank()) {
    return AnnotatedString("Performance improvements and bug fixes.")
  }
  val cleanedLines =
    raw.lines()
      .map { it.trim() }
      .filter { line ->
        line.isNotBlank() &&
          !line.startsWith("**Full Changelog**") &&
          !line.startsWith("Automated build from commit") &&
          !line.contains("Install `DocSwift-")
      }
      .map { line ->
        line
          .removePrefix("### ")
          .removePrefix("## ")
          .removePrefix("# ")
          .replace("`", "")
          .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
          .replace(Regex("https?://\\S+"), "")
          .trim()
      }
      .filter { it.isNotBlank() }

  if (cleanedLines.isEmpty()) {
    return AnnotatedString("Latest build with performance and stability updates.")
  }

  return buildAnnotatedString {
    cleanedLines.forEachIndexed { idx, line ->
      if (idx > 0) append("\n")
      if (line.startsWith("- ") || line.startsWith("* ")) {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("• ") }
        append(line.drop(2).trim())
      } else if (line.startsWith("What's Changed", ignoreCase = true) || line.startsWith("What's New", ignoreCase = true)) {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(line) }
      } else {
        append(line)
      }
    }
  }
}

fun formatDateTime(millis: Long): String {
  if (millis <= 0L) return "Unknown"
  val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
  return sdf.format(Date(millis))
}
