package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.ReaderSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
  settings: ReaderSettings,
  hasAllFilesAccess: Boolean,
  linkedFolders: Set<String>,
  onBack: () -> Unit,
  onTogglePdfNightMode: (Boolean) -> Unit,
  onTogglePdfVerticalScroll: (Boolean) -> Unit,
  onToggleAutoCheckUpdates: (Boolean) -> Unit,
  onSaveGithubRepo: (String) -> Unit,
  onCheckForUpdatesNow: () -> Unit,
  onRequestAllFilesAccess: () -> Unit,
  onLinkFolder: () -> Unit,
  onUnlinkFolder: (String) -> Unit,
) {
  var repoInput by remember(settings.githubRepo) { mutableStateOf(settings.githubRepo) }

  Scaffold(
    contentWindowInsets = WindowInsets.safeDrawing,
    topBar = {
      TopAppBar(
        title = { Text("Settings") },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.cd_back),
            )
          }
        },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) {
      item {
        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text("Storage Permissions", style = MaterialTheme.typography.titleMedium)
            Text(
              text =
                if (hasAllFilesAccess) "All Files Access is granted — scanning entire device storage."
                else "All Files Access is not granted yet. Grant permission to auto-index all PDF and Office documents.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!hasAllFilesAccess) {
              Button(
                onClick = onRequestAllFilesAccess,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text("Grant All Files Access")
              }
            }
          }
        }
      }

      item {
        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text("GitHub Auto-Updater", style = MaterialTheme.typography.titleMedium)
            Text(
              "Installed version: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
            OutlinedTextField(
              value = repoInput,
              onValueChange = {
                repoInput = it
                onSaveGithubRepo(it)
              },
              label = { Text("GitHub Repository (owner/repo)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("github_repo_input"),
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Check on startup", style = MaterialTheme.typography.bodyLarge)
                Text(
                  "Queries GitHub Releases asynchronously without slowing launch.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = settings.autoCheckUpdates,
                onCheckedChange = onToggleAutoCheckUpdates,
              )
            }
            Button(
              onClick = onCheckForUpdatesNow,
              modifier = Modifier.fillMaxWidth().testTag("check_updates_now_button"),
            ) {
              Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(stringResource(R.string.action_check_updates))
            }
          }
        }
      }

      item {
        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text("Reader Preferences", style = MaterialTheme.typography.titleMedium)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Default Night Reading Filter", style = MaterialTheme.typography.bodyLarge)
                Text(
                  "Invert PDF colors for low-light reading comfort.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = settings.pdfNightMode,
                onCheckedChange = onTogglePdfNightMode,
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Vertical PDF Scroll", style = MaterialTheme.typography.bodyLarge)
                Text(
                  "When disabled, PDFs open as horizontal swipeable pages.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = settings.pdfVerticalScroll,
                onCheckedChange = onTogglePdfVerticalScroll,
              )
            }
          }
        }
      }

      item {
        Card(
          shape = RoundedCornerShape(16.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text("Linked Document Folders", style = MaterialTheme.typography.titleMedium)
            Text(
              "Link Documents or Downloads once via Storage Access Framework for instant offline indexing.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (linkedFolders.isEmpty()) {
              Text(
                "No folders linked yet.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              linkedFolders.forEach { uriStr ->
                val label = Uri.decode(uriStr).substringAfterLast(':').ifBlank { uriStr }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  IconButton(onClick = { onUnlinkFolder(uriStr) }) {
                    Icon(
                      Icons.Outlined.DeleteOutline,
                      contentDescription = "Unlink folder",
                      tint = MaterialTheme.colorScheme.error,
                    )
                  }
                }
              }
            }
            Spacer(modifier = Modifier.height(2.dp))
            OutlinedButton(onClick = onLinkFolder, modifier = Modifier.fillMaxWidth()) {
              Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Link Another Folder")
            }
          }
        }
      }
    }
  }
}
