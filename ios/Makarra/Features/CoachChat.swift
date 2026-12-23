import SwiftUI

struct CoachChat: View {
    @Binding var conversation: CoachConversation
    let busy: Bool
    let decisionError: String?
    let send: () -> Void
    let retry: () -> Void
    let decide: (CoachCard, Bool) -> Void

    @State private var scroll = ScrollPosition()
    @State private var nearEnd = true
    @FocusState private var composing: Bool

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    if conversation.turns.isEmpty { starters }
                    ForEach(conversation.turns) { turn in
                        CoachExchange(turn: turn, disabled: busy || conversation.replying,
                                      error: decisionError, decide: decide,
                                      retry: turn.id == conversation.turns.last?.id ? retry : nil)
                    }
                }
                .padding(16)
            }
            .scrollPosition($scroll)
            .defaultScrollAnchor(.bottom, for: .initialOffset)
            .defaultScrollAnchor(.top, for: .alignment)
            .scrollDismissesKeyboard(.interactively)
            .onScrollGeometryChange(for: Bool.self) { geometry in
                geometry.visibleRect.maxY >= geometry.contentSize.height - 36
            } action: { _, bottom in
                nearEnd = bottom
            }
            .onChange(of: conversation.turns.last?.id) { scroll.scrollTo(edge: .bottom) }
            .onChange(of: conversation.turns.last?.reply) { previous, _ in
                if previous?.isRunning == true && nearEnd { scroll.scrollTo(edge: .bottom) }
            }
            .overlay(alignment: .bottom) {
                if !nearEnd {
                    Button("Zur neuesten Nachricht", systemImage: "arrow.down") { scroll.scrollTo(edge: .bottom) }
                        .labelStyle(.iconOnly)
                        .buttonStyle(.borderedProminent)
                        .buttonBorderShape(.circle)
                        .controlSize(.large)
                        .tint(Color.kraftFill)
                        .padding(.bottom, 8)
                }
            }
            composer
        }
    }

    private var starters: some View {
        VStack(alignment: .leading, spacing: 12) {
            CoachSignature()
            Text("Was möchtest du heute trainieren?")
                .font(.title2.bold())
                .foregroundStyle(Color.ink)
                .padding(.bottom, 8)
            starter("Training planen", symbol: "calendar.badge.plus", prompt: String(localized: "Schlag mir einen Trainingsplan vor."))
            starter("Plan bearbeiten", symbol: "pencil", prompt: String(localized: "Plan bearbeiten") + ": ")
            starter("Wann ist mein nächstes Training?", symbol: "clock", prompt: String(localized: "Wann ist mein nächstes Training?"))
        }
        .padding(.top, 16)
    }

    private func starter(_ title: LocalizedStringKey, symbol: String, prompt: String) -> some View {
        Button {
            guard conversation.draft.isEmpty else { return }
            conversation.draft = prompt
            composing = true
        } label: {
            HStack(spacing: 12) {
                Image(systemName: symbol).frame(width: 24)
                Text(title).foregroundStyle(Color.ink).multilineTextAlignment(.leading)
                Spacer()
                Image(systemName: "arrow.up.forward").font(.footnote.weight(.semibold))
            }
            .padding(16)
            .background(Color.surface, in: .rect(cornerRadius: 16))
        }
        .disabled(!conversation.draft.isEmpty)
    }

    private var composer: some View {
        let prompt: LocalizedStringKey = conversation.pending == nil ? "Frage zum Training" : "Nachfragen oder ändern"
        return HStack(alignment: .bottom, spacing: 4) {
            TextField(prompt, text: $conversation.draft, prompt: Text(prompt).foregroundStyle(Color.inkSecondary), axis: .vertical)
                .textFieldStyle(.plain)
                .foregroundStyle(Color.ink)
                .focused($composing)
                .lineLimit(1...4)
                .padding(.vertical, 12)
                .padding(.leading, 16)
            Button(action: send) {
                Label("Senden", systemImage: "arrow.up.circle.fill")
                    .labelStyle(.iconOnly)
                    .font(.largeTitle)
                    .frame(minWidth: 44, minHeight: 44)
            }
            .tint(Color.kraftFill)
            .disabled(busy || !conversation.canSubmit)
        }
        .padding(4)
        .background(Color.surface, in: .rect(cornerRadius: 26))
        .overlay { RoundedRectangle(cornerRadius: 26).strokeBorder(Color.hairline) }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
    }
}

private struct CoachSignature: View {
    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "dumbbell.fill")
                .padding(7)
                .background(Color.kraftSoft, in: .circle)
            Text("KI-Coach")
        }
        .font(.subheadline.weight(.semibold))
        .foregroundStyle(Color.kraftInk)
        .accessibilityElement(children: .combine)
    }
}

private struct CoachExchange: View {
    let turn: CoachTurn
    let disabled: Bool
    let error: String?
    let decide: (CoachCard, Bool) -> Void
    let retry: (() -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if !turn.message.isEmpty {
                Text(verbatim: turn.message)
                    .textSelection(.enabled)
                    .fixedSize(horizontal: false, vertical: true)
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16).padding(.vertical, 12)
                    .background(Color.kraftFill, in: .rect(topLeadingRadius: 20, bottomLeadingRadius: 20,
                                                          bottomTrailingRadius: 6, topTrailingRadius: 20))
                    .padding(.leading, 40)
                    .frame(maxWidth: .infinity, alignment: .trailing)
            }
            CoachSignature().padding(.top, 4)
            switch turn.reply {
            case .waiting(let step):
                TypingDots(step: step)
            case .streaming(let text):
                advice(text).accessibilityHidden(true)
            case .answered(let text, let card):
                if !text.isEmpty { advice(text).textSelection(.enabled) }
                if let card {
                    CoachProposal(card: card, disabled: disabled, error: error, decide: decide)
                }
            case .resolved(let text, let summary, let decision):
                advice(text).textSelection(.enabled)
                CoachReceiptRow(summary: summary, decision: decision)
            case .failed(let failure):
                Label(failure.message, systemImage: "exclamationmark.bubble")
                    .foregroundStyle(Color.inkSecondary)
                if let retry {
                    Button("Nochmal", action: retry).buttonStyle(.bordered).disabled(disabled)
                }
            }
        }
    }

    private func advice(_ text: String) -> some View {
        Text(CoachMarkdown.render(text))
            .foregroundStyle(Color.ink)
            .lineSpacing(3)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct TypingDots: View {
    let step: CoachStep?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.animation(minimumInterval: 0.3, paused: reduceMotion)) { context in
            let active = Int(context.date.timeIntervalSinceReferenceDate / 0.3) % 3
            HStack(spacing: 5) {
                ForEach(0..<3, id: \.self) { index in
                    Circle()
                        .fill(reduceMotion || index == active ? Color.kraftInk : Color.inkTertiary)
                        .frame(width: 8, height: 8)
                }
            }
            .animation(reduceMotion ? nil : .easeInOut(duration: 0.2), value: active)
        }
        .fixedSize()
        .padding(12)
        .background(Color.surface, in: .capsule)
        .accessibilityElement()
        .accessibilityLabel("Der Coach schreibt …")
        .accessibilityValue(step?.hint ?? "")
    }
}
