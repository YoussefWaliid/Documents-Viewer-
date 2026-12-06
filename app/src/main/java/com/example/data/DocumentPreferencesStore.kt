package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.model.DocTypeResolver
import com.example.model.DocumentItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "docswift_prefs")

data class ReaderSettings(
  val pdfNightMode: Boolean = false,
  val pdfVerticalScroll: Boolean = true,
  val autoCheckUpdates: Boolean = true,
  val githubRepo: String = BuildConfig.GITHUB_REPO,
)

class DocumentPreferencesStore(private val context: Context) {

  private object Keys {
    val RECENT_DOCS_JSON = stringPreferencesKey("recent_docs_json")
    val LINKED_FOLDERS = stringSetPreferencesKey("linked_folders")
    val PDF_NIGHT_MODE = booleanPreferencesKey("pdf_night_mode")
    val PDF_VERTICAL_SCROLL = booleanPreferencesKey("pdf_vertical_scroll")
    val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
    val GITHUB_REPO = stringPreferencesKey("github_repo")
  }

  val recentDocuments: Flow<List<DocumentItem>> =
    context.dataStore.data.map { prefs ->
      parseRecentJson(prefs[Keys.RECENT_DOCS_JSON].orEmpty())
    }

  val linkedFolders: Flow<Set<String>> =
    context.dataStore.data.map { prefs -> prefs[Keys.LINKED_FOLDERS] ?: emptySet() }

  val readerSettings: Flow<ReaderSettings> =
    context.dataStore.data.map { prefs ->
      ReaderSettings(
        pdfNightMode = prefs[Keys.PDF_NIGHT_MODE] ?: false,
        pdfVerticalScroll = prefs[Keys.PDF_VERTICAL_SCROLL] ?: true,
        autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
        githubRepo = prefs[Keys.GITHUB_REPO]?.takeIf { it.isNotBlank() } ?: BuildConfig.GITHUB_REPO,
      )
    }

  suspend fun recordRecentDocument(doc: DocumentItem) {
    val now = System.currentTimeMillis()
    context.dataStore.edit { prefs ->
      val current = parseRecentJson(prefs[Keys.RECENT_DOCS_JSON].orEmpty()).toMutableList()
      current.removeAll { it.uriString == doc.uriString }
      current.add(0, doc.copy(lastOpenedMillis = now))
      val trimmed = current.take(25)
      prefs[Keys.RECENT_DOCS_JSON] = encodeRecentJson(trimmed)
    }
  }

  suspend fun removeRecentDocument(uriString: String) {
    context.dataStore.edit { prefs ->
      val current = parseRecentJson(prefs[Keys.RECENT_DOCS_JSON].orEmpty()).toMutableList()
      current.removeAll { it.uriString == uriString }
      prefs[Keys.RECENT_DOCS_JSON] = encodeRecentJson(current)
    }
  }

  suspend fun renameRecentDocument(oldUri: String, newUri: String, newName: String) {
    context.dataStore.edit { prefs ->
      val current = parseRecentJson(prefs[Keys.RECENT_DOCS_JSON].orEmpty()).map { item ->
        if (item.uriString == oldUri) {
          val ext = DocTypeResolver.extensionFromNameOrMime(newName, item.mimeType)
          item.copy(
            id = newUri,
            uriString = newUri,
            name = newName,
            extension = ext,
            category = DocTypeResolver.categoryFor(ext, item.mimeType),
          )
        } else {
          item
        }
      }
      prefs[Keys.RECENT_DOCS_JSON] = encodeRecentJson(current)
    }
  }

  suspend fun addLinkedFolder(treeUri: String) {
    context.dataStore.edit { prefs ->
      val existing = prefs[Keys.LINKED_FOLDERS] ?: emptySet()
      prefs[Keys.LINKED_FOLDERS] = existing + treeUri
    }
  }

  suspend fun removeLinkedFolder(treeUri: String) {
    context.dataStore.edit { prefs ->
      val existing = prefs[Keys.LINKED_FOLDERS] ?: emptySet()
      prefs[Keys.LINKED_FOLDERS] = existing - treeUri
    }
  }

  suspend fun setPdfNightMode(enabled: Boolean) {
    context.dataStore.edit { it[Keys.PDF_NIGHT_MODE] = enabled }
  }

  suspend fun setPdfVerticalScroll(vertical: Boolean) {
    context.dataStore.edit { it[Keys.PDF_VERTICAL_SCROLL] = vertical }
  }

  suspend fun setAutoCheckUpdates(enabled: Boolean) {
    context.dataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
  }

  suspend fun setGithubRepo(repo: String) {
    context.dataStore.edit { it[Keys.GITHUB_REPO] = repo.trim() }
  }

  private fun parseRecentJson(raw: String): List<DocumentItem> {
    if (raw.isBlank()) return emptyList()
    return runCatching {
      val array = JSONArray(raw)
      buildList {
        for (i in 0 until array.length()) {
          val obj = array.getJSONObject(i)
          val name = obj.optString("name", "Document")
          val mime = obj.optString("mimeType", "application/octet-stream")
          val ext = obj.optString("extension", DocTypeResolver.extensionFromNameOrMime(name, mime))
          add(
            DocumentItem(
              id = obj.optString("uriString"),
              uriString = obj.optString("uriString"),
              name = name,
              extension = ext,
              sizeBytes = obj.optLong("sizeBytes", 0L),
              lastModifiedMillis = obj.optLong("lastModifiedMillis", 0L),
              category = DocTypeResolver.categoryFor(ext, mime),
              mimeType = mime,
              sourceLabel = obj.optString("sourceLabel", "Recent"),
              lastOpenedMillis = obj.optLong("lastOpenedMillis", 0L),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun encodeRecentJson(items: List<DocumentItem>): String {
    val array = JSONArray()
    items.forEach { doc ->
      array.put(
        JSONObject().apply {
          put("uriString", doc.uriString)
          put("name", doc.name)
          put("extension", doc.extension)
          put("sizeBytes", doc.sizeBytes)
          put("lastModifiedMillis", doc.lastModifiedMillis)
          put("mimeType", doc.mimeType)
          put("sourceLabel", doc.sourceLabel)
          put("lastOpenedMillis", doc.lastOpenedMillis)
        }
      )
    }
    return array.toString()
  }
}
