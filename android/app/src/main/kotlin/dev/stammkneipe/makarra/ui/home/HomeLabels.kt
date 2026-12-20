package dev.stammkneipe.makarra.ui.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.HomeItem
import dev.stammkneipe.makarra.model.WorkoutCategory
import dev.stammkneipe.makarra.ui.exercises.label

/** The app-owned section title of a category (ADR-037: the server sends ids only). */
@StringRes
fun WorkoutCategory.label(): Int =
    when (this) {
        WorkoutCategory.Gym -> R.string.home_category_gym
        WorkoutCategory.Home -> R.string.home_category_home
        WorkoutCategory.Dumbbells -> R.string.home_category_dumbbells
        WorkoutCategory.FullBody -> R.string.home_category_full_body
        WorkoutCategory.UpperBody -> R.string.home_category_upper_body
        WorkoutCategory.LowerBody -> R.string.home_category_lower_body
        WorkoutCategory.Core -> R.string.home_category_core
        WorkoutCategory.Mobility -> R.string.home_category_mobility
    }

@StringRes
fun HomeItem.label(): Int =
    when (this) {
        HomeItem.Band -> R.string.home_equipment_band
        HomeItem.Kettlebell -> R.string.home_equipment_kettlebell
        HomeItem.Dumbbells -> R.string.home_equipment_dumbbells
    }

/** "ca. 15 min · Ohne Geräte" or "… · Braucht: Band"; [minutes] null leaves the duration out. */
@Composable
fun workoutBadge(
    minutes: Int?,
    requires: List<ExerciseEquipment>,
): String {
    val needs = requires.filter { it != ExerciseEquipment.Bodyweight }
    val names = needs.map { stringResource(it.label()) }
    val equipment =
        if (needs.isEmpty()) {
            stringResource(R.string.home_requires_none)
        } else {
            stringResource(R.string.home_requires, names.joinToString(", "))
        }
    return listOfNotNull(minutes?.let { stringResource(R.string.home_minutes, it) }, equipment).joinToString(" · ")
}
