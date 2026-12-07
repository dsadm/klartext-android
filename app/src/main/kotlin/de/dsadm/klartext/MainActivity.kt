package de.dsadm.klartext

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dagger.hilt.android.AndroidEntryPoint
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.nav.HomeRoute
import de.dsadm.klartext.nav.ModelRoute
import de.dsadm.klartext.stt.model.ModelStore
import de.dsadm.klartext.ui.common.modelStatusText
import de.dsadm.klartext.ui.home.HomeInhalt
import de.dsadm.klartext.ui.home.HomeRow
import de.dsadm.klartext.ui.model.ModelScreen
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var modelStore: ModelStore

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            KlartextTheme {
                Surface { KlartextNav(modelStore) }
            }
        }
    }
}

@Composable
private fun KlartextNav(modelStore: ModelStore) {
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
                val modelStatus by modelStore.status.collectAsStateWithLifecycle()
                HomeInhalt(
                    rows = listOf(
                        HomeRow("model", stringResource(R.string.model_title), modelStatusText(modelStatus)) { open(ModelRoute) },
                    ),
                    contentPadding = WindowInsets.safeDrawing.asPaddingValues(),
                )
            }
            entry<ModelRoute> { ModelScreen(onUp = ::up) }
        },
    )
}
