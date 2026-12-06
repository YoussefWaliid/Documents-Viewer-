package com.example

import android.app.Application
import com.example.data.DocumentPreferencesStore
import com.example.data.DocumentScanner
import com.example.engine.OfficeDocumentEngine
import com.example.updater.GitHubUpdateManager

class AppContainer(application: Application) {
  val preferencesStore by lazy { DocumentPreferencesStore(application) }
  val documentScanner by lazy { DocumentScanner(application) }
  val officeEngine by lazy { OfficeDocumentEngine(application) }
  val updateManager by lazy { GitHubUpdateManager(application) }
}

class DocSwiftApplication : Application() {
  lateinit var container: AppContainer
    private set

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
  }
}
