import AppKit
import Vision

enum ScreenshotTextError: Error {
    case invalidInput
}

guard CommandLine.arguments.count == 3,
      let image = NSImage(contentsOfFile: CommandLine.arguments[1]),
      let bitmap = image.cgImage(forProposedRect: nil, context: nil, hints: nil)
else { throw ScreenshotTextError.invalidInput }

let request = VNRecognizeTextRequest()
request.recognitionLevel = .accurate
request.recognitionLanguages = [CommandLine.arguments[2]]
request.usesLanguageCorrection = false
try VNImageRequestHandler(cgImage: bitmap).perform([request])
for observation in request.results ?? [] {
    if let candidate = observation.topCandidates(1).first {
        print(candidate.string)
    }
}
