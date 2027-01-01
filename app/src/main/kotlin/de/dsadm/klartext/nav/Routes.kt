package de.dsadm.klartext.nav

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute : NavKey
@Serializable data object ModelRoute : NavKey
@Serializable data object DictionaryRoute : NavKey
@Serializable data object OwnModesRoute : NavKey
/** [id] null: a new mode. */
@Serializable data class ModeEditRoute(val id: String?) : NavKey
@Serializable data object AppModesRoute : NavKey
@Serializable data object AppPickerRoute : NavKey
@Serializable data object SetupRoute : NavKey
@Serializable data object ProviderRoute : NavKey
@Serializable data object HistoryRoute : NavKey
@Serializable data object KeptDictationsRoute : NavKey
@Serializable data object LaborRoute : NavKey
@Serializable data object MeetingsRoute : NavKey
@Serializable data class MeetingRoute(val id: String) : NavKey
