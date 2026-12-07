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
import de.dsadm.klartext.nav.AppModesRoute
import de.dsadm.klartext.nav.AppPickerRoute
import de.dsadm.klartext.nav.DictionaryRoute
import de.dsadm.klartext.ui.appmodes.AppModesScreen
import de.dsadm.klartext.ui.appmodes.AppPickerScreen
import de.dsadm.klartext.nav.HomeRoute
import de.dsadm.klartext.nav.ModelRoute
import de.dsadm.klartext.ui.dictionary.DictionaryScreen
import de.dsadm.klartext.ui.home.HomeScreen
import de.dsadm.klartext.ui.home.HomeZiel
import de.dsadm.klartext.ui.model.ModelScreen

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            KlartextTheme {
                Surface { KlartextNav() }
            }
        }
    }
}

@Composable
private fun KlartextNav() {
    val backStack = rememberNavBackStack(HomeRoute)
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
                        HomeZiel.MODEL -> open(ModelRoute)
                        HomeZiel.APP_MODES -> open(AppModesRoute)
                        HomeZiel.DICTIONARY -> open(DictionaryRoute)
                    }
                })
            }
            entry<ModelRoute> { ModelScreen(onUp = ::up) }
            entry<DictionaryRoute> { DictionaryScreen(onUp = ::up) }
            entry<AppModesRoute> { AppModesScreen(onUp = ::up, onAppHinzufuegen = { open(AppPickerRoute) }) }
            entry<AppPickerRoute> { AppPickerScreen(onUp = ::up) }
        },
    )
}
