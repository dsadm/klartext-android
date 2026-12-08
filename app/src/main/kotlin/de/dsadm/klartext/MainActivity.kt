package de.dsadm.klartext

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dagger.hilt.android.AndroidEntryPoint
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ime.ui.AppTarget
import de.dsadm.klartext.nav.AppModesRoute
import de.dsadm.klartext.nav.AppPickerRoute
import de.dsadm.klartext.nav.DictionaryRoute
import de.dsadm.klartext.ui.appmodes.AppModesScreen
import de.dsadm.klartext.ui.appmodes.AppPickerScreen
import de.dsadm.klartext.nav.HomeRoute
import de.dsadm.klartext.nav.ModelRoute
import de.dsadm.klartext.nav.ProviderRoute
import de.dsadm.klartext.nav.SetupRoute
import de.dsadm.klartext.ui.provider.ProviderScreen
import de.dsadm.klartext.core.setup.Setup
import de.dsadm.klartext.ui.setup.ProviderConfiguredCheck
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
    @Inject lateinit var providerConfigured: ProviderConfiguredCheck

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Until dictation works, the app opens on the setup assistant (back leads to the overview).
        val needsSetup = !Setup.isReady(setupFacts.read(providerConfigured()))
        // A hint in the keyboard can lead straight to the place that fixes it.
        val target = intent.getStringExtra(AppTarget.EXTRA)?.let { name -> AppTarget.entries.firstOrNull { it.name == name } }
        val start: List<NavKey> = when {
            target == AppTarget.PROVIDER -> listOf(HomeRoute, ProviderRoute)
            target == AppTarget.SETUP || needsSetup -> listOf(HomeRoute, SetupRoute)
            else -> listOf(HomeRoute)
        }
        setContent {
            KlartextTheme {
                Surface { KlartextNav(start) }
            }
        }
    }
}

@Composable
private fun KlartextNav(start: List<NavKey>) {
    val backStack = rememberNavBackStack(*start.toTypedArray())
    fun open(route: NavKey) {
        if (backStack.lastOrNull() != route) backStack.add(route)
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
        entryProvider = entryProvider {
            entry<HomeRoute> {
                HomeScreen(onOpen = { ziel ->
                    when (ziel) {
                        HomeZiel.SETUP -> open(SetupRoute)
                        HomeZiel.MODEL -> open(ModelRoute)
                        HomeZiel.APP_MODES -> open(AppModesRoute)
                        HomeZiel.DICTIONARY -> open(DictionaryRoute)
                        HomeZiel.PROVIDER -> open(ProviderRoute)
                        HomeZiel.CRASH -> Unit // shown as a dialog on the overview
                    }
                })
            }
            entry<ModelRoute> { ModelScreen(onUp = ::up) }
            entry<SetupRoute> { SetupScreen(onUp = ::up, onModel = { open(ModelRoute) }, onProvider = { open(ProviderRoute) }) }
            entry<DictionaryRoute> { DictionaryScreen(onUp = ::up) }
            entry<AppModesRoute> { AppModesScreen(onUp = ::up, onAppHinzufuegen = { open(AppPickerRoute) }) }
            entry<AppPickerRoute> { AppPickerScreen(onUp = ::up) }
            entry<ProviderRoute> { ProviderScreen(onUp = ::up) }
        },
    )
}
