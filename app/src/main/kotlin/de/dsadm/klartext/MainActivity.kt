package de.dsadm.klartext

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dagger.hilt.android.AndroidEntryPoint
import de.dsadm.klartext.data.SaveFailures
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ime.ui.AppTarget
import de.dsadm.klartext.nav.AppModesRoute
import de.dsadm.klartext.nav.ModeEditRoute
import de.dsadm.klartext.nav.OwnModesRoute
import de.dsadm.klartext.ui.modes.ModeEditScreen
import de.dsadm.klartext.ui.modes.OwnModesScreen
import de.dsadm.klartext.nav.AppPickerRoute
import de.dsadm.klartext.nav.DictionaryRoute
import de.dsadm.klartext.ui.appmodes.AppModesScreen
import de.dsadm.klartext.ui.appmodes.AppPickerScreen
import de.dsadm.klartext.nav.HomeRoute
import de.dsadm.klartext.nav.LaborRoute
import de.dsadm.klartext.ui.labor.LaborScreen
import de.dsadm.klartext.nav.ModelRoute
import de.dsadm.klartext.nav.HistoryRoute
import de.dsadm.klartext.nav.KeptDictationsRoute
import de.dsadm.klartext.ui.dictations.KeptDictationsScreen
import de.dsadm.klartext.nav.MeetingRoute
import de.dsadm.klartext.nav.MeetingsRoute
import de.dsadm.klartext.meeting.MeetingService
import de.dsadm.klartext.ui.meetings.MeetingScreen
import de.dsadm.klartext.ui.meetings.MeetingsScreen
import de.dsadm.klartext.nav.ProviderRoute
import de.dsadm.klartext.ui.history.HistoryScreen
import de.dsadm.klartext.nav.SetupRoute
import de.dsadm.klartext.ui.provider.ProviderScreen
import de.dsadm.klartext.core.setup.Setup
import de.dsadm.klartext.ui.setup.SetupFactsReader
import de.dsadm.klartext.ui.setup.SetupScreen
import javax.inject.Inject
import de.dsadm.klartext.ui.dictionary.DictionaryScreen
import de.dsadm.klartext.ui.home.HomeScreen
import de.dsadm.klartext.ui.home.HomeZiel
import de.dsadm.klartext.ui.model.ModelScreen

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var setupFacts: SetupFactsReader
    @Inject lateinit var saveFailures: SaveFailures

    /** A page asked for while the app is already open (notification, keyboard hint). */
    private var request by mutableStateOf<NavKey?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                saveFailures.events.collect { Toast.makeText(this@MainActivity, R.string.save_failed, Toast.LENGTH_LONG).show() }
            }
        }
        val fixed: List<NavKey>? = when {
            // After rotation or process death the saved back stack wins; the start list is ignored.
            savedInstanceState != null -> listOf(HomeRoute)
            else -> requestedRoute(intent)?.let { listOf(HomeRoute, it) }
        }
        if (fixed != null) {
            show(fixed)
            return
        }
        // Until dictation works, the app opens on the setup assistant (back leads to the overview).
        // The check reads disk and asks the system, so it runs off the main thread before the first frame.
        lifecycleScope.launch {
            val needsSetup = !Setup.isReady(setupFacts.read())
            show(if (needsSetup) listOf(HomeRoute, SetupRoute) else listOf(HomeRoute))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedRoute(intent)?.let { request = it }
    }

    /** The page an intent asks for: the meetings from their notification, or where a keyboard hint leads. */
    private fun requestedRoute(intent: Intent): NavKey? {
        val target = intent.getStringExtra(AppTarget.EXTRA)?.let { name -> AppTarget.entries.firstOrNull { it.name == name } }
        return when {
            intent.getBooleanExtra(MeetingService.EXTRA_OPEN_MEETINGS, false) -> MeetingsRoute
            target == AppTarget.PROVIDER -> ProviderRoute
            target == AppTarget.SETUP -> SetupRoute
            target == AppTarget.DICTATIONS -> KeptDictationsRoute
            else -> null
        }
    }

    private fun show(start: List<NavKey>) {
        setContent {
            KlartextTheme {
                Surface { KlartextNav(start, request, onRequestDone = { request = null }) }
            }
        }
    }
}

@Composable
private fun KlartextNav(start: List<NavKey>, request: NavKey?, onRequestDone: () -> Unit) {
    val context = LocalContext.current
    val backStack = rememberNavBackStack(*start.toTypedArray())
    fun open(route: NavKey) {
        if (backStack.lastOrNull() != route) backStack.add(route)
    }
    LaunchedEffect(request) {
        if (request != null) {
            open(request)
            onRequestDone()
        }
    }
    fun up() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }
    NavDisplay(
        backStack = backStack,
        onBack = ::up,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        // Pages slide sideways. The default predictive back shrinks the page towards the middle,
        // which felt sluggish; sliding follows the finger and matches going forward.
        transitionSpec = { forward() },
        popTransitionSpec = { backward() },
        predictivePopTransitionSpec = { _ -> backward() },
        entryProvider = entryProvider {
            entry<HomeRoute> {
                HomeScreen(onOpen = { ziel ->
                    when (ziel) {
                        HomeZiel.KEPT_DICTATIONS -> open(KeptDictationsRoute)
                        HomeZiel.SETUP -> open(SetupRoute)
                        HomeZiel.MODEL -> open(ModelRoute)
                        HomeZiel.OWN_MODES -> open(OwnModesRoute)
                        HomeZiel.APP_MODES -> open(AppModesRoute)
                        HomeZiel.DICTIONARY -> open(DictionaryRoute)
                        HomeZiel.PROVIDER -> open(ProviderRoute)
                        HomeZiel.HISTORY -> open(HistoryRoute)
                        HomeZiel.MEETINGS -> open(MeetingsRoute)
                        HomeZiel.LABOR -> open(LaborRoute)
                        HomeZiel.PRIVACY -> openPrivacyPolicy(context)
                        HomeZiel.CRASH -> Unit // shown as a dialog on the overview
                    }
                })
            }
            entry<ModelRoute> { ModelScreen(onUp = ::up) }
            entry<SetupRoute> { SetupScreen(onUp = ::up, onModel = { open(ModelRoute) }, onProvider = { open(ProviderRoute) }) }
            entry<DictionaryRoute> { DictionaryScreen(onUp = ::up) }
            entry<OwnModesRoute> {
                OwnModesScreen(onUp = ::up, onBearbeiten = { open(ModeEditRoute(it)) }, onAnbieter = { open(ProviderRoute) })
            }
            entry<ModeEditRoute> { route -> ModeEditScreen(id = route.id, onUp = ::up) }
            entry<AppModesRoute> { AppModesScreen(onUp = ::up, onAppHinzufuegen = { open(AppPickerRoute) }) }
            entry<AppPickerRoute> { AppPickerScreen(onUp = ::up) }
            entry<ProviderRoute> { ProviderScreen(onUp = ::up) }
            entry<HistoryRoute> { HistoryScreen(onUp = ::up) }
            entry<KeptDictationsRoute> { KeptDictationsScreen(onUp = ::up, onModel = { open(ModelRoute) }) }
            entry<LaborRoute> { LaborScreen(onUp = ::up) }
            entry<MeetingsRoute> { MeetingsScreen(onUp = ::up, onOpen = { open(MeetingRoute(it)) }) }
            entry<MeetingRoute> { route -> MeetingScreen(id = route.id, onUp = ::up, onModel = { open(ModelRoute) }, onProvider = { open(ProviderRoute) }) }
        },
    )
}

/** Google Play asks for the privacy policy inside the app; this is the same page the store listing links to. */
private const val PRIVACY_URL = "https://dsadm.github.io/klartext-android/datenschutz/"

private fun openPrivacyPolicy(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, PRIVACY_URL.toUri()))
    } catch (_: ActivityNotFoundException) {
        // No browser: show the address, so it can be opened elsewhere.
        Toast.makeText(context, PRIVACY_URL, Toast.LENGTH_LONG).show()
    }
}

private const val SLIDE_MILLIS = 300

/** New page slides in from the right over the old one, which moves a little to the left. */
private fun forward() = ContentTransform(
    targetContentEnter = slideInHorizontally(tween(SLIDE_MILLIS, easing = FastOutSlowInEasing)) { it },
    initialContentExit = slideOutHorizontally(tween(SLIDE_MILLIS, easing = FastOutSlowInEasing)) { -it / 4 },
)

/** The page slides out to the right and uncovers the one below; also driven by the back swipe. */
private fun backward() = ContentTransform(
    targetContentEnter = slideInHorizontally(tween(SLIDE_MILLIS, easing = FastOutSlowInEasing)) { -it / 4 },
    initialContentExit = slideOutHorizontally(tween(SLIDE_MILLIS, easing = FastOutSlowInEasing)) { it },
    // The page that leaves stays on top while it slides away.
    targetContentZIndex = -1f,
)
