package com.example.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
  onInstall: (File) -> Unit,
  onOpenUnknownSourcesSettings: () -> Unit,
) {
  when (state) {
    UpdateDialogState.Hidden -> Unit
    UpdateDialogState.Checking -> {
      AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Checking GitHub Releases") },
        text = {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
            Text("Querying latest release…", style = MaterialTheme.typography.bodyMedium)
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
        title = { Text("Update Check Failed") },
        text = { Text(state.message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
          Button(onClick = onDismiss) { Text("Close") }
        },
      )
    }
    is UpdateDialogState.Available -> {
      val rel = state.release
      AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
          Icon(
            Icons.Outlined.SystemUpdate,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
        },
        title = { Text("Update Available: ${rel.tagName}") },
        text = {
          Column(modifier = Modifier.fillMaxWidth()) {
            Text(
              "Installed: v${BuildConfig.VERSION_NAME} → New: ${rel.tagName}",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
            if (rel.apkSizeBytes > 0L) {
              Text(
                "Package size: ${formatBytes(rel.apkSizeBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Box(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .heightIn(max = 200.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(MaterialTheme.colorScheme.surfaceVariant)
                  .padding(12.dp)
                  .verticalScroll(rememberScrollState()),
            ) {
              Text(
                text = rel.changelogBody.ifBlank { "Performance and stability improvements." },
                style = MaterialTheme.typography.bodyMedium,
              )
            }
          }
        },
        confirmButton = {
          Button(
            onClick = { onDownload(rel) },
            modifier = Modifier.testTag("update_now_button"),
          ) {
            Text("Update Now")
          }
        },
        dismissButton = {
          TextButton(onClick = onDismiss) { Text("Later") }
        },
      )
    }
    is UpdateDialogState.Downloading -> {
      AlertDialog(
        onDismissRequest = {},
        title = { Text("Downloading ${state.release.tagName}") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.totalBytes > 0L) {
              LinearProgressIndicator(
                progress = { state.fraction },
                modifier = Modifier.fillMaxWidth(),
              )
              Text(
                "${formatBytes(state.bytesRead)} / ${formatBytes(state.totalBytes)} (${(state.fraction * 100).toInt()}%)",
                style = MaterialTheme.typography.labelMedium,
              )
            } else {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
              Text(
                "Downloaded ${formatBytes(state.bytesRead)}…",
                style = MaterialTheme.typography.labelMedium,
              )
            }
          }
        },
        confirmButton = {},
      )
    }
    is UpdateDialogState.ReadyToInstall -> {
      AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ready to Install") },
        text = {
          Text(
            "${state.release.apkAssetName} downloaded cleanly. Tap Install to launch the Android package installer.",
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

fun formatDateTime(millis: Long): String {
  if (millis <= 0L) return "Unknown"
  val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
  return sdf.format(Date(millis))
}
