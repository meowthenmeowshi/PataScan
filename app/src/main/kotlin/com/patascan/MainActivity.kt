package com.patascan

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.patascan.camera.CameraScreen
import com.patascan.camera.CodeScreen
import com.patascan.data.ScanMode
import com.patascan.ui.AboutRoute
import com.patascan.ui.AboutScreen
import com.patascan.ui.CameraRoute
import com.patascan.ui.CodeRoute
import com.patascan.ui.CreditsRoute
import com.patascan.ui.CreditsScreen
import com.patascan.ui.DocRoute
import com.patascan.ui.DocScreen
import com.patascan.ui.EditRoute
import com.patascan.ui.EditScreen
import com.patascan.ui.EraseRoute
import com.patascan.ui.EraseScreen
import com.patascan.ui.FolderRoute
import com.patascan.ui.FolderScreen
import com.patascan.ui.Go
import com.patascan.ui.HelpRoute
import com.patascan.ui.HelpScreen
import com.patascan.ui.IdPhotoRoute
import com.patascan.ui.IdPhotoScreen
import com.patascan.ui.InkRoute
import com.patascan.ui.InkScreen
import com.patascan.ui.LocalGo
import com.patascan.ui.MainRoute
import com.patascan.ui.MainScreen
import com.patascan.ui.ManageRoute
import com.patascan.ui.ManageScreen
import com.patascan.ui.Overlays
import com.patascan.ui.PageRoute
import com.patascan.ui.PageScreen
import com.patascan.ui.Pata
import com.patascan.ui.PataTheme
import com.patascan.ui.PickRoute
import com.patascan.ui.PickScreen
import com.patascan.ui.ReviewRoute
import com.patascan.ui.ReviewScreen
import com.patascan.ui.ScanSettingsRoute
import com.patascan.ui.ScanSettingsScreen
import com.patascan.ui.SearchRoute
import com.patascan.ui.SearchScreen
import com.patascan.ui.SignRoute
import com.patascan.ui.SignScreen
import com.patascan.ui.TextRoute
import com.patascan.ui.TextScreen
import com.patascan.ui.Tool
import com.patascan.ui.TrashRoute
import com.patascan.ui.TrashScreen
import com.patascan.ui.WatermarkRoute
import com.patascan.ui.WatermarkScreen
import com.patascan.ui.isDark
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

class MainActivity : ComponentActivity() {

    /** What the app was asked to do from outside: a shortcut, or files shared by another app. */
    private val arrivals = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as PataScanApp).graph
        splash.setKeepOnScreenCondition { graph.library.shelf.value == null }
        if (savedInstanceState == null) arrivals.value = intent

        setContent {
            val settings by graph.prefs.settings.collectAsStateWithLifecycle()
            val dark = isDark(settings.theme)
            val nav = rememberNavController()
            val scope = rememberCoroutineScope()
            val go = remember { Go(nav, graph, this, scope) }
            val lightIcons = dark || go.darkScreens > 0
            LaunchedEffect(lightIcons) {
                val style = if (lightIcons) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
            }
            CompositionLocalProvider(LocalGraph provides graph, LocalGo provides go) {
                PataTheme(dark) { Root(nav, graph) }
            }
            LaunchedEffect(Unit) {
                arrivals.filterNotNull().collect {
                    arrivals.value = null
                    graph.library.ready()
                    welcome(it, go)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        arrivals.value = intent
    }

    private fun welcome(intent: Intent, go: Go) {
        // Reopening the app from the list of recent apps must not import the same files again.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            "com.patascan.SCAN" -> go.scan()
            "com.patascan.SCAN_ID" -> go.scan(ScanMode.ID_CARD)
            "com.patascan.SCAN_TEXT" -> go.scan(ScanMode.TEXT)
            Intent.ACTION_SEND -> bring(listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)), go)
            Intent.ACTION_SEND_MULTIPLE -> bring(IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty(), go)
            Intent.ACTION_VIEW -> bring(listOfNotNull(intent.data), go)
        }
    }

    private fun bring(uris: List<Uri>, go: Go) {
        val open = uris.filter { it.scheme == "content" }
        if (open.isEmpty()) go.say("The other app sent nothing that PataScan can open") else go.importFiles(open)
    }
}

@Composable
private fun Root(nav: NavHostController, graph: Graph) {
    val bar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        graph.jobs.messages.collectLatest { m ->
            val long = m.text.length > 60 || m.action != null
            val answer = bar.showSnackbar(m.text, m.action, duration = if (long) SnackbarDuration.Long else SnackbarDuration.Short)
            if (answer == SnackbarResult.ActionPerformed) m.onAction()
        }
    }
    Box(Modifier.fillMaxSize().background(Pata.colors.ground)) {
        Screens(nav)
        Overlays()
        SnackbarHost(bar, Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(bottom = 66.dp))
    }
}

@Composable
private fun Screens(nav: NavHostController) {
    val quick = 220
    NavHost(
        nav, MainRoute, Modifier.fillMaxSize(),
        enterTransition = { fadeIn(tween(quick)) + slideInHorizontally(tween(quick)) { it / 12 } },
        exitTransition = { fadeOut(tween(quick)) },
        popEnterTransition = { fadeIn(tween(quick)) },
        popExitTransition = { fadeOut(tween(quick)) + slideOutHorizontally(tween(quick)) { it / 12 } },
    ) {
        composable<MainRoute> { MainScreen() }
        composable<SearchRoute> { SearchScreen() }
        composable<FolderRoute> { FolderScreen(it.toRoute<FolderRoute>().id) }
        composable<CameraRoute> { CameraScreen(it.toRoute()) }
        composable<ReviewRoute> { ReviewScreen() }
        composable<DocRoute> { e -> e.toRoute<DocRoute>().let { DocScreen(it.id, it.choosing) } }
        composable<PageRoute> { e -> e.toRoute<PageRoute>().let { PageScreen(it.doc, it.index) } }
        composable<EditRoute> { e -> e.toRoute<EditRoute>().let { EditScreen(it.page, it.tab) } }
        composable<TextRoute> { e -> e.toRoute<TextRoute>().let { TextScreen(it.doc, it.page) } }
        composable<SignRoute> { SignScreen(it.toRoute<SignRoute>().page) }
        composable<WatermarkRoute> { e -> e.toRoute<WatermarkRoute>().let { WatermarkScreen(it.doc, it.page) } }
        composable<EraseRoute> { EraseScreen(it.toRoute<EraseRoute>().page) }
        composable<InkRoute> { InkScreen(it.toRoute<InkRoute>().page) }
        composable<PickRoute> { PickScreen(Tool.valueOf(it.toRoute<PickRoute>().tool)) }
        composable<IdPhotoRoute> { IdPhotoScreen(it.toRoute<IdPhotoRoute>().page) }
        composable<CodeRoute> { CodeScreen() }
        composable<ScanSettingsRoute> { ScanSettingsScreen() }
        composable<ManageRoute> { ManageScreen() }
        composable<TrashRoute> { TrashScreen() }
        composable<HelpRoute> { HelpScreen() }
        composable<CreditsRoute> { CreditsScreen() }
        composable<AboutRoute> { AboutScreen() }
    }
}
