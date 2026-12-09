import AVFAudio
import Foundation
import Testing
@testable import Makarra

private struct Refused: Error {}

/// Records every audio session call and tone build in one list, so the order shows.
@MainActor
private final class Journal {
    var calls: [String] = []
}

@MainActor
private final class RecordingSession: GongAudioSession {
    let journal: Journal
    var failCategory = false

    init(_ journal: Journal) { self.journal = journal }

    func setCategory(_ category: AVAudioSession.Category, mode: AVAudioSession.Mode, options: AVAudioSession.CategoryOptions) throws {
        if failCategory { throw Refused() }
        let mixes = options.contains(.mixWithOthers) && options.contains(.duckOthers)
        journal.calls.append("category \(category.rawValue == AVAudioSession.Category.playback.rawValue ? "playback" : "other")\(mixes ? " mix+duck" : "")")
    }

    func setActive(_ active: Bool, options: AVAudioSession.SetActiveOptions) throws {
        journal.calls.append(active ? "activate" : options.contains(.notifyOthersOnDeactivation) ? "deactivate notify" : "deactivate")
    }
}

@MainActor
private final class RecordingTone: GongTone {
    let journal: Journal
    var fail = false

    init(_ journal: Journal) { self.journal = journal }

    func play() async throws {
        journal.calls.append("tone")
        if fail { throw Refused() }
    }
}

/// Issue #225: the gong may never stop other apps' music.
@MainActor
struct RestGongTests {
    @Test func buildingTheGongTouchesNoAudio() {
        let journal = Journal()
        _ = RestGong(session: RecordingSession(journal)) {
            journal.calls.append("build")
            return RecordingTone(journal)
        }
        #expect(journal.calls.isEmpty)
    }

    @Test func setsTheMixingCategoryBeforeTheEngineAndActivationThenHandsTheAudioBack() async {
        let journal = Journal()
        let gong = RestGong(session: RecordingSession(journal)) {
            journal.calls.append("build")
            return RecordingTone(journal)
        }
        await gong.play()
        await gong.play()
        #expect(journal.calls == [
            "category playback mix+duck", "build", "activate", "tone", "deactivate notify",
            "category playback mix+duck", "activate", "tone", "deactivate notify",
        ])
    }

    @Test func staysSilentWhenTheCategoryIsRefused() async {
        let journal = Journal()
        let session = RecordingSession(journal)
        session.failCategory = true
        let gong = RestGong(session: session) {
            journal.calls.append("build")
            return RecordingTone(journal)
        }
        await gong.play()
        #expect(journal.calls.isEmpty)
    }

    @Test func handsTheAudioBackWhenTheToneFails() async {
        let journal = Journal()
        let tone = RecordingTone(journal)
        tone.fail = true
        let gong = RestGong(session: RecordingSession(journal)) { tone }
        await gong.play()
        #expect(journal.calls == ["category playback mix+duck", "activate", "tone", "deactivate notify"])
    }
}
