package com.patascan

import android.app.Application
import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import com.patascan.data.Backup
import com.patascan.data.Library
import com.patascan.data.Prefs
import com.patascan.data.Signs
import com.patascan.engine.Exporter
import com.patascan.engine.Jobs
import com.patascan.engine.PdfImport
import com.patascan.engine.PhoneFiles
import com.patascan.engine.Reader
import com.patascan.engine.Studio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PataScanApp : Application() {
    val graph: Graph by lazy { Graph(this) }

    override fun onCreate() {
        super.onCreate()
        graph.scope.launch(Dispatchers.IO) { graph.exporter.tidy() }
    }
}

/** The parts of the app that live as long as the app itself. */
class Graph(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs = Prefs(context)
    val jobs = Jobs(scope)
    val library = Library(context, scope)
    val phone = PhoneFiles(context)
    val studio = Studio(context, library, prefs, jobs, phone, scope)
    val reader = Reader(context, library, prefs)
    val exporter = Exporter(context, library, prefs, reader)
    val pdf = PdfImport(context, library, studio, prefs)
    val backup = Backup(library)
    val signs = Signs(context)
}

val LocalGraph = staticCompositionLocalOf<Graph> { error("No graph") }
