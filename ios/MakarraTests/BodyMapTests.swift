import Foundation
import SwiftUI
import Testing
@testable import Makarra

struct BodyMapTests {
    @Test func everyMuscleIsOnTheMap() {
        let art = BodyMapArt.shared
        #expect(Set(art.regions.map(\.muscle)) == Set(Muscle.allCases))
        #expect(!art.outline.isEmpty)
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

    @Test func bothLimbsAndTorsoAreIndependentTargets() {
        let art = BodyMapArt.shared
        let targets: [(CGFloat, CGFloat, Muscle)] = [
            (50, 86, .shoulders), (48, 116, .biceps), (80, 90, .chest), (92, 136, .abs),
            (31, 166, .forearms), (75, 242, .quads), (295, 110, .back), (268, 116, .triceps),
            (300, 201, .glutes), (300, 254, .hamstrings), (306, 346, .calves),
        ]
        for (x, y, expected) in targets {
            let mirrored = (x > 200 ? 640 : 200) - x
            for position in [x, mirrored] {
                #expect(art.muscle(at: CGPoint(x: position, y: y), scale: 0.8) == expected)
            }
        }
        #expect(art.muscle(at: CGPoint(x: 200, y: 120), scale: 0.8) == nil)
        #expect(art.muscle(at: CGPoint(x: 100, y: 20), scale: 0.8) == nil)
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
