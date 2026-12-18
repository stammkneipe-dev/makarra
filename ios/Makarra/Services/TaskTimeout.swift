import os

/// Runs an operation that might never call back (HealthKit's authorization callback can go
/// missing when the sheet is dismissed by an app switch or on restricted devices) and gives up
/// after `timeout`. The abandoned operation keeps running; its late result is dropped.
enum TaskTimeout {
    static func completed(timeout: Duration, operation: @escaping @Sendable () async throws -> Void) async -> Bool {
        await withCheckedContinuation { continuation in
            let resumed = OSAllocatedUnfairLock(initialState: false)
            let finish: @Sendable (Bool) -> Void = { value in
                let first = resumed.withLock { resuming in
                    defer { resuming = true }
                    return !resuming
                }
                if first { continuation.resume(returning: value) }
            }
            Task {
                do {
                    try await operation()
                    finish(true)
                } catch {
                    finish(false)
                }
            }
            Task {
                try? await Task.sleep(for: timeout)
                finish(false)
            }
        }
    }
}
