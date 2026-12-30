import Foundation

/// Detailed gym equipment (ADR-038). Ids match `src/domain/equipment.ts` and are never renamed.
/// An id this app does not know is skipped, not fatal.
enum EquipmentId: String, Codable, Sendable, CaseIterable {
    case dumbbells, kettlebells, barbell, ezBar = "ez_bar", trapBar = "trap_bar", bands
    case adjustableBench = "adjustable_bench", flatBench = "flat_bench", declineBench = "decline_bench"
    case benchPressRack = "bench_press_rack", inclineBenchPressRack = "incline_bench_press_rack"
    case declineBenchPressRack = "decline_bench_press_rack", squatRack = "squat_rack", preacherBench = "preacher_bench"
    case pullUpBar = "pull_up_bar", dipBars = "dip_bars", captainsChair = "captains_chair", romanChair = "roman_chair"
    case latPulldown = "lat_pulldown", cable, cableCrossover = "cable_crossover", cableRow = "cable_row"
    case butterfly, reverseButterfly = "reverse_butterfly", legExtension = "leg_extension", legCurl = "leg_curl"
    case legPress = "leg_press", chestPress = "chest_press", smithMachine = "smith_machine", otherMachines = "other_machines"
    case exerciseBall = "exercise_ball", bosuBall = "bosu_ball", abWheel = "ab_wheel", sled, battleRopes = "battle_ropes"
    case suspensionTrainer = "suspension_trainer"

    var group: EquipmentGroup {
        switch self {
        case .dumbbells, .kettlebells, .barbell, .ezBar, .trapBar, .bands: .freeWeights
        case .adjustableBench, .flatBench, .declineBench, .benchPressRack, .inclineBenchPressRack,
             .declineBenchPressRack, .squatRack, .preacherBench: .benchesRacks
        case .pullUpBar, .dipBars, .captainsChair, .romanChair: .bodyweight
        case .latPulldown, .cable, .cableCrossover, .cableRow: .cables
        case .butterfly, .reverseButterfly, .legExtension, .legCurl, .legPress, .chestPress, .smithMachine, .otherMachines: .machines
        case .exerciseBall, .bosuBall, .abWheel, .sled, .battleRopes, .suspensionTrainer: .misc
        }
    }

    /// Barbells stay on the plate screen (ADR-029). Benches, bands and bodyweight have no load ladder.
    var takesRanges: Bool { !WeightDefaults.ranges(for: self).isEmpty }

    var label: LocalizedStringResource {
        switch self {
        case .dumbbells: LocalizedStringResource("equipment.detail.dumbbells", defaultValue: "Kurzhanteln")
        case .kettlebells: LocalizedStringResource("equipment.detail.kettlebells", defaultValue: "Kettlebells")
        case .barbell: LocalizedStringResource("equipment.detail.barbell", defaultValue: "Langhantel")
        case .ezBar: LocalizedStringResource("equipment.detail.ez_bar", defaultValue: "SZ-Stange")
        case .trapBar: LocalizedStringResource("equipment.detail.trap_bar", defaultValue: "Trap Bar")
        case .bands: LocalizedStringResource("equipment.detail.bands", defaultValue: "Bänder")
        case .adjustableBench: LocalizedStringResource("equipment.detail.adjustable_bench", defaultValue: "Verstellbare Bank")
        case .flatBench: LocalizedStringResource("equipment.detail.flat_bench", defaultValue: "Flachbank")
        case .declineBench: LocalizedStringResource("equipment.detail.decline_bench", defaultValue: "Negativbank")
        case .benchPressRack: LocalizedStringResource("equipment.detail.bench_press_rack", defaultValue: "Bankdrückrack")
        case .inclineBenchPressRack: LocalizedStringResource("equipment.detail.incline_bench_press_rack", defaultValue: "Schrägbankdrückrack")
        case .declineBenchPressRack: LocalizedStringResource("equipment.detail.decline_bench_press_rack", defaultValue: "Negativbankdrückrack")
        case .squatRack: LocalizedStringResource("equipment.detail.squat_rack", defaultValue: "Kniebeugenrack")
        case .preacherBench: LocalizedStringResource("equipment.detail.preacher_bench", defaultValue: "Scott-Bank")
        case .pullUpBar: LocalizedStringResource("equipment.detail.pull_up_bar", defaultValue: "Klimmzugstange")
        case .dipBars: LocalizedStringResource("equipment.detail.dip_bars", defaultValue: "Dip-Barren")
        case .captainsChair: LocalizedStringResource("equipment.detail.captains_chair", defaultValue: "Kapitänsstuhl")
        case .romanChair: LocalizedStringResource("equipment.detail.roman_chair", defaultValue: "Römische Bank")
        case .latPulldown: LocalizedStringResource("equipment.detail.lat_pulldown", defaultValue: "Latzug")
        case .cable: LocalizedStringResource("equipment.detail.cable", defaultValue: "Kabelzug")
        case .cableCrossover: LocalizedStringResource("equipment.detail.cable_crossover", defaultValue: "Kabelkreuz")
        case .cableRow: LocalizedStringResource("equipment.detail.cable_row", defaultValue: "Kabelrudern")
        case .butterfly: LocalizedStringResource("equipment.detail.butterfly", defaultValue: "Butterfly")
        case .reverseButterfly: LocalizedStringResource("equipment.detail.reverse_butterfly", defaultValue: "Reverse Butterfly")
        case .legExtension: LocalizedStringResource("equipment.detail.leg_extension", defaultValue: "Beinstrecker")
        case .legCurl: LocalizedStringResource("equipment.detail.leg_curl", defaultValue: "Beinbeuger")
        case .legPress: LocalizedStringResource("equipment.detail.leg_press", defaultValue: "Beinpresse")
        case .chestPress: LocalizedStringResource("equipment.detail.chest_press", defaultValue: "Brustpresse")
        case .smithMachine: LocalizedStringResource("equipment.detail.smith_machine", defaultValue: "Smith-Maschine")
        case .otherMachines: LocalizedStringResource("equipment.detail.other_machines", defaultValue: "Andere Maschinen")
        case .exerciseBall: LocalizedStringResource("equipment.detail.exercise_ball", defaultValue: "Gymnastikball")
        case .bosuBall: LocalizedStringResource("equipment.detail.bosu_ball", defaultValue: "Bosu-Ball")
        case .abWheel: LocalizedStringResource("equipment.detail.ab_wheel", defaultValue: "Bauchroller")
        case .sled: LocalizedStringResource("equipment.detail.sled", defaultValue: "Schlitten")
        case .battleRopes: LocalizedStringResource("equipment.detail.battle_ropes", defaultValue: "Battle Ropes")
        case .suspensionTrainer: LocalizedStringResource("equipment.detail.suspension_trainer", defaultValue: "Schlingentrainer")
        }
    }
}

/// The six groups from ADR-038, in canonical order.
enum EquipmentGroup: String, Sendable, CaseIterable, Identifiable {
    case freeWeights, benchesRacks, bodyweight, cables, machines, misc

    var id: Self { self }

    var ids: [EquipmentId] { EquipmentId.allCases.filter { $0.group == self } }

    var label: LocalizedStringResource {
        switch self {
        case .freeWeights: LocalizedStringResource("equipment.group.free_weights", defaultValue: "Freie Gewichte")
        case .benchesRacks: LocalizedStringResource("equipment.group.benches_racks", defaultValue: "Bänke & Racks")
        case .bodyweight: LocalizedStringResource("equipment.group.bodyweight", defaultValue: "Körpergewicht")
        case .cables: LocalizedStringResource("equipment.group.cables", defaultValue: "Kabel")
        case .machines: LocalizedStringResource("equipment.group.machines", defaultValue: "Maschinen")
        case .misc: LocalizedStringResource("equipment.group.misc", defaultValue: "Sonstiges")
        }
    }
}

/// One load ladder: min, min + step, … up to max, in kg.
struct WeightRange: Codable, Equatable, Sendable {
    var minKg: Double
    var maxKg: Double
    var stepKg: Double

    enum CodingKeys: String, CodingKey {
        case minKg = "min_kg"
        case maxKg = "max_kg"
        case stepKg = "step_kg"
    }
}

/// Why a range cannot be saved. The Worker rejects the same bounds (ADR-038).
enum WeightRangeIssue: Equatable, Sendable {
    case kg, order, step, count
}

enum WeightRangeRules {
    static let kg = 0.0...500.0
    static let step = 0.25...100.0
    static let maxSteps = 400
    static let maxRanges = 10

    static func issue(_ range: WeightRange) -> WeightRangeIssue? {
        guard kg.contains(range.minKg), kg.contains(range.maxKg) else { return .kg }
        guard range.maxKg >= range.minKg else { return .order }
        guard step.contains(range.stepKg) else { return .step }
        guard (range.maxKg - range.minKg) / range.stepKg <= Double(maxSteps) else { return .count }
        return nil
    }

    static func message(_ issue: WeightRangeIssue) -> String {
        switch issue {
        case .kg: String(localized: "Gewicht muss zwischen 0 und 500 kg liegen.")
        case .order: String(localized: "Bis darf nicht unter Von liegen.")
        case .step: String(localized: "Der Schritt muss zwischen 0,25 und 100 kg liegen.")
        case .count: String(localized: "Ein Bereich hat höchstens 400 Schritte.")
        }
    }
}

/// Sensible ladders for a newly checked id. The user can edit every bound.
enum WeightDefaults {
    static func ranges(for id: EquipmentId) -> [WeightRange] {
        switch id {
        case .dumbbells:
            [
                WeightRange(minKg: 1, maxKg: 10, stepKg: 1),
                WeightRange(minKg: 10, maxKg: 50, stepKg: 2.5),
            ]
        case .kettlebells:
            [WeightRange(minKg: 4, maxKg: 32, stepKg: 4)]
        case .latPulldown, .cable, .cableCrossover, .cableRow,
             .butterfly, .reverseButterfly, .legExtension, .legCurl, .legPress, .chestPress, .smithMachine, .otherMachines:
            [WeightRange(minKg: 5, maxKg: 100, stepKg: 5)]
        default:
            []
        }
    }
}

/// Available loads for one equipment id; with an exercise id they win for that exercise only.
struct GymWeights: Codable, Equatable, Sendable, Identifiable {
    var equipment: EquipmentId
    var exerciseId: String?
    var ranges: [WeightRange]

    var id: String { equipment.rawValue + "\u{0}" + (exerciseId ?? "") }

    enum CodingKeys: String, CodingKey {
        case equipment
        case exerciseId = "exercise_id"
        case ranges
    }

    init(equipment: EquipmentId, exerciseId: String? = nil, ranges: [WeightRange]) {
        self.equipment = equipment
        self.exerciseId = exerciseId
        self.ranges = ranges
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let raw = try container.decode(String.self, forKey: .equipment)
        guard let equipment = EquipmentId(rawValue: raw) else {
            throw DecodingError.dataCorruptedError(forKey: .equipment, in: container, debugDescription: "unknown equipment")
        }
        self.equipment = equipment
        exerciseId = try container.decodeIfPresent(String.self, forKey: .exerciseId)
        ranges = try container.decode([WeightRange].self, forKey: .ranges)
    }
}

extension GymWeights: TaggedElement {
    typealias Tag = EquipmentId
    static var tagKey: String { "equipment" }
}

/// Allow shows an exercise here without its equipment. Deny hides it everywhere. Never both.
enum ExerciseRule: Equatable, Hashable, Sendable {
    case standard, allowed, denied

    var label: LocalizedStringResource {
        switch self {
        case .standard: LocalizedStringResource("exercise.rule.standard", defaultValue: "Standard")
        case .allowed: LocalizedStringResource("exercise.rule.allowed", defaultValue: "Erlaubt")
        case .denied: LocalizedStringResource("exercise.rule.denied", defaultValue: "Ausgeblendet")
        }
    }
}

struct ExerciseRules: Equatable, Sendable {
    var allow: [String]
    var deny: [String]

    func state(of id: String) -> ExerciseRule {
        if deny.contains(id) { return .denied }
        if allow.contains(id) { return .allowed }
        return .standard
    }

    /// Deny and allow cannot both hold an id; the Worker answers 400.
    mutating func set(_ id: String, to state: ExerciseRule) {
        allow.removeAll { $0 == id }
        deny.removeAll { $0 == id }
        switch state {
        case .allowed: allow.append(id)
        case .denied: deny.append(id)
        case .standard: break
        }
    }
}

/// `gym=active` only when a gym is configured. No gym means the old unfiltered lists.
enum GymActiveQuery {
    static func items(active: Bool) -> [URLQueryItem] {
        active ? [URLQueryItem(name: "gym", value: "active")] : []
    }

    static func items(gym: Gym?) -> [URLQueryItem] { items(active: gym != nil) }
}
