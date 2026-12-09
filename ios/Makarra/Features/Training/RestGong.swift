import AVFAudio
import Foundation
import os

/// The two calls the gong makes on the shared audio session, so tests can see their order.
@MainActor
protocol GongAudioSession {
    func setCategory(_ category: AVAudioSession.Category, mode: AVAudioSession.Mode, options: AVAudioSession.CategoryOptions) throws
    func setActive(_ active: Bool, options: AVAudioSession.SetActiveOptions) throws
}

extension AVAudioSession: GongAudioSession {}

/// Plays the synthesized tone once on an already configured and active session.
@MainActor
protocol GongTone {
    func play() async throws
}

/// A short bell tone, synthesized here so the app ships no audio asset.
///
/// Nothing here touches audio before the first `play()` (issue #225). The app builds this at
/// launch through `SystemRestFeedback.shared`; an `AVAudioEngine` whose output node exists then
/// sets up its I/O in the default `.soloAmbient` category, which does not mix and stops Spotify.
/// So the category comes first, then the engine, then activation.
@MainActor
final class RestGong {
    private let session: any GongAudioSession
    private let makeTone: @MainActor () -> (any GongTone)?
    private var tone: (any GongTone)?
    private var playing = false
    private static let log = Logger(subsystem: "dev.stammkneipe.makarra", category: "gong")

    init(
        session: any GongAudioSession = AVAudioSession.sharedInstance(),
        makeTone: @escaping @MainActor () -> (any GongTone)? = { EngineGongTone() }
    ) {
        self.session = session
        self.makeTone = makeTone
    }

    /// Plays the tone once with other audio ducked, then hands the volume back.
    func play() async {
        guard !playing else { return }
        playing = true
        defer { playing = false }
        do {
            // .playback sounds with the ringer switch on silent, which is the point here.
            // .duckOthers lowers Spotify instead of pausing it; .interruptSpokenAudioAndMixWithOthers
            // would also pause podcasts, which then may not resume on their own, so it is left out.
            try session.setCategory(.playback, mode: .default, options: [.duckOthers, .mixWithOthers])
        } catch {
            // Without the mixing category, activating would stop other audio: stay silent instead.
            Self.log.error("gong category failed: \(error.localizedDescription, privacy: .public)")
            return
        }
        guard let tone = tone ?? makeTone() else { return }
        self.tone = tone
        do {
            try session.setActive(true, options: [])
            try await tone.play()
        } catch {
            Self.log.error("gong failed: \(error.localizedDescription, privacy: .public)")
        }
        deactivate()
    }

    /// Ends the ducking; other apps hear they may resume.
    private func deactivate() {
        do {
            try session.setActive(false, options: .notifyOthersOnDeactivation)
        } catch {
            Self.log.error("gong deactivation failed: \(error.localizedDescription, privacy: .public)")
        }
    }

    static let duration: Double = 0.8
    private static let sampleRate: Double = 44_100
    /// A low A with a fifth, an octave and one inharmonic bell partial; higher ones fade faster.
    private static let partials: [(frequency: Double, gain: Double, decay: Double)] = [
        (220, 0.45, 4), (330, 0.2, 5), (440, 0.25, 6), (607, 0.1, 9),
    ]

    static func makeBuffer() -> AVAudioPCMBuffer? {
        let frames = AVAudioFrameCount(duration * sampleRate)
        guard let format = AVAudioFormat(standardFormatWithSampleRate: sampleRate, channels: 1),
              let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frames),
              let channel = buffer.floatChannelData?[0]
        else { return nil }
        buffer.frameLength = frames
        for frame in 0..<Int(frames) {
            channel[frame] = Float(sample(at: Double(frame) / sampleRate))
        }
        return buffer
    }

    /// One sample in -1...1: a 5 ms attack, exponential decay, and a fade over the last 50 ms so
    /// the tone ends without a click.
    static func sample(at time: Double) -> Double {
        let attack = min(1, time / 0.005)
        let release = min(1, max(0, (duration - time) / 0.05))
        let tone = partials.reduce(0) { sum, partial in
            sum + partial.gain * exp(-partial.decay * time) * sin(2 * .pi * partial.frequency * time)
        }
        return tone * attack * release
    }
}

/// The tone through an `AVAudioEngine`, built on the first gong, after the category is set.
@MainActor
private final class EngineGongTone: GongTone {
    private let engine = AVAudioEngine()
    private let player = AVAudioPlayerNode()
    private let buffer: AVAudioPCMBuffer

    init?() {
        guard let buffer = RestGong.makeBuffer() else { return nil }
        self.buffer = buffer
        engine.attach(player)
        engine.connect(player, to: engine.mainMixerNode, format: buffer.format)
    }

    func play() async throws {
        try engine.start()
        player.play()
        await player.scheduleBuffer(buffer, completionCallbackType: .dataPlayedBack)
        player.stop()
        engine.stop()
    }
}
