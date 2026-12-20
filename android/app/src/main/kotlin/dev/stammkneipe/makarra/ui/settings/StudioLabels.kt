package dev.stammkneipe.makarra.ui.settings

import androidx.annotation.StringRes
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.EquipmentGroup
import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.group

@StringRes
fun EquipmentGroup.label(): Int =
    when (this) {
        EquipmentGroup.FreeWeights -> R.string.gym_group_free
        EquipmentGroup.BenchesRacks -> R.string.gym_group_benches
        EquipmentGroup.Bodyweight -> R.string.gym_group_body
        EquipmentGroup.Cables -> R.string.gym_group_cables
        EquipmentGroup.Machines -> R.string.gym_group_machines
        EquipmentGroup.Misc -> R.string.gym_group_misc
    }

@StringRes
fun EquipmentId.label(): Int =
    when (group()) {
        EquipmentGroup.FreeWeights -> freeLabel()
        EquipmentGroup.BenchesRacks -> benchLabel()
        EquipmentGroup.Bodyweight -> bodyLabel()
        EquipmentGroup.Cables -> cableLabel()
        EquipmentGroup.Machines -> machineLabel()
        EquipmentGroup.Misc -> miscLabel()
    }

@StringRes
private fun EquipmentId.freeLabel(): Int =
    when (this) {
        EquipmentId.Dumbbells -> R.string.gym_eq_dumbbells
        EquipmentId.Kettlebells -> R.string.gym_eq_kettlebells
        EquipmentId.Barbell -> R.string.gym_eq_barbell
        EquipmentId.EzBar -> R.string.gym_eq_ez_bar
        EquipmentId.TrapBar -> R.string.gym_eq_trap_bar
        else -> R.string.gym_eq_bands
    }

@StringRes
private fun EquipmentId.benchLabel(): Int =
    when (this) {
        EquipmentId.AdjustableBench -> R.string.gym_eq_adjustable_bench
        EquipmentId.FlatBench -> R.string.gym_eq_flat_bench
        EquipmentId.DeclineBench -> R.string.gym_eq_decline_bench
        EquipmentId.BenchPressRack -> R.string.gym_eq_bench_press_rack
        EquipmentId.InclineBenchPressRack -> R.string.gym_eq_incline_rack
        EquipmentId.DeclineBenchPressRack -> R.string.gym_eq_decline_rack
        EquipmentId.SquatRack -> R.string.gym_eq_squat_rack
        else -> R.string.gym_eq_preacher_bench
    }

@StringRes
private fun EquipmentId.bodyLabel(): Int =
    when (this) {
        EquipmentId.PullUpBar -> R.string.gym_eq_pull_up_bar
        EquipmentId.DipBars -> R.string.gym_eq_dip_bars
        EquipmentId.CaptainsChair -> R.string.gym_eq_captains_chair
        else -> R.string.gym_eq_roman_chair
    }

@StringRes
private fun EquipmentId.cableLabel(): Int =
    when (this) {
        EquipmentId.LatPulldown -> R.string.gym_eq_lat_pulldown
        EquipmentId.Cable -> R.string.gym_eq_cable
        EquipmentId.CableCrossover -> R.string.gym_eq_cable_crossover
        else -> R.string.gym_eq_cable_row
    }

@StringRes
private fun EquipmentId.machineLabel(): Int =
    when (this) {
        EquipmentId.Butterfly -> R.string.gym_eq_butterfly
        EquipmentId.ReverseButterfly -> R.string.gym_eq_reverse_butterfly
        EquipmentId.LegExtension -> R.string.gym_eq_leg_extension
        EquipmentId.LegCurl -> R.string.gym_eq_leg_curl
        EquipmentId.LegPress -> R.string.gym_eq_leg_press
        EquipmentId.ChestPress -> R.string.gym_eq_chest_press
        EquipmentId.SmithMachine -> R.string.gym_eq_smith_machine
        else -> R.string.gym_eq_other_machines
    }

@StringRes
private fun EquipmentId.miscLabel(): Int =
    when (this) {
        EquipmentId.ExerciseBall -> R.string.gym_eq_exercise_ball
        EquipmentId.BosuBall -> R.string.gym_eq_bosu_ball
        EquipmentId.AbWheel -> R.string.gym_eq_ab_wheel
        EquipmentId.Sled -> R.string.gym_eq_sled
        EquipmentId.BattleRopes -> R.string.gym_eq_battle_ropes
        else -> R.string.gym_eq_suspension_trainer
    }
