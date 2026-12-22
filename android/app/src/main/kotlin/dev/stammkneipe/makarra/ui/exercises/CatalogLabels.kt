package dev.stammkneipe.makarra.ui.exercises

import androidx.annotation.StringRes
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.Muscle

@StringRes
fun Muscle.label(): Int =
    when (this) {
        Muscle.Chest -> R.string.catalog_muscle_chest
        Muscle.Back -> R.string.catalog_muscle_back
        Muscle.Shoulders -> R.string.catalog_muscle_shoulders
        Muscle.Biceps -> R.string.catalog_muscle_biceps
        Muscle.Triceps -> R.string.catalog_muscle_triceps
        Muscle.Forearms -> R.string.catalog_muscle_forearms
        Muscle.Quads -> R.string.catalog_muscle_quads
        Muscle.Hamstrings -> R.string.catalog_muscle_hamstrings
        Muscle.Glutes -> R.string.catalog_muscle_glutes
        Muscle.Calves -> R.string.catalog_muscle_calves
        Muscle.Abs -> R.string.catalog_muscle_abs
    }

@StringRes
fun ExerciseEquipment?.label(): Int =
    when (this) {
        null -> R.string.catalog_equipment_none
        ExerciseEquipment.Barbell -> R.string.catalog_equipment_barbell
        ExerciseEquipment.Dumbbell -> R.string.catalog_equipment_dumbbell
        ExerciseEquipment.Kettlebell -> R.string.catalog_equipment_kettlebell
        ExerciseEquipment.Cable -> R.string.catalog_equipment_cable
        ExerciseEquipment.Machine -> R.string.catalog_equipment_machine
        ExerciseEquipment.Bodyweight -> R.string.catalog_equipment_bodyweight
        ExerciseEquipment.Band -> R.string.catalog_equipment_band
        ExerciseEquipment.Other -> R.string.catalog_equipment_other
    }

/** #436: the equipment filter shows the bodyweight option as "Ohne Geräte". */
@StringRes
fun ExerciseEquipment.filterLabel(): Int =
    when (this) {
        ExerciseEquipment.Bodyweight -> R.string.catalog_filter_no_equipment
        else -> label()
    }

@StringRes
fun ExerciseMeasure.label(): Int =
    when (this) {
        ExerciseMeasure.Reps -> R.string.catalog_measure_reps
        ExerciseMeasure.Time -> R.string.catalog_measure_time
    }

@StringRes
fun EditorKind.label(): Int =
    when (this) {
        EditorKind.Strength -> R.string.catalog_kind_strength
        EditorKind.Cardio -> R.string.catalog_kind_cardio
    }
