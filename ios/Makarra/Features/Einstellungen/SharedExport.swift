import CoreTransferable
import Foundation
import UniformTypeIdentifiers

/// The account export as the share sheet's item: the JSON exactly as the server sent it, under the
/// name the user sees in Files, AirDrop or Mail. It stays in memory; nothing is written to disk.
struct SharedExport: Transferable, Sendable, Identifiable {
    let id = UUID()
    let data: Data
    let name: String

    /// `makarra-export-2026-12-15.json`, dated by the day of the export.
    static func name(on date: CalendarDate) -> String {
        "makarra-export-\(date).json"
    }

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .json) { $0.data }
            .suggestedFileName { $0.name }
    }
}
