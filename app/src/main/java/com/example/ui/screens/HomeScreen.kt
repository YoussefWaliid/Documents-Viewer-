package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DocCategory
import com.example.model.DocumentItem
import com.example.ui.HomeUiState
import com.example.ui.components.DeleteConfirmDialog
import com.example.ui.components.DocumentActionsDropdown
import com.example.ui.components.DocumentDetailsDialog
import com.example.ui.components.FileTypeBadge
import com.example.ui.components.RenameDocumentDialog
import com.example.ui.components.formatDateTime
import com.example.updater.GitHubReleaseInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
  uiState: HomeUiState,
  availableUpdate: GitHubReleaseInfo?,
  onCategorySelect: (DocCategory) -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onOpenFilePicker: () -> Unit,
  onLinkFolderPicker: () -> Unit,
  onRequestAllFilesAccess: () -> Unit,
  onRefreshScan: () -> Unit,
  onDocumentClick: (DocumentItem) -> Unit,
  onShareDocument: (DocumentItem) -> Unit,
  onRenameDocument: (DocumentItem) -> Unit,
  onConfirmRename: (DocumentItem, String) -> Unit,
  onDismissRename: () -> Unit,
  onDeleteDocument: (DocumentItem) -> Unit,
  onConfirmDelete: (DocumentItem) -> Unit,
  onDismissDelete: () -> Unit,
  onShowDetails: (DocumentItem) -> Unit,
  onDismissDetails: () -> Unit,
  onOpenSettings: () -> Unit,
  onOpenUpdateDialog: () -> Unit,
  onClearSnackbar: () -> Unit,
) {
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(uiState.snackbarMessage) {
    val msg = uiState.snackbarMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      onClearSnackbar()
    }
  }

  Scaffold(
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
          ),
        title = {
          Column {
            Text(
              text = stringResource(R.string.app_name),
              style = MaterialTheme.typography.headlineMedium,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = "Offline Document Workspace",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
        actions = {
          if (availableUpdate != null) {
            IconButton(
              onClick = onOpenUpdateDialog,
              modifier = Modifier.testTag("update_badge_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.SystemUpdate,
                contentDescription = "Update available",
                tint = MaterialTheme.colorScheme.primary,
              )
            }
          }
          IconButton(
            onClick = onLinkFolderPicker,
            modifier = Modifier.testTag("link_folder_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.CreateNewFolder,
              contentDescription = stringResource(R.string.action_link_folder),
            )
          }
          IconButton(
            onClick = onRefreshScan,
            modifier = Modifier.testTag("refresh_scan_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Refresh,
              contentDescription = "Refresh scan",
            )
          }
          IconButton(
            onClick = onOpenSettings,
            modifier = Modifier.testTag("settings_button"),
          ) {
            BadgedBox(
              badge = {
                if (availableUpdate != null) {
                  Badge(containerColor = MaterialTheme.colorScheme.primary)
                }
              }
            ) {
              Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = stringResource(R.string.action_settings),
              )
            }
          }
        },
      )
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = onOpenFilePicker,
        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        text = { Text("Open File") },
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.testTag("open_file_fab"),
      )
    },
  ) { innerPadding ->
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .background(MaterialTheme.colorScheme.background)
          .padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier =
          Modifier
            .fillMaxSize()
            .widthIn(max = 840.dp),
      ) {
        if (uiState.isScanning) {
          LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(2.dp),
          )
        }

        if (!uiState.hasAllFilesAccess) {
          AllFilesPermissionBanner(onGrantClick = onRequestAllFilesAccess)
        }

        // Search Bar
        OutlinedTextField(
          value = uiState.searchQuery,
          onValueChange = onSearchQueryChange,
          placeholder = {
            Text(
              "Search PDF, Word, Excel, PowerPoint, TXT…",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          },
          leadingIcon = {
            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.action_search))
          },
          trailingIcon = {
            if (uiState.searchQuery.isNotEmpty()) {
              IconButton(onClick = { onSearchQueryChange("") }) {
                Icon(Icons.Filled.Close, contentDescription = "Clear search")
              }
            }
          },
          singleLine = true,
          shape = RoundedCornerShape(16.dp),
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedContainerColor = MaterialTheme.colorScheme.surface,
              unfocusedContainerColor = MaterialTheme.colorScheme.surface,
              unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            ),
          modifier =
            Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 8.dp)
              .testTag("home_search_input"),
        )

        // Category Filter Tabs
        LazyRow(
          contentPadding = PaddingValues(horizontal = 16.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.padding(vertical = 4.dp),
        ) {
          items(DocCategory.entries) { category ->
            val count = uiState.categoryCounts[category] ?: 0
            val selected = uiState.selectedCategory == category
            FilterChip(
              selected = selected,
              onClick = { onCategorySelect(category) },
              label = {
                Text(
                  text = if (count > 0) "${category.label} ($count)" else category.label,
                  style = MaterialTheme.typography.labelLarge,
                )
              },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                  selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
              modifier = Modifier.testTag("tab_${category.name.lowercase()}"),
            )
          }
        }

        val filtered = uiState.filteredDocuments
        val showRecents =
          uiState.recentDocuments.isNotEmpty() &&
            uiState.searchQuery.isBlank() &&
            uiState.selectedCategory == DocCategory.ALL

        LazyColumn(
          contentPadding = PaddingValues(bottom = 96.dp, top = 8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxSize(),
        ) {
          if (showRecents) {
            item(key = "recent_header") {
              SectionHeader(
                title = "Recent Files",
                subtitle = "${uiState.recentDocuments.size} opened",
              )
            }
            item(key = "recent_carousel") {
              LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                items(uiState.recentDocuments, key = { "recent_${it.uriString}" }) { doc ->
                  RecentDocumentCard(
                    doc = doc,
                    onClick = { onDocumentClick(doc) },
                  )
                }
              }
              Spacer(modifier = Modifier.height(8.dp))
            }
          }

          item(key = "library_header") {
            val linkedCount = uiState.linkedFolders.size
            val subtitle =
              if (linkedCount > 0) "$linkedCount linked folder(s) • ${filtered.size} files"
              else "${filtered.size} files"
            SectionHeader(title = "Documents", subtitle = subtitle)
          }

          if (filtered.isEmpty() && !uiState.isScanning) {
            item(key = "empty_state") {
              EmptyDocumentsCard(
                hasSearchOrFilter =
                  uiState.searchQuery.isNotBlank() || uiState.selectedCategory != DocCategory.ALL,
                onOpenFile = onOpenFilePicker,
                onLinkFolder = onLinkFolderPicker,
              )
            }
          } else {
            items(filtered, key = { it.id }) { doc ->
              DocumentListRow(
                doc = doc,
                onClick = { onDocumentClick(doc) },
                onShare = { onShareDocument(doc) },
                onRename = { onRenameDocument(doc) },
                onDetails = { onShowDetails(doc) },
                onDelete = { onDeleteDocument(doc) },
              )
            }
          }
        }
      }
    }
  }

  uiState.activeDetails?.let { details ->
    DocumentDetailsDialog(details = details, onDismiss = onDismissDetails)
  }

  uiState.renameTarget?.let { target ->
    RenameDocumentDialog(
      doc = target,
      onDismiss = onDismissRename,
      onConfirm = { newName -> onConfirmRename(target, newName) },
    )
  }

  uiState.deleteTarget?.let { target ->
    DeleteConfirmDialog(
      doc = target,
      onDismiss = onDismissDelete,
      onConfirm = { onConfirmDelete(target) },
    )
  }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onBackground,
    )
    Text(
      text = subtitle,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun RecentDocumentCard(
  doc: DocumentItem,
  onClick: () -> Unit,
) {
  Card(
    onClick = onClick,
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.width(196.dp).testTag("recent_card_${doc.name}"),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FileTypeBadge(extension = doc.extension, category = doc.category)
        Text(
          text = doc.formattedSize,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Text(
        text = doc.name,
        style = MaterialTheme.typography.titleMedium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = doc.sourceLabel,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun DocumentListRow(
  doc: DocumentItem,
  onClick: () -> Unit,
  onShare: () -> Unit,
  onRename: () -> Unit,
  onDetails: () -> Unit,
  onDelete: () -> Unit,
) {
  var menuExpanded by remember { mutableStateOf(false) }

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier =
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp)
        .clip(RoundedCornerShape(14.dp))
        .clickable(onClick = onClick)
        .testTag("doc_row_${doc.name}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      FileTypeBadge(extension = doc.extension, category = doc.category)
      Spacer(modifier = Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = doc.name,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = doc.formattedSize,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "•",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = formatDateTime(doc.lastModifiedMillis),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }
      }
      Box {
        IconButton(
          onClick = { menuExpanded = true },
          modifier = Modifier.minimumInteractiveComponentSize().testTag("doc_menu_${doc.name}"),
        ) {
          Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = stringResource(R.string.cd_more_actions),
          )
        }
        DocumentActionsDropdown(
          expanded = menuExpanded,
          onDismiss = { menuExpanded = false },
          onShare = onShare,
          onRename = onRename,
          onDetails = onDetails,
          onDelete = onDelete,
        )
      }
    }
  }
}

@Composable
private fun EmptyDocumentsCard(
  hasSearchOrFilter: Boolean,
  onOpenFile: () -> Unit,
  onLinkFolder: () -> Unit,
) {
  Column(
    modifier =
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 24.dp, vertical = 20.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Image(
      painter = painterResource(id = R.drawable.img_empty_docs_1796571767230),
      contentDescription = "Document workspace illustration",
      contentScale = ContentScale.Fit,
      modifier =
        Modifier
          .size(width = 220.dp, height = 165.dp)
          .clip(RoundedCornerShape(18.dp)),
    )
    Text(
      text =
        if (hasSearchOrFilter) "No matching documents"
        else stringResource(R.string.empty_title),
      style = MaterialTheme.typography.titleLarge,
    )
    Text(
      text =
        if (hasSearchOrFilter) "Try a different search keyword or switch category tabs."
        else stringResource(R.string.empty_subtitle),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!hasSearchOrFilter) {
      Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(top = 6.dp),
      ) {
        Button(onClick = onOpenFile, modifier = Modifier.testTag("empty_browse_button")) {
          Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Browse File")
        }
        OutlinedButton(onClick = onLinkFolder, modifier = Modifier.testTag("empty_link_folder_button")) {
          Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Link Folder")
        }
      }
    }
  }
}

@Composable
private fun AllFilesPermissionBanner(onGrantClick: () -> Unit) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    shape = RoundedCornerShape(14.dp),
    modifier =
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 6.dp)
        .testTag("all_files_banner"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
        Text(
          text = "Allow All Files Access",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
          text = "Scan PDF, Word, Excel & PPT across Downloads, WhatsApp, and device storage.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
        )
      }
      Button(onClick = onGrantClick, modifier = Modifier.testTag("grant_all_files_button")) {
        Text("Allow")
      }
    }
  }
}
