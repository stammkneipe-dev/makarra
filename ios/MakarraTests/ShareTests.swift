import Foundation
import Testing
import UIKit
@testable import Makarra

private func setJSON(_ id: String, _ number: Int, reps: Int, kg: Double, durationS: Int? = nil) -> String {
    let duration = durationS.map(String.init) ?? "null"
    return #"{"id":"\#(id)","set_number":\#(number),"reps":\#(reps),"weight_kg":\#(kg),"duration_s":\#(duration),"distance_m":null,"level":null}"#
}

private func exerciseJSON(_ id: String, _ exerciseID: String, _ name: String, position: Int, sets: [String]) -> String {
    #"{"id":"\#(id)","exercise_id":"\#(exerciseID)","exercise_name":"\#(name)","exercise_name_de":null,"position":\#(position),"notes":null,"sets":[\#(sets.joined(separator: ","))]}"#
}

private func strengthJSON(_ id: String, on day: String, exercises: [String] = []) -> String {
    #"{"id":"\#(id)","client_request_id":null,"performed_on":"\#(day)","type":"strength","notes":null,"exercises":[\#(exercises.joined(separator: ","))],"created_at":"\#(day)T18:00:00.000Z","updated_at":"\#(day)T18:00:00.000Z"}"#
}

private func strength(_ json: String) throws -> StrengthWorkout {
    guard case .strength(let workout) = try MakarraJSON.decode(Workout.self, from: Data(json.utf8)) else {
        throw CocoaError(.coderReadCorrupt)
    }
    return workout
}

/// Wednesday 2 Dec 2026: bench 3 × 10 @ 30 (900), squat 2 × 5 @ 60 (600), row 1 × 12 @ 40 (480),
/// curls 2 × 10 @ 10 (200), and a 5-minute rowing warm-up that counts as a set but carries no load.
private let workoutJSON = strengthJSON("w-now", on: "2026-12-02", exercises: [
    exerciseJSON("e0", "rowing-machine", "Rudergerät", position: 0, sets: [setJSON("c1", 1, reps: 1, kg: 0, durationS: 300)]),
    exerciseJSON("e1", "curl", "Curls", position: 1, sets: [setJSON("a1", 1, reps: 10, kg: 10), setJSON("a2", 2, reps: 10, kg: 10)]),
    exerciseJSON("e2", "bench", "Bankdrücken", position: 2, sets: [setJSON("b1", 1, reps: 10, kg: 30), setJSON("b2", 2, reps: 10, kg: 30), setJSON("b3", 3, reps: 10, kg: 30)]),
    exerciseJSON("e3", "squat", "Kniebeuge", position: 3, sets: [setJSON("s1", 1, reps: 5, kg: 60), setJSON("s2", 2, reps: 5, kg: 60)]),
    exerciseJSON("e4", "row", "Rudern", position: 4, sets: [setJSON("r1", 1, reps: 12, kg: 40)]),
])

private func history(_ exerciseID: String, entries: [(session: String, day: String, sets: [String])]) throws -> ExerciseHistory {
    let list = entries.map { #"{"session_id":"\#($0.session)","performed_on":"\#($0.day)","sets":[\#($0.sets.joined(separator: ","))]}"# }
    let json = #"{"exercise":{"id":"\#(exerciseID)","user_id":null,"name":"X","muscle_group":"chest","kind":"strength","video_url":null,"name_de":null,"instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-01-01T00:00:00.000Z"},"entries":[\#(list.joined(separator: ","))]}"#
    return try MakarraJSON.decode(ExerciseHistory.self, from: Data(json.utf8))
}

@Suite("Share photo: stats, layout, export, plate")
struct ShareTests {
    @Test func movedWeightCountsStrengthLoadOnly() throws {
        let stats = WorkoutShareStats(workout: try strength(workoutJSON), durationSeconds: 2_880)
        #expect(stats.volumeKg == 2_180)
        #expect(ShareStats.moved(stats.volumeKg) == "2,2 t")
        #expect(stats.durationSeconds == 2_880)
    }

    @Test(arguments: [
        (2_180.0, "2,2 t"), (400, "0,4 t"), (40, "0,0 t"), (0, "0,0 t"), (-5, "0,0 t"),
        (1_250, "1,3 t"), (12_340, "12,3 t"), (1_234_500, "1.234,5 t"),
    ])
    func movedReadsInTonnesWithOneGermanDecimal(kg: Double, text: String) {
        #expect(ShareStats.moved(kg) == text)
    }

    @Test func minimalDetailsJoinDurationAndMovedWeight() {
        #expect(ShareStats.details(durationSeconds: 2_880, movedKg: 2_180) == "48 min · 2,2 t bewegt")
        #expect(ShareStats.details(durationSeconds: nil, movedKg: 400) == "0,4 t bewegt")
        #expect(ShareStats.details(durationSeconds: 600, movedKg: 0) == "10 min")
        #expect(ShareStats.details(durationSeconds: nil, movedKg: 0).isEmpty)
    }

    @Test func minimalDefaultsToTheMostVolumeAndKeepsAPick() throws {
        let stats = WorkoutShareStats(workout: try strength(workoutJSON), durationSeconds: nil)
        #expect(stats.featured(nil).map(\.name) == "Bankdrücken")
        #expect(stats.featured(nil).map { ShareStats.set($0.best) } == "30 kg × 10")
        #expect(stats.featured("e3").map(\.name) == "Kniebeuge")
        // A pick that is not a strength exercise of this workout falls back to the default.
        #expect(stats.featured("e0").map(\.name) == "Bankdrücken")
        #expect(stats.featured("gone").map(\.name) == "Bankdrücken")
    }

    @Test func minimalPickerListsStrengthExercisesOnlyInWorkoutOrder() throws {
        let stats = WorkoutShareStats(workout: try strength(workoutJSON), durationSeconds: nil)
        #expect(stats.exercises.map(\.name) == ["Curls", "Bankdrücken", "Kniebeuge", "Rudern"])
        let cardioOnly = WorkoutShareStats(workout: try strength(strengthJSON("w", on: "2026-12-02", exercises: [
            exerciseJSON("e0", "rowing-machine", "Rudergerät", position: 0, sets: [setJSON("c", 1, reps: 1, kg: 0, durationS: 300)]),
        ])), durationSeconds: nil)
        #expect(cardioOnly.exercises.isEmpty)
        #expect(cardioOnly.featured(nil) == nil)
        #expect(cardioOnly.featured("e0") == nil)
    }

    @Test func durationReadsInMinutesThenHours() {
        #expect(ShareStats.duration(2_880) == "48 min")
        #expect(ShareStats.duration(3_900) == "1 h 05 min")
        #expect(ShareStats.duration(-5) == "0 min")
    }

    @Test func topThreeByVolumeWithTheirHeaviestSet() throws {
        let top = ShareStats.topExercises(try strength(workoutJSON))
        #expect(top.map(\.name) == ["Bankdrücken", "Kniebeuge", "Rudern"])
        #expect(top.map { ShareStats.set($0.best) } == ["30 kg × 10", "60 kg × 5", "40 kg × 12"])
    }

    @Test func topSkipsCardioAndKeepsWorkoutOrderOnEqualVolume() throws {
        let workout = try strength(strengthJSON("w", on: "2026-12-02", exercises: [
            exerciseJSON("e0", "rowing-machine", "Rudergerät", position: 0, sets: [setJSON("c", 1, reps: 1, kg: 0, durationS: 300)]),
            exerciseJSON("e1", "a", "A", position: 1, sets: [setJSON("1", 1, reps: 10, kg: 20)]),
            exerciseJSON("e2", "b", "B", position: 2, sets: [setJSON("2", 1, reps: 5, kg: 40)]),
        ]))
        #expect(ShareStats.topExercises(workout).map(\.name) == ["A", "B"])
    }

    @Test func recordNeedsAHeavierSetThanEveryEarlierSession() throws {
        let workout = try strength(workoutJSON)
        let histories = [
            // Beaten: 30 × 10 over 27.5 × 12.
            "bench": try history("bench", entries: [
                ("w-now", "2026-12-02", [setJSON("b1", 1, reps: 10, kg: 30)]),
                ("w-old", "2026-11-25", [setJSON("x", 1, reps: 12, kg: 27.5)]),
            ]),
            // Equalled, not beaten.
            "squat": try history("squat", entries: [("w-old", "2026-11-25", [setJSON("y", 1, reps: 5, kg: 60)])]),
            // Beaten earlier by a later session; that one does not count against today.
            "row": try history("row", entries: [
                ("w-later", "2026-12-09", [setJSON("z", 1, reps: 12, kg: 50)]),
                ("w-old", "2026-11-25", [setJSON("z0", 1, reps: 12, kg: 35)]),
            ]),
            // First time: nothing to beat.
            "curl": try history("curl", entries: [("w-now", "2026-12-02", [setJSON("a1", 1, reps: 10, kg: 10)])]),
        ]
        let records = ShareStats.records(workout, histories: histories)
        #expect(records.map(\.name) == ["Bankdrücken", "Rudern"])
        #expect(records.first.map { ShareStats.set($0.previous) } == "27,5 kg × 12")
    }

    @Test func sameDayLaterWorkoutDoesNotCountAsEarlier() throws {
        let workout = try strength(workoutJSON)
        let histories = [
            "bench": try history("bench", entries: [
                ("w-later", "2026-12-02", [setJSON("l1", 1, reps: 5, kg: 50)]),
                ("w-now", "2026-12-02", [setJSON("b1", 1, reps: 10, kg: 30)]),
                ("w-old", "2026-11-25", [setJSON("x", 1, reps: 12, kg: 27.5)]),
            ]),
        ]
        let records = ShareStats.records(workout, histories: histories)
        #expect(records.map(\.name) == ["Bankdrücken"])
        #expect(records.first.map { ShareStats.set($0.previous) } == "27,5 kg × 12")
    }

    @Test func sameDaySessionCannotBeOrderedWithoutTheCurrentAnchor() throws {
        let workout = try strength(workoutJSON)
        let histories = [
            "bench": try history("bench", entries: [
                ("w-later", "2026-12-02", [setJSON("l1", 1, reps: 5, kg: 50)]),
                ("w-old", "2026-11-25", [setJSON("x", 1, reps: 12, kg: 27.5)]),
            ]),
        ]
        #expect(ShareStats.records(workout, histories: histories).isEmpty)
    }

    @Test func allTimeBestRejectsARecordOutsideTheNewest100Sessions() throws {
        let workout = try strength(workoutJSON)
        let histories = [
            "bench": try history("bench", entries: [
                ("w-now", "2026-12-02", [setJSON("b1", 1, reps: 10, kg: 30)]),
                ("w-old", "2026-11-25", [setJSON("x", 1, reps: 12, kg: 27.5)]),
            ]),
        ]
        let bestJSON = #"{"exercise_id":"bench","best_weight":{"weight_kg":100,"reps":5,"performed_on":"2025-01-01","session_id":"w-ancient","set_number":1},"best_reps":null,"best_epley":null}"#
        let best = try MakarraJSON.decode(PersonalBest.self, from: Data(bestJSON.utf8))
        #expect(ShareStats.records(workout, histories: histories, allTimeBests: ["bench": best]).isEmpty)
        #expect(!ShareStats.records(workout, histories: histories).isEmpty)
    }

    @Test func fullHistoryWindowLabelsTheRecordAsBounded() throws {
        let workout = try strength(workoutJSON)
        var entries: [(session: String, day: String, sets: [String])] = [
            ("w-now", "2026-12-02", [setJSON("b1", 1, reps: 10, kg: 30)]),
        ]
        for index in 0..<99 {
            entries.append(("w-old-\(index)", "2026-11-25", [setJSON("x\(index)", 1, reps: 12, kg: 27.5)]))
        }
        let histories = ["bench": try history("bench", entries: entries)]
        let records = ShareStats.records(workout, histories: histories)
        #expect(records.count == 1)
        #expect(records.first?.bounded == true)
        let short = ["bench": try history("bench", entries: Array(entries.prefix(2)))]
        #expect(ShareStats.records(workout, histories: short).first?.bounded == false)
    }

    @Test func recordStyleIsHiddenWithoutARecord() throws {
        var stats = WorkoutShareStats(workout: try strength(workoutJSON), durationSeconds: nil)
        #expect(ShareStyle.available(stats, goldUnlocked: true) == [.minimal, .exercises, .gold])
        stats.records = ShareStats.records(try strength(workoutJSON), histories: [:])
        #expect(!ShareStyle.available(stats, goldUnlocked: true).contains(.record))
    }

    /// App Review rejects locked features that can't be bought: without a proof, Gold is not a page,
    /// so there is nothing locked, blurred or "Kommt bald" to swipe to.
    @Test func goldIsListedOnlyWhenUnlocked() throws {
        let stats = WorkoutShareStats(workout: try strength(workoutJSON), durationSeconds: nil)
        #expect(ShareStyle.available(stats, goldUnlocked: false) == [.minimal, .exercises])
        #expect(ShareStyle.available(stats, goldUnlocked: true) == [.minimal, .exercises, .gold])
    }

    @Test func weekDotsRunToTheWorkoutDayAndCountIt() throws {
        let workout = try strength(workoutJSON)
        let sessions = try MakarraJSON.decode(WorkoutList.self, from: Data("""
        {"sessions":[\(strengthJSON("w-mon", on: "2026-11-30")),\(strengthJSON("w-last", on: "2026-11-27"))]}
        """.utf8)).sessions
        let today = try #require(CalendarDate("2026-12-03"))
        let week = ShareStats.week(workout, sessions: sessions, target: 3, today: today)
        #expect(week.days.map(\.short) == ["Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"])
        #expect(week.days.map(\.strength) == [true, false, true, false, false, false, false])
        #expect(week.days.map(\.timing) == [.past, .past, .today, .future, .future, .future, .future])
        #expect(week.done == 2)
        #expect(week.target == 3)
        #expect(week.label == "diese Woche")
        let later = ShareStats.week(workout, sessions: sessions, target: 3, today: try #require(CalendarDate("2026-12-10")))
        #expect(later.label == "in KW 49")
    }

    @Test(arguments: [(ShareFormat.story, 1080.0, 1920.0), (.feed, 1080, 1350)])
    @MainActor
    func exportHasTheFormatsPixelSize(format: ShareFormat, width: Double, height: Double) throws {
        let stats = WorkoutShareStats(workout: try strength(workoutJSON), durationSeconds: 2_880)
        var options = ShareOptions()
        options.format = format
        let image = try #require(ShareExport.render(background: .dark, stats: stats, options: options))
        #expect(image.size == CGSize(width: width, height: height))
        let decoded = try #require(UIImage(data: image.png)?.cgImage)
        #expect(Double(decoded.width) == width)
        #expect(Double(decoded.height) == height)
    }

    /// Every style renders over a photo at its size. With `TEST_RUNNER_SHARE_SHOTS_DIR` set (and
    /// optionally `TEST_RUNNER_SHARE_SAMPLE_PHOTO`), the images are written there for review.
    @Test(arguments: ShareStyle.allCases)
    @MainActor
    func everyStyleRendersOverAPhoto(style: ShareStyle) throws {
        let env = ProcessInfo.processInfo.environment
        let workout = try strength(workoutJSON)
        var stats = WorkoutShareStats(workout: workout, durationSeconds: 2_880)
        stats.records = ShareStats.records(workout, histories: [
            "bench": try history("bench", entries: [("w-old", "2026-11-25", [setJSON("x", 1, reps: 12, kg: 27.5)])]),
        ])
        let sessions = try MakarraJSON.decode(WorkoutList.self, from: Data("{\"sessions\":[\(strengthJSON("w-mon", on: "2026-11-30"))]}".utf8)).sessions
        stats.week = ShareStats.week(workout, sessions: sessions, target: 3, today: try #require(CalendarDate("2026-12-02")))
        #expect(ShareStyle.available(stats, goldUnlocked: true) == ShareStyle.allCases)
        let photo = env["SHARE_SAMPLE_PHOTO"].flatMap { UIImage(contentsOfFile: $0) }
            ?? UIGraphicsImageRenderer(size: CGSize(width: 400, height: 600)).image { context in
                UIColor.darkGray.setFill()
                context.fill(CGRect(x: 0, y: 0, width: 400, height: 600))
            }
        let variants: [(String, ShareOptions)] = [
            ("story-bottom", ShareOptions(style: style)),
            ("story-top", ShareOptions(style: style, edge: .top)),
            ("feed-top-black", ShareOptions(style: style, format: .feed, tint: .black, edge: .top)),
            ("story-sameedge", ShareOptions(style: style, edge: .bottom, chosenCorner: .bottomLeading)),
        ]
        for (name, options) in variants {
            let image = try #require(ShareExport.render(background: .photo(photo), stats: stats, options: options))
            #expect(image.size == options.format.size)
            if let dir = env["SHARE_SHOTS_DIR"] {
                try image.png.write(to: URL(filePath: dir).appending(path: "\(style.rawValue)-\(name).png"))
            }
        }
    }

    @Test func defaultCornerAvoidsTheStatsEdge() {
        #expect(LockupCorner.default(for: .bottom) == .topLeading)
        #expect(LockupCorner.default(for: .top) == .bottomTrailing)
        var options = ShareOptions()
        options.edge = .top
        #expect(options.corner == .bottomTrailing)
        options.chosenCorner = .topTrailing
        options.edge = .bottom
        #expect(options.corner == .topTrailing)
    }

    @Test(arguments: ShareFormat.allCases)
    func everyFrameStaysInTheSafeZoneAndLockupNeverOverlapsTheStats(format: ShareFormat) {
        for edge in OverlayEdge.allCases {
            for corner in LockupCorner.allCases {
                let layout = ShareLayout(canvas: format.size, edge: edge, corner: corner)
                let label = "\(format) \(edge) \(corner)"
                #expect(layout.safeRect == ShareSafeZone.rect(in: format.size), "\(label)")
                #expect(layout.safeRect.contains(layout.lockupFrame), "\(label)")
                #expect(layout.safeRect.contains(layout.statsFrame), "\(label)")
                #expect(!layout.lockupFrame.intersects(layout.statsFrame), "\(label)")
                #expect(layout.statsFrame.height > 300, "\(label)")
            }
        }
    }

    @Test func safeZoneCoversTheStoryChrome() {
        #expect(ShareSafeZone.topFraction == 0.11)
        #expect(ShareSafeZone.bottomFraction == 0.13)
        #expect(ShareSafeZone.sideFraction == 0.05)
        #expect(ShareSafeZone.rect(in: ShareFormat.story.size) == CGRect(x: 54, y: 211, width: 972, height: 1459))
        #expect(ShareSafeZone.rect(in: ShareFormat.feed.size) == CGRect(x: 54, y: 149, width: 972, height: 1025))
    }

    /// A long list keeps the existing caps (top 3, records prefix 3 in the view) and its frame
    /// stays in the safe zone on every edge and corner; rendering it truncates inside the frame.
    @Test(arguments: ShareFormat.allCases)
    @MainActor
    func longListStaysInTheSafeZone(format: ShareFormat) throws {
        let many = (0 ..< 12).map {
            exerciseJSON("e\($0)", "ex\($0)", "Übung \($0)", position: $0, sets: [setJSON("s\($0)", 1, reps: 10, kg: 20)])
        }
        var stats = WorkoutShareStats(workout: try strength(strengthJSON("w-long", on: "2026-12-02", exercises: many)), durationSeconds: 3_600)
        stats.records = stats.exercises.map { WorkoutShareStats.Record(id: $0.id, name: $0.name, set: $0.best, previous: $0.best) }
        #expect(stats.records.count == 12)
        #expect(stats.top.count == ShareStats.topLimit)
        for edge in OverlayEdge.allCases {
            for corner in LockupCorner.allCases {
                let layout = ShareLayout(canvas: format.size, edge: edge, corner: corner)
                let label = "\(format) \(edge) \(corner)"
                #expect(layout.safeRect.contains(layout.statsFrame), "\(label)")
                #expect(layout.safeRect.contains(layout.lockupFrame), "\(label)")
            }
            for style in [ShareStyle.exercises, .record] {
                var options = ShareOptions(style: style, format: format)
                options.edge = edge
                let image = try #require(ShareExport.render(background: .dark, stats: stats, options: options))
                #expect(image.size == format.size, "\(format) \(edge) \(style)")
            }
        }
    }

    @Test func lockupReservesRoomForTheWordmark() {
        let word = (AppName.current as NSString).size(withAttributes: [.font: ShareLayout.wordFont])
        #expect(ShareLayout.plateSize + ShareLayout.wordSize * 0.3 + word.width <= ShareLayout.lockupWidth)
        #expect(ShareLayout.plateSize == (ShareLayout.wordFont.capHeight * 1.6).rounded())
    }

    @Test func lockupReadsTheAppName() {
        #expect(AppName.current == "Makarra")
    }

    @Test func originalPlateAssetIsTransparentOutsideAndInTheHole() throws {
        let image = try #require(UIImage(named: "PlateMark", in: Bundle.main, compatibleWith: nil)?.cgImage)
        #expect(image.width == 512)
        #expect([.premultipliedLast, .last, .premultipliedFirst, .first].contains(image.alphaInfo))
        let alpha = try alphaAt(image, points: [(0, 0), (511, 511), (256, 258), (256, 80)])
        #expect(alpha == [0, 0, 0, 255])
    }

    @Test func photoPermissionsSayEverythingStaysOnThePhone() throws {
        let camera = try #require(Bundle.main.object(forInfoDictionaryKey: "NSCameraUsageDescription") as? String)
        let add = try #require(Bundle.main.object(forInfoDictionaryKey: "NSPhotoLibraryAddUsageDescription") as? String)
        #expect(camera.contains("bleibt auf deinem iPhone"))
        #expect(add.contains("liest deine Mediathek nicht"))
        #expect(Bundle.main.object(forInfoDictionaryKey: "NSPhotoLibraryUsageDescription") == nil)
    }

    private func alphaAt(_ image: CGImage, points: [(Int, Int)]) throws -> [UInt8] {
        let width = image.width, height = image.height
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let context = try #require(CGContext(
            data: &pixels, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
            space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        // The context's origin is bottom-left; rows in memory run top-down.
        return points.map { pixels[($0.1 * width + $0.0) * 4 + 3] }
    }
}
