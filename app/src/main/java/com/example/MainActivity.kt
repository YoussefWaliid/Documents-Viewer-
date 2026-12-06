package com.example

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.model.DocCategory
import com.example.model.DocTypeResolver
import com.example.model.DocumentItem
import com.example.ui.MainViewModel
import com.example.ui.components.UpdateDialogHost
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.OfficeViewerScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.DocSwiftTheme

private object Routes {
  const val HOME = "home"
  const val PDF_VIEWER = "pdf_viewer"
  const val OFFICE_VIEWER = "office_viewer"
  const val SETTINGS = "settings"
}

class MainActivity : ComponentActivity() {

  private val viewModel: MainViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleIncomingIntent(intent)

    setContent {
      val uiState by viewModel.uiState.collectAsStateWithLifecycle()
      val updateState by viewModel.updateState.collectAsStateWithLifecycle()
      val updateBadge by viewModel.availableUpdateBadge.collectAsStateWithLifecycle()
      val pendingExternalDoc by viewModel.pendingExternalDoc.collectAsStateWithLifecycle()
      val pendingApkInstall by viewModel.pendingApkInstall.collectAsStateWithLifecycle()

      LaunchedEffect(pendingApkInstall) {
        val apkFile = pendingApkInstall
        if (apkFile != null) {
          viewModel.consumePendingApkInstall()
          viewModel.installDownloadedApk(apkFile) { installIntent ->
            startActivity(installIntent)
          }
        }
      }

      val lifecycleOwner = LocalLifecycleOwner.current
      DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
          if (event == Lifecycle.Event.ON_RESUME) {
            viewModel.refreshStorageAccessAndScanIfChanged()
            viewModel.recheckInstallPermissionAndInstall { installIntent ->
              startActivity(installIntent)
            }
          }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
      }

      DocSwiftTheme {
        DocSwiftApp(
          viewModel = viewModel,
          uiState = uiState,
          availableUpdate = updateBadge,
          pendingExternalDoc = pendingExternalDoc,
          onLaunchIntent = { targetIntent -> startActivity(targetIntent) },
        )

        UpdateDialogHost(
          state = updateState,
          onDismiss = viewModel::dismissUpdateDialog,
          onDownload = viewModel::startUpdateDownload,
          onCancelDownload = viewModel::cancelUpdateDownload,
          onInstall = { apkFile ->
            viewModel.installDownloadedApk(apkFile) { installIntent ->
              startActivity(installIntent)
            }
          },
          onOpenUnknownSourcesSettings = {
            viewModel.openUnknownSourcesSettings { settingsIntent ->
              startActivity(settingsIntent)
            }
          },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  private fun handleIncomingIntent(intent: Intent?) {
    if (intent?.action == Intent.ACTION_VIEW) {
      val uri: Uri = intent.data ?: return
      viewModel.handleExternalIntentUri(uri)
    }
  }
}

@Composable
private fun DocSwiftApp(
  viewModel: MainViewModel,
  uiState: com.example.ui.HomeUiState,
  availableUpdate: com.example.updater.GitHubReleaseInfo?,
  pendingExternalDoc: DocumentItem?,
  onLaunchIntent: (Intent) -> Unit,
) {
  val navController = rememberNavController()
  var activeDocument by remember { mutableStateOf<DocumentItem?>(null) }
  var hasPromptedAllFilesThisSession by rememberSaveable { mutableStateOf(false) }
  var showPermissionPrompt by remember { mutableStateOf(false) }

  val legacyStoragePermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        viewModel.refreshDocuments()
      }
    }

  fun requestAllFilesPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      viewModel.buildAllFilesAccessIntent()?.let(onLaunchIntent)
    } else {
      legacyStoragePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
  }

  LaunchedEffect(uiState.hasAllFilesAccess) {
    if (!uiState.hasAllFilesAccess && !hasPromptedAllFilesThisSession) {
      hasPromptedAllFilesThisSession = true
      showPermissionPrompt = true
    }
  }

  fun openDocInViewer(doc: DocumentItem) {
    activeDocument = doc
    viewModel.recordOpened(doc)
    val route =
      if (doc.category == DocCategory.PDF) Routes.PDF_VIEWER else Routes.OFFICE_VIEWER
    navController.navigate(route) {
      launchSingleTop = true
    }
  }

  LaunchedEffect(pendingExternalDoc) {
    if (pendingExternalDoc != null) {
      openDocInViewer(pendingExternalDoc)
      viewModel.consumePendingExternalDoc()
    }
  }

  val openDocumentLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        viewModel.handlePickedDocument(uri) { doc -> openDocInViewer(doc) }
      }
    }

  val openFolderLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
      if (treeUri != null) {
        viewModel.linkSafFolder(treeUri)
      }
    }

  if (showPermissionPrompt && !uiState.hasAllFilesAccess) {
    AlertDialog(
      onDismissRequest = { showPermissionPrompt = false },
      title = { Text("Access All Documents") },
      text = {
        Text(
          "Allow DocSwift to read all files on your device so it can automatically find and organize your PDF, Word, Excel, PowerPoint, and text documents."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showPermissionPrompt = false
            requestAllFilesPermission()
          }
        ) {
          Text("Allow Access")
        }
      },
      dismissButton = {
        TextButton(onClick = { showPermissionPrompt = false }) {
          Text("Later")
        }
      },
    )
  }

  NavHost(navController = navController, startDestination = Routes.HOME) {
    composable(Routes.HOME) {
      HomeScreen(
        uiState = uiState,
        availableUpdate = availableUpdate,
        onCategorySelect = viewModel::selectCategory,
        onSearchQueryChange = viewModel::updateSearchQuery,
        onOpenFilePicker = { openDocumentLauncher.launch(DocTypeResolver.openDocumentMimeTypes) },
        onLinkFolderPicker = { openFolderLauncher.launch(null) },
        onRequestAllFilesAccess = ::requestAllFilesPermission,
        onRefreshScan = viewModel::refreshDocuments,
        onDocumentClick = ::openDocInViewer,
        onShareDocument = { doc -> viewModel.shareDocument(doc, onLaunchIntent) },
        onRenameDocument = viewModel::promptRename,
        onConfirmRename = viewModel::confirmRename,
        onDismissRename = viewModel::dismissRename,
        onDeleteDocument = viewModel::promptDelete,
        onConfirmDelete = viewModel::confirmDelete,
        onDismissDelete = viewModel::dismissDelete,
        onShowDetails = viewModel::showDetails,
        onDismissDetails = viewModel::dismissDetails,
        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
        onOpenUpdateDialog = viewModel::openAvailableUpdateDialog,
        onClearSnackbar = viewModel::clearSnackbar,
      )
    }

    composable(Routes.PDF_VIEWER) {
      val doc = activeDocument
      if (doc != null) {
        PdfViewerScreen(
          doc = doc,
          initialNightMode = uiState.readerSettings.pdfNightMode,
          initialVerticalScroll = uiState.readerSettings.pdfVerticalScroll,
          onBack = { navController.popBackStack() },
          onShare = { viewModel.shareDocument(doc, onLaunchIntent) },
          onNightModeChanged = viewModel::setPdfNightMode,
          onScrollDirectionChanged = viewModel::setPdfVerticalScroll,
        )
      }
    }

    composable(Routes.OFFICE_VIEWER) {
      val doc = activeDocument
      if (doc != null) {
        OfficeViewerScreen(
          doc = doc,
          initialNightMode = uiState.readerSettings.pdfNightMode,
          onBack = { navController.popBackStack() },
          onShare = { viewModel.shareDocument(doc, onLaunchIntent) },
        )
      }
    }

    composable(Routes.SETTINGS) {
      SettingsScreen(
        settings = uiState.readerSettings,
        hasAllFilesAccess = uiState.hasAllFilesAccess,
        linkedFolders = uiState.linkedFolders,
        onBack = { navController.popBackStack() },
        onTogglePdfNightMode = viewModel::setPdfNightMode,
        onTogglePdfVerticalScroll = viewModel::setPdfVerticalScroll,
        onToggleAutoCheckUpdates = viewModel::setAutoCheckUpdates,
        onSaveGithubRepo = viewModel::setGithubRepo,
        onCheckForUpdatesNow = { viewModel.checkForUpdates(manual = true) },
        onRequestAllFilesAccess = ::requestAllFilesPermission,
        onLinkFolder = { openFolderLauncher.launch(null) },
        onUnlinkFolder = viewModel::unlinkSafFolder,
      )
    }
  }
}
