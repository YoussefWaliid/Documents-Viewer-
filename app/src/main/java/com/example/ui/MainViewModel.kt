package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DocSwiftApplication
import com.example.data.ReaderSettings
import com.example.model.DocCategory
import com.example.model.DocumentDetails
import com.example.model.DocumentItem
import com.example.updater.ApkDownloadProgress
import com.example.updater.GitHubReleaseInfo
import com.example.updater.UpdateCheckResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

sealed class UpdateDialogState {
  data object Hidden : UpdateDialogState()
  data object Checking : UpdateDialogState()
  data class Available(val release: GitHubReleaseInfo) : UpdateDialogState()
  data class Downloading(
    val release: GitHubReleaseInfo,
    val fraction: Float,
    val bytesRead: Long,
    val totalBytes: Long,
  ) : UpdateDialogState()

  data class ReadyToInstall(
    val release: GitHubReleaseInfo,
    val apkFile: File,
  ) : UpdateDialogState()

  data class NeedsUnknownSourcesPermission(
    val release: GitHubReleaseInfo,
    val apkFile: File,
  ) : UpdateDialogState()

  data class UpToDate(val currentVersion: String) : UpdateDialogState()
  data class Error(val message: String) : UpdateDialogState()
}

data class HomeUiState(
  val isScanning: Boolean = true,
  val hasAllFilesAccess: Boolean = false,
  val selectedCategory: DocCategory = DocCategory.ALL,
  val searchQuery: String = "",
  val scannedDocuments: List<DocumentItem> = emptyList(),
  val recentDocuments: List<DocumentItem> = emptyList(),
  val linkedFolders: Set<String> = emptySet(),
  val readerSettings: ReaderSettings = ReaderSettings(),
  val activeDetails: DocumentDetails? = null,
  val renameTarget: DocumentItem? = null,
  val deleteTarget: DocumentItem? = null,
  val snackbarMessage: String? = null,
) {
  val filteredDocuments: List<DocumentItem>
    get() {
      val query = searchQuery.trim().lowercase()
      return scannedDocuments.filter { doc ->
        val matchesCategory =
          selectedCategory == DocCategory.ALL || doc.category == selectedCategory
        val matchesQuery =
          query.isEmpty() ||
            doc.name.lowercase().contains(query) ||
            doc.extension.lowercase().contains(query)
        matchesCategory && matchesQuery
      }
    }

  val categoryCounts: Map<DocCategory, Int>
    get() =
      DocCategory.entries.associateWith { cat ->
        if (cat == DocCategory.ALL) scannedDocuments.size
        else scannedDocuments.count { it.category == cat }
      }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

  private val container = (application as DocSwiftApplication).container
  private val prefs = container.preferencesStore
  private val scanner = container.documentScanner
  private val updateManager = container.updateManager

  private val scannedDocsFlow = MutableStateFlow<List<DocumentItem>>(emptyList())
  private val isScanningFlow = MutableStateFlow(true)
  private val hasAllFilesAccessFlow = MutableStateFlow(scanner.hasAllFilesAccess())
  private val selectedCategoryFlow = MutableStateFlow(DocCategory.ALL)
  private val searchQueryFlow = MutableStateFlow("")
  private val activeDetailsFlow = MutableStateFlow<DocumentDetails?>(null)
  private val renameTargetFlow = MutableStateFlow<DocumentItem?>(null)
  private val deleteTargetFlow = MutableStateFlow<DocumentItem?>(null)
  private val snackbarFlow = MutableStateFlow<String?>(null)

  private val _updateState = MutableStateFlow<UpdateDialogState>(UpdateDialogState.Hidden)
  val updateState: StateFlow<UpdateDialogState> = _updateState

  private val _availableUpdateBadge = MutableStateFlow<GitHubReleaseInfo?>(null)
  val availableUpdateBadge: StateFlow<GitHubReleaseInfo?> = _availableUpdateBadge

  private val _pendingExternalDoc = MutableStateFlow<DocumentItem?>(null)
  val pendingExternalDoc: StateFlow<DocumentItem?> = _pendingExternalDoc

  val uiState: StateFlow<HomeUiState> =
    combine(
      isScanningFlow,
      hasAllFilesAccessFlow,
      selectedCategoryFlow,
      searchQueryFlow,
      scannedDocsFlow,
      prefs.recentDocuments,
      prefs.linkedFolders,
      prefs.readerSettings,
      activeDetailsFlow,
      renameTargetFlow,
      deleteTargetFlow,
      snackbarFlow,
    ) { values ->
      @Suppress("UNCHECKED_CAST")
      HomeUiState(
        isScanning = values[0] as Boolean,
        hasAllFilesAccess = values[1] as Boolean,
        selectedCategory = values[2] as DocCategory,
        searchQuery = values[3] as String,
        scannedDocuments = values[4] as List<DocumentItem>,
        recentDocuments = values[5] as List<DocumentItem>,
        linkedFolders = values[6] as Set<String>,
        readerSettings = values[7] as ReaderSettings,
        activeDetails = values[8] as DocumentDetails?,
        renameTarget = values[9] as DocumentItem?,
        deleteTarget = values[10] as DocumentItem?,
        snackbarMessage = values[11] as String?,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = HomeUiState(),
    )

  init {
    refreshDocuments()
    viewModelScope.launch {
      val settings = prefs.readerSettings.first()
      if (settings.autoCheckUpdates) {
        checkForUpdates(manual = false)
      }
    }
  }

  fun refreshStorageAccessAndScanIfChanged() {
    val grantedNow = scanner.hasAllFilesAccess()
    val previous = hasAllFilesAccessFlow.value
    hasAllFilesAccessFlow.value = grantedNow
    if (grantedNow && !previous) {
      refreshDocuments()
    }
  }

  fun buildAllFilesAccessIntent(): Intent? = scanner.buildAllFilesAccessIntent()

  fun refreshDocuments() {
    viewModelScope.launch {
      isScanningFlow.value = true
      hasAllFilesAccessFlow.value = scanner.hasAllFilesAccess()
      val folders = prefs.linkedFolders.first()
      val docs = scanner.scanAllDocuments(folders)
      scannedDocsFlow.value = docs
      isScanningFlow.value = false
    }
  }

  fun selectCategory(category: DocCategory) {
    selectedCategoryFlow.value = category
  }

  fun updateSearchQuery(query: String) {
    searchQueryFlow.value = query
  }

  fun handlePickedDocument(uri: Uri, onReadyToOpen: (DocumentItem) -> Unit) {
    viewModelScope.launch {
      runCatching {
        getApplication<Application>().contentResolver.takePersistableUriPermission(
          uri,
          Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
      }
      val doc = scanner.resolveDocument(uri, sourceLabel = "Picked")
      prefs.recordRecentDocument(doc)
      onReadyToOpen(doc)
    }
  }

  fun handleExternalIntentUri(uri: Uri) {
    viewModelScope.launch {
      val doc = scanner.resolveDocument(uri, sourceLabel = "External")
      prefs.recordRecentDocument(doc)
      _pendingExternalDoc.value = doc
    }
  }

  fun consumePendingExternalDoc() {
    _pendingExternalDoc.value = null
  }

  fun recordOpened(doc: DocumentItem) {
    viewModelScope.launch { prefs.recordRecentDocument(doc) }
  }

  fun linkSafFolder(treeUri: Uri) {
    viewModelScope.launch {
      runCatching {
        getApplication<Application>().contentResolver.takePersistableUriPermission(
          treeUri,
          Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
      }.onFailure {
        runCatching {
          getApplication<Application>().contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
          )
        }
      }
      prefs.addLinkedFolder(treeUri.toString())
      snackbarFlow.value = "Folder linked and indexed"
      refreshDocuments()
    }
  }

  fun unlinkSafFolder(treeUri: String) {
    viewModelScope.launch {
      prefs.removeLinkedFolder(treeUri)
      refreshDocuments()
    }
  }

  fun showDetails(doc: DocumentItem) {
    viewModelScope.launch { activeDetailsFlow.value = scanner.getDetails(doc) }
  }

  fun dismissDetails() {
    activeDetailsFlow.value = null
  }

  fun promptRename(doc: DocumentItem) {
    renameTargetFlow.value = doc
  }

  fun dismissRename() {
    renameTargetFlow.value = null
  }

  fun confirmRename(doc: DocumentItem, newName: String) {
    viewModelScope.launch {
      renameTargetFlow.value = null
      scanner.renameDocument(doc, newName).onSuccess { (newUri, finalName) ->
        prefs.renameRecentDocument(doc.uriString, newUri, finalName)
        snackbarFlow.value = "Renamed to $finalName"
        refreshDocuments()
      }.onFailure { err ->
        snackbarFlow.value = err.localizedMessage ?: "Rename not supported for this file"
      }
    }
  }

  fun promptDelete(doc: DocumentItem) {
    deleteTargetFlow.value = doc
  }

  fun dismissDelete() {
    deleteTargetFlow.value = null
  }

  fun confirmDelete(doc: DocumentItem) {
    viewModelScope.launch {
      deleteTargetFlow.value = null
      scanner.deleteDocument(doc).onSuccess {
        prefs.removeRecentDocument(doc.uriString)
        snackbarFlow.value = "Deleted ${doc.name}"
        refreshDocuments()
      }.onFailure { err ->
        snackbarFlow.value = err.localizedMessage ?: "Unable to delete this file"
      }
    }
  }

  fun shareDocument(doc: DocumentItem, launchIntent: (Intent) -> Unit) {
    viewModelScope.launch {
      val chooser = scanner.buildShareIntent(doc)
      launchIntent(chooser)
    }
  }

  fun clearSnackbar() {
    snackbarFlow.value = null
  }

  // Settings toggles
  fun setPdfNightMode(enabled: Boolean) {
    viewModelScope.launch { prefs.setPdfNightMode(enabled) }
  }

  fun setPdfVerticalScroll(vertical: Boolean) {
    viewModelScope.launch { prefs.setPdfVerticalScroll(vertical) }
  }

  fun setAutoCheckUpdates(enabled: Boolean) {
    viewModelScope.launch { prefs.setAutoCheckUpdates(enabled) }
  }

  fun setGithubRepo(repo: String) {
    viewModelScope.launch { prefs.setGithubRepo(repo) }
  }

  // GitHub Auto-Updater
  fun checkForUpdates(manual: Boolean) {
    viewModelScope.launch {
      if (manual) {
        _updateState.value = UpdateDialogState.Checking
      }
      val repo = prefs.readerSettings.first().githubRepo
      when (val result = updateManager.checkForUpdates(repo)) {
        is UpdateCheckResult.UpdateAvailable -> {
          _availableUpdateBadge.value = result.release
          _updateState.value = UpdateDialogState.Available(result.release)
        }
        is UpdateCheckResult.UpToDate -> {
          _availableUpdateBadge.value = null
          if (manual) {
            _updateState.value = UpdateDialogState.UpToDate(result.currentVersion)
          }
        }
        is UpdateCheckResult.Error -> {
          if (manual) {
            _updateState.value = UpdateDialogState.Error(result.message)
          }
        }
      }
    }
  }

  fun openAvailableUpdateDialog() {
    _availableUpdateBadge.value?.let { release ->
      _updateState.value = UpdateDialogState.Available(release)
    }
  }

  private var downloadJob: kotlinx.coroutines.Job? = null
  private val _pendingApkInstall = MutableStateFlow<File?>(null)
  val pendingApkInstall: StateFlow<File?> = _pendingApkInstall

  fun startUpdateDownload(release: GitHubReleaseInfo) {
    downloadJob?.cancel()
    // Immediately switch UI before network handshake so button responds in <16ms
    _updateState.value =
      UpdateDialogState.Downloading(
        release = release,
        fraction = 0f,
        bytesRead = 0L,
        totalBytes = release.apkSizeBytes,
      )
    downloadJob =
      viewModelScope.launch {
        updateManager.downloadApk(release).collect { progress ->
          when (progress) {
            is ApkDownloadProgress.Downloading -> {
              _updateState.value =
                UpdateDialogState.Downloading(
                  release = release,
                  fraction = progress.fraction,
                  bytesRead = progress.bytesRead,
                  totalBytes = progress.totalBytes,
                )
            }
            is ApkDownloadProgress.Completed -> {
              if (updateManager.canInstallPackages()) {
                _updateState.value = UpdateDialogState.ReadyToInstall(release, progress.apkFile)
                _pendingApkInstall.value = progress.apkFile
              } else {
                _updateState.value =
                  UpdateDialogState.NeedsUnknownSourcesPermission(release, progress.apkFile)
              }
            }
            is ApkDownloadProgress.Failed -> {
              _updateState.value = UpdateDialogState.Error(progress.message)
            }
          }
        }
      }
  }

  fun cancelUpdateDownload() {
    downloadJob?.cancel()
    downloadJob = null
    _updateState.value = UpdateDialogState.Hidden
  }

  fun consumePendingApkInstall() {
    _pendingApkInstall.value = null
  }

  fun installDownloadedApk(apkFile: File, launchIntent: (Intent) -> Unit) {
    if (updateManager.canInstallPackages()) {
      launchIntent(updateManager.buildInstallApkIntent(apkFile))
      _updateState.value = UpdateDialogState.Hidden
    } else {
      val current = _updateState.value
      val release =
        when (current) {
          is UpdateDialogState.ReadyToInstall -> current.release
          is UpdateDialogState.NeedsUnknownSourcesPermission -> current.release
          else -> null
        }
      if (release != null) {
        _updateState.value = UpdateDialogState.NeedsUnknownSourcesPermission(release, apkFile)
      }
    }
  }

  fun openUnknownSourcesSettings(launchIntent: (Intent) -> Unit) {
    launchIntent(updateManager.buildUnknownSourcesSettingsIntent())
  }

  fun recheckInstallPermissionAndInstall(launchIntent: (Intent) -> Unit) {
    val current = _updateState.value
    if (current is UpdateDialogState.NeedsUnknownSourcesPermission && updateManager.canInstallPackages()) {
      launchIntent(updateManager.buildInstallApkIntent(current.apkFile))
      _updateState.value = UpdateDialogState.Hidden
    }
  }

  fun dismissUpdateDialog() {
    downloadJob?.cancel()
    _updateState.update { UpdateDialogState.Hidden }
  }
}
