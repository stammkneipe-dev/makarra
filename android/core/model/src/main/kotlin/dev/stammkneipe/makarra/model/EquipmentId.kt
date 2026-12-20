package dev.stammkneipe.makarra.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Detailed gym equipment (ADR-038). Ids are stable; unknown ones are skipped, never renamed. */
@Serializable
enum class EquipmentId {
    @SerialName("dumbbells")
    Dumbbells,

    @SerialName("kettlebells")
    Kettlebells,

    @SerialName("barbell")
    Barbell,

    @SerialName("ez_bar")
    EzBar,

    @SerialName("trap_bar")
    TrapBar,

    @SerialName("bands")
    Bands,

    @SerialName("adjustable_bench")
    AdjustableBench,

    @SerialName("flat_bench")
    FlatBench,

    @SerialName("decline_bench")
    DeclineBench,

    @SerialName("bench_press_rack")
    BenchPressRack,

    @SerialName("incline_bench_press_rack")
    InclineBenchPressRack,

    @SerialName("decline_bench_press_rack")
    DeclineBenchPressRack,

    @SerialName("squat_rack")
    SquatRack,

    @SerialName("preacher_bench")
    PreacherBench,

    @SerialName("pull_up_bar")
    PullUpBar,

    @SerialName("dip_bars")
    DipBars,

    @SerialName("captains_chair")
    CaptainsChair,

    @SerialName("roman_chair")
    RomanChair,

    @SerialName("lat_pulldown")
    LatPulldown,

    @SerialName("cable")
    Cable,

    @SerialName("cable_crossover")
    CableCrossover,

    @SerialName("cable_row")
    CableRow,

    @SerialName("butterfly")
    Butterfly,

    @SerialName("reverse_butterfly")
    ReverseButterfly,

    @SerialName("leg_extension")
    LegExtension,

    @SerialName("leg_curl")
    LegCurl,

    @SerialName("leg_press")
    LegPress,

    @SerialName("chest_press")
    ChestPress,

    @SerialName("smith_machine")
    SmithMachine,

    @SerialName("other_machines")
    OtherMachines,

    @SerialName("exercise_ball")
    ExerciseBall,

    @SerialName("bosu_ball")
    BosuBall,

    @SerialName("ab_wheel")
    AbWheel,

    @SerialName("sled")
    Sled,

    @SerialName("battle_ropes")
    BattleRopes,

    @SerialName("suspension_trainer")
    SuspensionTrainer,
}

/** The six groups of [EquipmentId], in the order the Studio screen shows them. */
enum class EquipmentGroup {
    FreeWeights,
    BenchesRacks,
    Bodyweight,
    Cables,
    Machines,
    Misc,
}

/** Ids this build knows; one a newer server adds is skipped, like coarse equipment. */
@OptIn(ExperimentalSerializationApi::class)
object KnownEquipmentIdList : KSerializer<List<EquipmentId>> {
    private val element = EquipmentId.serializer()

    override val descriptor: SerialDescriptor = ListSerializer(element).descriptor

    override fun deserialize(decoder: Decoder): List<EquipmentId> {
        val known = mutableListOf<EquipmentId>()
        val composite = decoder.beginStructure(descriptor)
        while (true) {
            val index = composite.decodeElementIndex(descriptor)
            if (index == CompositeDecoder.DECODE_DONE) break
            val raw = composite.decodeStringElement(descriptor, index)
            val elementIndex = element.descriptor.getElementIndex(raw)
            if (elementIndex != CompositeDecoder.UNKNOWN_NAME) known += EquipmentId.entries[elementIndex]
        }
        composite.endStructure(descriptor)
        return known
    }

    override fun serialize(
        encoder: Encoder,
        value: List<EquipmentId>,
    ) = ListSerializer(element).serialize(encoder, value)
}

/** Canonical order, no duplicates, as the Worker stores `equipment_detail`. */
fun canonicalEquipment(ids: Collection<EquipmentId>): List<EquipmentId> = EquipmentId.entries.filter { it in ids }

fun EquipmentId.group(): EquipmentGroup =
    when (this) {
        EquipmentId.Dumbbells, EquipmentId.Kettlebells, EquipmentId.Barbell, EquipmentId.EzBar, EquipmentId.TrapBar,
        EquipmentId.Bands,
        -> EquipmentGroup.FreeWeights
        EquipmentId.AdjustableBench, EquipmentId.FlatBench, EquipmentId.DeclineBench, EquipmentId.BenchPressRack,
        EquipmentId.InclineBenchPressRack, EquipmentId.DeclineBenchPressRack, EquipmentId.SquatRack,
        EquipmentId.PreacherBench,
        -> EquipmentGroup.BenchesRacks
        EquipmentId.PullUpBar, EquipmentId.DipBars, EquipmentId.CaptainsChair, EquipmentId.RomanChair,
        -> EquipmentGroup.Bodyweight
        EquipmentId.LatPulldown, EquipmentId.Cable, EquipmentId.CableCrossover, EquipmentId.CableRow,
        -> EquipmentGroup.Cables
        EquipmentId.Butterfly, EquipmentId.ReverseButterfly, EquipmentId.LegExtension, EquipmentId.LegCurl,
        EquipmentId.LegPress, EquipmentId.ChestPress, EquipmentId.SmithMachine, EquipmentId.OtherMachines,
        -> EquipmentGroup.Machines
        EquipmentId.ExerciseBall, EquipmentId.BosuBall, EquipmentId.AbWheel, EquipmentId.Sled, EquipmentId.BattleRopes,
        EquipmentId.SuspensionTrainer,
        -> EquipmentGroup.Misc
    }
