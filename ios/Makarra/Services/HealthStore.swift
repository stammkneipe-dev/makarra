import Foundation
import HealthKit

/// What the app shares with Apple Health. Each scope is asked for where it is used: workouts in the
/// Rad tab, body mass in the Gewicht tab, never at launch.
enum HealthScope: String, CaseIterable, Sendable {
    /// Cycling and swimming workouts in, strength workouts out.
    case workouts
    /// Body mass in and out.
    case bodyMass

    /// When Henry connected the scope, as seconds since 1970; 0 means not connected.
    var connectedKey: String { "health.\(rawValue).connectedAt" }
    var anchorKey: String { "health.\(rawValue).anchor" }
    /// The verified account identity that granted consent for this scope (#1).
    var ownerKey: String { "health.\(rawValue).owner" }
    /// The id of the running import gate, replaced on disconnect or account change (#35).
    var gateKey: String { "health.\(rawValue).gate" }
    var generationKey: String { "health.\(rawValue).generation" }
    /// Swims run their own anchored query beside the rides of `workouts`.
    static let swimAnchorKey = "health.workouts.swimAnchor"
}

/// What iOS reports about this app's permission to *write* one scope. Read access is never
/// reported: a denied read just returns nothing, so the app cannot know it.
enum HealthWriteStatus: Sendable, Equatable {
    /// The user has not decided on this type yet; the next `requestAccess` shows the sheet.
    case notAsked
    /// The user allowed writing this type.
    case allowed
    /// The user denied writing this type. Only the Health app can change it.
    case denied

    init(_ status: HKAuthorizationStatus) {
        switch status {
        case .sharingAuthorized: self = .allowed
        case .sharingDenied: self = .denied
        case .notDetermined: self = .notAsked
        @unknown default: self = .notAsked
        }
    }
}

/// Where a swim took place, from `HKMetadataKeySwimmingLocationType`.
enum SwimLocation: Sendable, Equatable {
    case pool
    case openWater
    case unknown
}

struct HealthRide: Sendable, Equatable {
    let id: UUID
    let start: Date
    let end: Date
    /// Active duration from `HKWorkout.duration`, without pauses; nil falls back to `end - start`.
    let duration: TimeInterval
    let distanceKm: Double?
    let kcal: Double?
    let sourceName: String
    let fromThisApp: Bool

    init(
        id: UUID,
        start: Date,
        end: Date,
        duration: TimeInterval? = nil,
        distanceKm: Double?,
        kcal: Double?,
        sourceName: String,
        fromThisApp: Bool
    ) {
        self.id = id
        self.start = start
        self.end = end
        self.duration = max(0, duration ?? end.timeIntervalSince(start))
        self.distanceKm = distanceKm
        self.kcal = kcal
        self.sourceName = sourceName
        self.fromThisApp = fromThisApp
    }
}

struct HealthSwim: Sendable, Equatable {
    let id: UUID
    let start: Date
    let end: Date
    /// Active duration from `HKWorkout.duration`, without pauses; nil falls back to `end - start`.
    let duration: TimeInterval
    let distanceM: Double?
    let kcal: Double?
    /// `HKMetadataKeyLapLength` in meters, when the recording app set it.
    let lapLengthM: Double?
    let location: SwimLocation
    let sourceName: String
    let fromThisApp: Bool

    init(
        id: UUID,
        start: Date,
        end: Date,
        duration: TimeInterval? = nil,
        distanceM: Double?,
        kcal: Double?,
        lapLengthM: Double?,
        location: SwimLocation,
        sourceName: String,
        fromThisApp: Bool
    ) {
        self.id = id
        self.start = start
        self.end = end
        self.duration = max(0, duration ?? end.timeIntervalSince(start))
        self.distanceM = distanceM
        self.kcal = kcal
        self.lapLengthM = lapLengthM
        self.location = location
        self.sourceName = sourceName
        self.fromThisApp = fromThisApp
    }
}

struct HealthWeight: Sendable, Equatable {
    let id: UUID
    let measuredAt: Date
    let kg: Double
    let fromThisApp: Bool
}

/// A read failed in a way the sync can tell apart from a temporary error. An anchor this version
/// cannot decode is dropped and the query restarted without it, so the stored bytes never wedge
/// the import forever.
enum HealthStoreError: Error, Sendable, Equatable {
    case invalidAnchor
}

/// One anchored query result. `anchor` is opaque; passing it back returns only newer samples.
struct HealthBatch<Item: Sendable>: Sendable {
    let items: [Item]
    let anchor: Data
}

/// Apple Health behind a seam, so tests run against a fake. HealthKit types stay in this file.
protocol HealthStore: Sendable {
    var isAvailable: Bool { get }
    func requestAccess(_ scope: HealthScope) async -> Bool
    /// One sheet for several scopes; iOS still lets the user toggle each type. True when the
    /// request completed, which says nothing about read access.
    func requestAccess(_ scopes: Set<HealthScope>) async -> Bool
    /// Write access as iOS reports it; reading is never reported.
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide>
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim>
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight>
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws
    func saveWeight(kg: Double, at date: Date) async throws
}

extension HealthStore {
    /// Fakes ask one scope after the other; `SystemHealthStore` asks all in one HealthKit call.
    func requestAccess(_ scopes: Set<HealthScope>) async -> Bool {
        var completed = !scopes.isEmpty
        for scope in HealthScope.allCases where scopes.contains(scope) {
            if !(await requestAccess(scope)) { completed = false }
        }
        return completed
    }
}

#if MAKARRA_DEVICE_TEST_HOST
/// Device test host: demo/in-memory only. Reports HealthKit as available so the settings UI
/// renders its rows, but every HealthKit read, write, and authorization call is denied or a no-op.
struct SystemHealthStore: HealthStore {
    var isAvailable: Bool { true }

    func requestAccess(_ scope: HealthScope) async -> Bool { false }

    func requestAccess(_ scopes: Set<HealthScope>) async -> Bool { false }

    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { .notAsked }

    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> {
        HealthBatch(items: [], anchor: Data())
    }

    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> {
        HealthBatch(items: [], anchor: Data())
    }

    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> {
        HealthBatch(items: [], anchor: Data())
    }

    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws {}

    func saveWeight(kg: Double, at date: Date) async throws {}
}
#else
struct SystemHealthStore: HealthStore {
    private let store = HKHealthStore()

    var isAvailable: Bool { HKHealthStore.isHealthDataAvailable() }

    func requestAccess(_ scope: HealthScope) async -> Bool {
        await requestAccess([scope])
    }

    /// One `requestAuthorization` for every scope. Two calls back to back showed a second sheet
    /// while the first was still closing, and users reported a spinner after "Erlauben".
    func requestAccess(_ scopes: Set<HealthScope>) async -> Bool {
        guard isAvailable, !scopes.isEmpty else { return false }
        let share: Set<HKSampleType> = Set(scopes.map(Self.shareType))
        // Swim distance is read from the workout's statistics, never written.
        let extraReads: Set<HKObjectType> = scopes.contains(.workouts) ? [HKQuantityType(.distanceSwimming)] : []
        let read = Set(share.map { (type) -> HKObjectType in type }).union(extraReads)
        let store = store
        let completed = await TaskTimeout.completed(timeout: Self.requestTimeout) {
            try await store.requestAuthorization(toShare: share, read: read)
        }
        // A lost callback after the user allowed: the share decision is still readable.
        return completed || scopes.allSatisfy { writeStatus($0) == .allowed }
    }

    private static func shareType(_ scope: HealthScope) -> HKSampleType {
        switch scope {
        case .workouts: HKObjectType.workoutType()
        case .bodyMass: HKQuantityType(.bodyMass)
        }
    }

    /// Long enough for a person reading the sheet, short enough that a lost HealthKit callback
    /// never leaves the app on a spinner. The Einführung offers a retry after it, gives up 30 s
    /// after the app is active again (`FirstRunModel.activeGrace`), and can always be skipped.
    static let requestTimeout: Duration = .seconds(120)

    /// The share types of `requestAccess` are the ones this reports on: strength workouts and
    /// body mass. iOS shows its sheet only for types not decided yet, so `.denied` stays until the
    /// user changes it in the Health app.
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus {
        guard isAvailable else { return .notAsked }
        let type: HKObjectType = switch scope {
        case .workouts: HKObjectType.workoutType()
        case .bodyMass: HKQuantityType(.bodyMass)
        }
        return HealthWriteStatus(store.authorizationStatus(for: type))
    }

    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> {
        let predicate = NSCompoundPredicate(andPredicateWithSubpredicates: [
            HKQuery.predicateForWorkouts(with: .cycling),
            HKQuery.predicateForSamples(withStart: since, end: nil, options: .strictStartDate),
        ])
        let query = HKAnchoredObjectQueryDescriptor(predicates: [.workout(predicate)], anchor: try Self.decode(anchor))
        let result = try await query.result(for: store)
        let distance = HKQuantityType(.distanceCycling)
        let energy = HKQuantityType(.activeEnergyBurned)
        let rides = result.addedSamples.map { workout in
            HealthRide(
                id: workout.uuid,
                start: workout.startDate,
                end: workout.endDate,
                duration: workout.duration,
                distanceKm: workout.statistics(for: distance)?.sumQuantity()?.doubleValue(for: .meterUnit(with: .kilo)),
                kcal: workout.statistics(for: energy)?.sumQuantity()?.doubleValue(for: .kilocalorie()),
                sourceName: workout.sourceRevision.source.name,
                fromThisApp: Self.isOwn(workout)
            )
        }
        return HealthBatch(items: rides, anchor: try Self.encode(result.newAnchor))
    }

    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> {
        let predicate = NSCompoundPredicate(andPredicateWithSubpredicates: [
            HKQuery.predicateForWorkouts(with: .swimming),
            HKQuery.predicateForSamples(withStart: since, end: nil, options: .strictStartDate),
        ])
        let query = HKAnchoredObjectQueryDescriptor(predicates: [.workout(predicate)], anchor: try Self.decode(anchor))
        let result = try await query.result(for: store)
        let distance = HKQuantityType(.distanceSwimming)
        let energy = HKQuantityType(.activeEnergyBurned)
        let swims = result.addedSamples.map { workout in
            HealthSwim(
                id: workout.uuid,
                start: workout.startDate,
                end: workout.endDate,
                duration: workout.duration,
                distanceM: workout.statistics(for: distance)?.sumQuantity()?.doubleValue(for: .meter()),
                kcal: workout.statistics(for: energy)?.sumQuantity()?.doubleValue(for: .kilocalorie()),
                lapLengthM: (workout.metadata?[HKMetadataKeyLapLength] as? HKQuantity)?.doubleValue(for: .meter()),
                location: Self.location(workout.metadata?[HKMetadataKeySwimmingLocationType] as? NSNumber),
                sourceName: workout.sourceRevision.source.name,
                fromThisApp: Self.isOwn(workout)
            )
        }
        return HealthBatch(items: swims, anchor: try Self.encode(result.newAnchor))
    }

    private static func location(_ raw: NSNumber?) -> SwimLocation {
        switch raw.flatMap({ HKWorkoutSwimmingLocationType(rawValue: $0.intValue) }) {
        case .pool: .pool
        case .openWater: .openWater
        default: .unknown
        }
    }

    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> {
        let predicate = HKQuery.predicateForSamples(withStart: since, end: nil, options: .strictStartDate)
        let query = HKAnchoredObjectQueryDescriptor(
            predicates: [.quantitySample(type: HKQuantityType(.bodyMass), predicate: predicate)],
            anchor: try Self.decode(anchor)
        )
        let result = try await query.result(for: store)
        let weights = result.addedSamples.map { sample in
            HealthWeight(
                id: sample.uuid,
                measuredAt: sample.startDate,
                kg: sample.quantity.doubleValue(for: .gramUnit(with: .kilo)),
                fromThisApp: Self.isOwn(sample)
            )
        }
        return HealthBatch(items: weights, anchor: try Self.encode(result.newAnchor))
    }

    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws {
        let configuration = HKWorkoutConfiguration()
        configuration.activityType = .traditionalStrengthTraining
        let builder = HKWorkoutBuilder(healthStore: store, configuration: configuration, device: .local())
        try await builder.beginCollection(at: start)
        try await builder.endCollection(at: end)
        try await builder.addMetadata(WorkoutMetadata.sync(syncIdentifier, version: WorkoutSyncVersion.phone))
        _ = try await builder.finishWorkout()
    }

    func saveWeight(kg: Double, at date: Date) async throws {
        let quantity = HKQuantity(unit: .gramUnit(with: .kilo), doubleValue: kg)
        try await store.save(HKQuantitySample(type: HKQuantityType(.bodyMass), quantity: quantity, start: date, end: date))
    }

    private static func isOwn(_ sample: HKSample) -> Bool {
        let source = sample.sourceRevision.source.bundleIdentifier
        return source == AppIdentifiers.app || source == AppIdentifiers.watchApp
    }

    private static func decode(_ data: Data?) throws -> HKQueryAnchor? {
        guard let data else { return nil }
        do {
            guard let anchor = try NSKeyedUnarchiver.unarchivedObject(ofClass: HKQueryAnchor.self, from: data) else {
                throw HealthStoreError.invalidAnchor
            }
            return anchor
        } catch {
            throw HealthStoreError.invalidAnchor
        }
    }

    private static func encode(_ anchor: HKQueryAnchor) throws -> Data {
        try NSKeyedArchiver.archivedData(withRootObject: anchor, requiringSecureCoding: true)
    }
}
#endif
