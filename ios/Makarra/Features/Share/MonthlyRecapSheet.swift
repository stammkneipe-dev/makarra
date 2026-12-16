import SwiftUI
import UIKit

/// Where the recap card's blocks sit on the export canvas. Every frame is built from the safe rect
/// (#304), so text and the lockup never enter Instagram's story chrome; the layout test walks both
/// formats.
struct MonthlyRecapLayout: Equatable {
    let canvas: CGSize
    let safeRect: CGRect
    let titleFrame: CGRect
    let sessionsFrame: CGRect
    let statsFrame: CGRect
    let heatmapFrame: CGRect
    let lockupFrame: CGRect

    init(canvas: CGSize) {
        self.canvas = canvas
        safeRect = ShareSafeZone.rect(in: canvas)
        let pad = (safeRect.width * 0.03).rounded()
        let inner = safeRect.insetBy(dx: pad, dy: pad)
        let gap = (inner.height * 0.03).rounded()
        let title = (inner.height * 0.12).rounded()
        let sessions = (inner.height * 0.24).rounded()
        let stats = (inner.height * 0.12).rounded()
        let lockupHeight = ShareLayout.lockupHeight

        titleFrame = CGRect(x: inner.minX, y: inner.minY, width: inner.width, height: title)
        sessionsFrame = CGRect(x: inner.minX, y: titleFrame.maxY + gap, width: inner.width, height: sessions)
        statsFrame = CGRect(x: inner.minX, y: sessionsFrame.maxY + gap, width: inner.width, height: stats)

        let heatTop = statsFrame.maxY + gap
        let heatBottom = inner.maxY - lockupHeight - gap
        heatmapFrame = CGRect(x: inner.minX, y: heatTop, width: inner.width, height: max(0, heatBottom - heatTop))
        lockupFrame = CGRect(
            x: inner.maxX - ShareLayout.lockupWidth,
            y: inner.maxY - lockupHeight,
            width: ShareLayout.lockupWidth,
            height: lockupHeight
        )
    }
}

/// The shareable month: title, the session count, the month's figures, its calendar, and the lockup.
/// Fixed export sizes, points equal pixels at scale 1.
struct MonthlyRecapCard: View {
    let recap: MonthlyRecap
    let days: [TrainingDay]
    let format: ShareFormat

    var body: some View {
        let layout = MonthlyRecapLayout(canvas: format.size)
        ZStack(alignment: .topLeading) {
            Color.paper
            VStack(alignment: .leading, spacing: 6) {
                Text("Monatsrückblick")
                    .font(.system(size: 44, weight: .bold))
                    .foregroundStyle(Color.kraftInk)
                Text(recap.title())
                    .font(.system(size: 60, weight: .heavy))
                    .foregroundStyle(Color.ink)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
            }
            .frame(width: layout.titleFrame.width, height: layout.titleFrame.height, alignment: .topLeading)
            .offset(x: layout.titleFrame.minX, y: layout.titleFrame.minY)

            VStack(alignment: .leading, spacing: 0) {
                Text(verbatim: String(recap.sessions))
                    .font(.system(size: 170, weight: .heavy, design: .rounded).monospacedDigit())
                    .foregroundStyle(Color.kraft)
                    .lineLimit(1)
                    .minimumScaleFactor(0.4)
                Text("Trainings")
                    .font(.system(size: 44, weight: .semibold))
                    .foregroundStyle(Color.inkSecondary)
            }
            .frame(width: layout.sessionsFrame.width, height: layout.sessionsFrame.height, alignment: .topLeading)
            .offset(x: layout.sessionsFrame.minX, y: layout.sessionsFrame.minY)

            Text(figures)
                .font(.system(size: 38, weight: .medium))
                .foregroundStyle(Color.ink)
                .lineLimit(2)
                .frame(width: layout.statsFrame.width, height: layout.statsFrame.height, alignment: .topLeading)
                .offset(x: layout.statsFrame.minX, y: layout.statsFrame.minY)

            monthGrid
                .frame(width: layout.heatmapFrame.width, height: layout.heatmapFrame.height, alignment: .center)
                .offset(x: layout.heatmapFrame.minX, y: layout.heatmapFrame.minY)

            BrandLockup(text: .black)
                .frame(width: layout.lockupFrame.width, height: layout.lockupFrame.height, alignment: .trailing)
                .offset(x: layout.lockupFrame.minX, y: layout.lockupFrame.minY)
        }
        .frame(width: format.size.width, height: format.size.height)
        .environment(\.colorScheme, .light)
    }

    /// "12 Trainingstage · 480 Minuten · 5 Tage Serie"; an empty part drops out.
    private var figures: String {
        [
            String(localized: "\(recap.activeDays) Trainingstage"),
            recap.minutes > 0 ? String(localized: "\(recap.minutes) Minuten") : nil,
            recap.longestStreak > 1 ? String(localized: "\(recap.longestStreak) Tage Serie") : nil,
        ]
        .compactMap(\.self)
        .joined(separator: " · ")
    }

    private var monthGrid: some View {
        let weeks = recap.heatWeeks(days)
        let frame = MonthlyRecapLayout(canvas: format.size).heatmapFrame
        let gap: CGFloat = 6
        let cell = min(
            (frame.width - CGFloat(max(0, weeks.count - 1)) * gap) / CGFloat(max(1, weeks.count)),
            (frame.height - 6 * gap) / 7
        )
        return HStack(alignment: .top, spacing: gap) {
            ForEach(weeks) { week in
                VStack(spacing: gap) {
                    ForEach(0..<7, id: \.self) { index in
                        if let day = week.days[index] {
                            RoundedRectangle(cornerRadius: 3)
                                .fill(levelColor(day.level))
                                .frame(width: cell, height: cell)
                        } else {
                            Color.clear.frame(width: cell, height: cell)
                        }
                    }
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(String(localized: "Trainingskalender \(recap.title())"))
    }

    private func levelColor(_ level: Int) -> Color {
        switch level {
        case 0: Color.hairline
        case 1: Color.kraft.opacity(0.25)
        case 2: Color.kraft.opacity(0.5)
        case 3: Color.kraft.opacity(0.75)
        default: Color.kraft
        }
    }
}

/// The recap preview with share and save, opened from the stats screen.
struct MonthlyRecapSheet: View {
    let days: [TrainingDay]
    let month: CalendarDate
    @Environment(\.dismiss) private var dismiss
    @State private var format = ShareFormat.story
    @State private var rendered: SharedImage?
    @State private var saveResult: ShareExport.SaveResult?

    private var recap: MonthlyRecap { .from(days: days, month: month) }

    var body: some View {
        NavigationStack {
            VStack(spacing: Theme.Space.section) {
                MonthlyRecapCard(recap: recap, days: days, format: format)
                    .scaledToFit()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color.paper)
                Picker("Format", selection: $format) {
                    ForEach(ShareFormat.allCases) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                actions
            }
            .padding(Theme.Space.edge)
            .background(Color.paper)
            .navigationTitle("Monatsrückblick")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Fertig") { dismiss() }
                }
            }
            .task(id: format) {
                rendered = ShareExport.render(recap: recap, days: days, format: format)
            }
            .alert(saveTitle, isPresented: saveAlertShown) {
                Button("OK") { saveResult = nil }
            } message: {
                Text(saveMessage)
            }
        }
    }

    @ViewBuilder
    private var actions: some View {
        if let rendered {
            HStack(spacing: Theme.Space.row) {
                ShareLink(
                    item: rendered,
                    preview: SharePreview(
                        "Monatsrückblick",
                        image: Image(uiImage: UIImage(data: rendered.png) ?? UIImage())
                    )
                ) {
                    Label("Teilen", systemImage: "square.and.arrow.up")
                }
                .buttonStyle(.glass)

                Button {
                    Task { saveResult = await ShareExport.saveToPhotos(rendered) }
                } label: {
                    Label("In Fotos sichern", systemImage: "photo.badge.arrow.down")
                }
                .buttonStyle(.glass)
            }
        } else {
            ProgressView()
        }
    }

    private var saveAlertShown: Binding<Bool> {
        Binding(get: { saveResult != nil }, set: { if !$0 { saveResult = nil } })
    }

    private var saveTitle: String {
        switch saveResult {
        case .saved: String(localized: "In Fotos gesichert")
        case .denied: String(localized: "Kein Zugriff auf Fotos")
        case .failed, nil: String(localized: "Nicht gesichert")
        }
    }

    private var saveMessage: String {
        switch saveResult {
        case .saved: String(localized: "Das Bild liegt jetzt in deiner Mediathek.")
        case .denied: String(localized: "Erlaube Makarra in den Einstellungen, Fotos hinzuzufügen.")
        case .failed, nil: String(localized: "Das Bild konnte nicht gesichert werden. Versuch es noch einmal.")
        }
    }
}
