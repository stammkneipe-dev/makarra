import Foundation
import WatchConnectivity

/// The WatchConnectivity pipe as both apps use it, so tests can run without a paired device.
@MainActor
protocol WatchChannel: AnyObject {
    var onReceive: (@MainActor (Data) -> Void)? { get set }
    /// The session activated or the counterpart became reachable: a good moment to resend.
    var onConnect: (@MainActor () -> Void)? { get set }
    /// Phone: replaces the application context and also messages a reachable watch. Watch: messages
    /// a reachable phone, else queues the payload with `transferUserInfo`, replacing the one queued
    /// before, since every payload carries all unconfirmed commands.
    func deliver(_ data: Data)
}

@MainActor
final class SystemWatchChannel: NSObject, WatchChannel {
    static let shared = SystemWatchChannel()
    nonisolated static let key = "makarra"

    var onReceive: (@MainActor (Data) -> Void)?
    var onConnect: (@MainActor () -> Void)?
    private var session: WCSession?

    /// A phone without a watch never gets past `isSupported` or `isPaired`: nothing changes there.
    func activate() {
        guard session == nil, WCSession.isSupported() else { return }
        let session = WCSession.default
        session.delegate = self
        session.activate()
        self.session = session
    }

    func deliver(_ data: Data) {
        guard let session, session.activationState == .activated else { return }
        let payload = [Self.key: data]
        #if os(iOS)
        guard session.isPaired, session.isWatchAppInstalled else { return }
        try? session.updateApplicationContext(payload)
        if session.isReachable {
            session.sendMessage(payload, replyHandler: nil, errorHandler: nil)
        }
        #else
        if session.isReachable {
            session.sendMessage(payload, replyHandler: nil) { _ in
                Task { @MainActor in SystemWatchChannel.queue(payload) }
            }
        } else {
            Self.queue(payload)
        }
        #endif
    }

    #if os(watchOS)
    /// The system delivers queued transfers when the phone app runs again, also after a relaunch.
    private static func queue(_ payload: [String: Data]) {
        let session = WCSession.default
        for transfer in session.outstandingUserInfoTransfers where transfer.isTransferring {
            transfer.cancel()
        }
        session.transferUserInfo(payload)
    }
    #endif

    private func receive(_ data: Data?) {
        guard let data else { return }
        onReceive?(data)
    }
}

extension SystemWatchChannel: WCSessionDelegate {
    nonisolated func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: (any Error)?) {
        let context = session.receivedApplicationContext[Self.key] as? Data
        Task { @MainActor in
            self.receive(context)
            self.onConnect?()
        }
    }

    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        guard session.isReachable else { return }
        Task { @MainActor in self.onConnect?() }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        let data = message[Self.key] as? Data
        Task { @MainActor in self.receive(data) }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        let data = applicationContext[Self.key] as? Data
        Task { @MainActor in self.receive(data) }
    }

    nonisolated func session(_ session: WCSession, didReceiveUserInfo userInfo: [String: Any] = [:]) {
        let data = userInfo[Self.key] as? Data
        Task { @MainActor in self.receive(data) }
    }

    #if os(iOS)
    nonisolated func sessionDidBecomeInactive(_ session: WCSession) {}

    /// Switching to another watch deactivates the session; activating again picks up the new one.
    nonisolated func sessionDidDeactivate(_ session: WCSession) {
        session.activate()
    }
    #endif
}
