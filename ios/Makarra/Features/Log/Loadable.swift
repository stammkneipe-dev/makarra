/// What a screen has to show: nothing yet, content, or a first load that failed. "Loaded but
/// empty" is `loaded` with an empty value, so the empty state only appears once the server said so.
enum Loadable<Value: Equatable & Sendable>: Equatable, Sendable {
    case loading
    case loaded(Value)
    case failed(APIError)

    var value: Value? {
        if case .loaded(let value) = self { value } else { nil }
    }

    /// The state while a load runs. A refresh keeps the content on screen; only a first load or a
    /// retry after a failure shows the placeholder.
    var reloading: Self {
        if case .loaded = self { self } else { .loading }
    }

    /// The state after a load. A failed refresh keeps the old content; the caller reports the error.
    func finished(_ result: Result<Value, APIError>) -> Self {
        switch (self, result) {
        case (_, .success(let value)): .loaded(value)
        case (.loaded, .failure): self
        case (_, .failure(let error)): .failed(error)
        }
    }

    /// Changes loaded content in place, for example after a delete. Other states stay as they are.
    func map(_ transform: (Value) -> Value) -> Self {
        if case .loaded(let value) = self { .loaded(transform(value)) } else { self }
    }
}
