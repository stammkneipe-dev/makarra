import os

/// A system callback (HealthKit authorization, Photos, notifications) can go missing when its
/// sheet is dismissed by an app switch or on restricted devices. These helpers give the operation
/// `timeout` and throw `TimedOut` after it. The abandoned operation keeps running; its late result
/// is dropped.
enum TaskTimeout {
    struct TimedOut: Error {}

    static func value<T: Sendable>(
        timeout: Duration,
        operation: @escaping @Sendable () async throws -> T
    ) async throws -> T {
        try await withCheckedThrowingContinuation { continuation in
            let resumed = OSAllocatedUnfairLock(initialState: false)
            let finish: @Sendable (Result<T, any Error>) -> Void = { result in
                let first = resumed.withLock { resuming in
                    defer { resuming = true }
                    return !resuming
                }
                if first { continuation.resume(with: result) }
            }
            Task {
                do {
                    finish(.success(try await operation()))
                } catch {
                    finish(.failure(error))
                }
            }
            Task {
                try? await Task.sleep(for: timeout)
                finish(.failure(TimedOut()))
            }
        }
    }

    static func completed(timeout: Duration, operation: @escaping @Sendable () async throws -> Void) async -> Bool {
        do {
            try await value(timeout: timeout, operation: operation)
            return true
        } catch {
            return false
        }
    }
}
