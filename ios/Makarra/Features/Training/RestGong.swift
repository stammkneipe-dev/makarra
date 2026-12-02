import AVFAudio
import Foundation

/// A short bell tone, synthesized here so the app ships no audio asset.
@MainActor
final class RestGong {
    private let engine = AVAudioEngine()
    private let player = AVAudioPlayerNode()
    private let buffer: AVAudioPCMBuffer?
    private var playing = false

    init() {
        buffer = Self.makeBuffer()
        if let buffer {
            engine.attach(player)
            engine.connect(player, to: engine.mainMixerNode, format: buffer.format)
        }
    }

    /// Plays the tone once with other audio ducked, then hands the volume back.
    func play() async {
        guard let buffer, !playing else { return }
        playing = true
        defer { playing = false }
        let session = AVAudioSession.sharedInstance()
        do {
            // .playback sounds with the ringer switch on silent, which is the point here.
            // .duckOthers lowers Spotify instead of pausing it; .interruptSpokenAudioAndMixWithOthers
            // would also pause podcasts, which then may not resume on their own, so it is left out.
            try session.setCategory(.playback, mode: .default, options: [.duckOthers, .mixWithOthers])
            try session.setActive(true)
            try engine.start()
        } catch {
            try? session.setActive(false, options: .notifyOthersOnDeactivation)
            return
        }
        player.play()
        await player.scheduleBuffer(buffer, completionCallbackType: .dataPlayedBack)
        player.stop()
        engine.stop()
        try? session.setActive(false, options: .notifyOthersOnDeactivation)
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
