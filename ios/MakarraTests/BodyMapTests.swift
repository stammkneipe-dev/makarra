import Foundation
import SwiftUI
import Testing
@testable import Makarra

struct BodyMapTests {
    /// Forearms, calves and shoulders show on both sides, as they do on a body; the rest once.
    @Test func everyMuscleIsOnTheMap() {
        let all = BodySide.allCases.flatMap { side in BodyMapLayout.groups(on: side).map(\.muscle) }

        #expect(Set(all) == Set(Muscle.allCases))
        #expect(all.count <= Muscle.allCases.count * 2)
    }

    @Test func selectionKeepsTaxonomyOrderWhateverTheTapOrder() {
        var selection = BodyMapSelection()

        selection.toggle(.calves)
        selection.toggle(.chest)
        selection.toggle(.back)

        #expect(selection.ordered == [.chest, .back, .calves])
        #expect(selection.isSelected(.back))
    }

    @Test func togglingTwiceRemovesAndRemoveIsIdempotent() {
        var selection = BodyMapSelection()

        selection.toggle(.chest)
        selection.toggle(.chest)
        selection.toggle(.abs)
        selection.remove(.abs)
        selection.remove(.abs)

        #expect(selection.isEmpty)
    }

    @Test func accessibilitySizesUseTheChecklist() {
        #expect(BodyMapLayout.usesChecklist(.accessibility3))
        #expect(!BodyMapLayout.usesChecklist(.large))
    }

    @Test func aProposalSkipsAMuscleThisVersionDoesNotKnow() throws {
        let json = #"""
        {"proposal":[{"exercise":{"id":"bench","user_id":null,"name":"Bench Press","muscle_group":"chest","kind":"strength","video_url":null,"name_de":null,"instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-01-01T00:00:00.000Z","muscles":[],"equipment":null,"notes":null,"archived_at":null,"measure":"reps"},"matched_muscles":["chest","neck"],"last_used_on":"2026-12-01"},{"exercise":{"id":"row","user_id":null,"name":"Row","muscle_group":"back","kind":"strength","video_url":null,"name_de":null,"instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-01-01T00:00:00.000Z","muscles":[],"equipment":null,"notes":null,"archived_at":null,"measure":"reps"},"matched_muscles":["back"],"last_used_on":null}]}
        """#

        let proposal = try MakarraJSON.decode(SessionProposals.self, from: Data(json.utf8))

        #expect(proposal.proposal.map(\.exercise.id) == ["bench", "row"])
        #expect(proposal.proposal[0].matchedMuscles == [.chest])
        #expect(proposal.proposal[0].lastUsedOn == CalendarDate("2026-12-01"))
        #expect(proposal.proposal[1].lastUsedOn == nil)
    }
}
