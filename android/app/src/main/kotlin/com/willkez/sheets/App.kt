package com.willkez.sheets

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.willkez.sheets.bridge.MobileSession
import com.willkez.sheets.grid.EditorModel
import com.willkez.sheets.grid.EditorScreen
import com.willkez.sheets.ui.HomeScreen
import com.willkez.sheets.ui.OnboardingScreen
import com.willkez.sheets.ui.SheetsSplash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Screen { Splash, Onboarding, Home, Editor }

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** Splash (cold start) -> onboarding (first run) -> Home -> editor, plus Open / Save through the system file picker. */
@Composable
fun AppRoot(model: EditorModel) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var screen by rememberSaveable { mutableStateOf(Screen.Splash) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    fun openUri(uri: Uri) {
        scope.launch {
            val s = withContext(Dispatchers.IO) { readWorkbook(ctx, uri) }
            if (s == null) {
                model.message = "That file could not be opened. Gridline opens .xlsx and .csv files."
            } else {
                model.open(s.first, s.second)
                screen = Screen.Editor
            }
        }
    }

    fun writeUri(uri: Uri?, ext: String) {
        if (uri == null) return
        scope.launch {
            val bytes = model.saveBytes(ext) ?: return@launch
            val ok = withContext(Dispatchers.IO) {
                try { ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null } catch (e: Throwable) { Log.e("Gridline", "Write failed", e); false }
            }
            snackbar.showSnackbar(if (ok) "Saved." else "Gridline could not write that file.")
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) openUri(uri) }
    val saveXlsx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX)) { writeUri(it, "xlsx") }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { writeUri(it, "csv") }
    fun pickFile() = openLauncher.launch(arrayOf(XLSX, "text/csv", "text/comma-separated-values", "application/vnd.ms-excel", "*/*"))
    fun save(ext: String) = if (ext == "csv") saveCsv.launch("${model.title}.csv") else saveXlsx.launch("${model.title}.xlsx")

    // "Open with" from another app.
    LaunchedEffect(Unit) {
        (ctx as? Activity)?.intent?.takeIf { it.action == android.content.Intent.ACTION_VIEW }?.data?.let { openUri(it) }
    }
    // After the process was recreated there is no workbook any more.
    LaunchedEffect(screen) { if (screen == Screen.Editor && model.session == null) screen = Screen.Home }
    LaunchedEffect(model.message) {
        model.message?.let { snackbar.showSnackbar(it); model.message = null }
    }
    BackHandler(enabled = screen == Screen.Editor) { screen = Screen.Home }

    Box(Modifier.fillMaxSize()) {
        when (screen) {
            Screen.Splash -> SheetsSplash {
                screen = if (prefs.getBoolean("onboarded", false)) Screen.Home else Screen.Onboarding
            }
            Screen.Onboarding -> OnboardingScreen {
                prefs.edit().putBoolean("onboarded", true).apply()
                screen = Screen.Home
            }
            Screen.Home -> HomeScreen(
                recents = model.recents,
                onNew = { t -> model.newFromTemplate(t); if (model.session != null) screen = Screen.Editor },
                onOpenFile = ::pickFile,
                onOpenRecent = { r -> model.open(r.session, r.title); screen = Screen.Editor },
            )
            Screen.Editor -> EditorScreen(model, onBack = { screen = Screen.Home }, onOpenFile = ::pickFile, onSave = ::save)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

/** Reads the picked file and opens it as a workbook. Runs off the main thread; returns null if it can't be read. */
private fun readWorkbook(ctx: Context, uri: Uri): Pair<MobileSession, String>? = try {
    val name = ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (i >= 0 && c.moveToFirst()) c.getString(i) else null
    } ?: "Workbook.xlsx"
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    if (bytes == null) null else MobileSession.fromBytes(name, bytes) to name.substringBeforeLast('.')
} catch (e: Throwable) {
    Log.e("Gridline", "Open failed", e)
    null
}
