import Foundation

/// A list element tagged by a string enum that the server may extend, such as an exercise `kind` or a
/// workout `type`.
protocol TaggedElement: Decodable {
    associatedtype Tag: RawRepresentable where Tag.RawValue == String
    static var tagKey: String { get }
}

/// Decodes a JSON array and drops the elements whose tag this app version does not know. The server can
/// then ship a new kind before every installed app understands it (ADR-005 added `cardio`). An element
/// with a known tag that is malformed still fails the whole payload as `MalformedPayload`.
struct KnownElements<Element: TaggedElement>: Decodable {
    let elements: [Element]

    init(from decoder: any Decoder) throws {
        var container = try decoder.unkeyedContainer()
        var elements: [Element] = []
        while !container.isAtEnd {
            if let element = try container.decode(Probed<Element>.self).element {
                elements.append(element)
            }
        }
        self.elements = elements
    }
}

private struct Probed<Element: TaggedElement>: Decodable {
    let element: Element?

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: TagKey.self)
        let raw = try container.decode(String.self, forKey: TagKey(stringValue: Element.tagKey))
        element = Element.Tag(rawValue: raw) == nil ? nil : try Element(from: decoder)
    }
}

private struct TagKey: CodingKey {
    let stringValue: String
    var intValue: Int? { nil }

    init(stringValue: String) {
        self.stringValue = stringValue
    }

    init?(intValue: Int) {
        nil
    }
}

extension Exercise: TaggedElement {
    typealias Tag = ExerciseKind
    static var tagKey: String { "kind" }
}

extension ExerciseSummary: TaggedElement {
    typealias Tag = ExerciseKind
    static var tagKey: String { "kind" }
}

extension Workout: TaggedElement {
    typealias Tag = WorkoutType
    static var tagKey: String { "type" }
}
