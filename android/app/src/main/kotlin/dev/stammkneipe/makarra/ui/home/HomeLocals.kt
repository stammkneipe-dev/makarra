package dev.stammkneipe.makarra.ui.home

import androidx.compose.runtime.staticCompositionLocalOf
import dev.stammkneipe.makarra.model.HomeEquipment

/**
 * "Meine Ausstattung", provided once at the app root from [EquipmentStore] like
 * [dev.stammkneipe.makarra.ui.exercises.LocalGymEquipment]. The default (gym) filters nothing.
 */
val LocalHomeEquipment = staticCompositionLocalOf { HomeEquipment() }
