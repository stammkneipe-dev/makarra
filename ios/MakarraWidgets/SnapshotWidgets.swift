import SwiftUI
import WidgetKit

struct SnapshotEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot?
}

/// One entry from the stored snapshot. The app reloads the timelines after every write, so a long
/// refresh policy is enough; the hourly entry only catches a new week while the app is closed.
struct SnapshotProvider: TimelineProvider {
    var store = WidgetSnapshotStore()

    func placeholder(in context: Context) -> SnapshotEntry {
        SnapshotEntry(date: Date(), snapshot: .sample)
    }

    func getSnapshot(in context: Context, completion: @escaping (SnapshotEntry) -> Void) {
        completion(SnapshotEntry(date: Date(), snapshot: context.isPreview ? .sample : store.load()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<SnapshotEntry>) -> Void) {
        completion(Self.timeline(snapshot: store.load(), now: Date()))
    }

    static func timeline(snapshot: WidgetSnapshot?, now: Date) -> Timeline<SnapshotEntry> {
        Timeline(entries: [SnapshotEntry(date: now, snapshot: snapshot)], policy: .after(now.addingTimeInterval(3600)))
    }
}

struct WeekWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetKind.week, provider: SnapshotProvider()) { entry in
            WeekWidgetView(week: entry.snapshot?.week?.current(now: entry.date))
                .containerBackground(Color.surface, for: .widget)
        }
        .configurationDisplayName("Woche")
        .description("Krafttrainings dieser Woche und dein Ziel.")
        .supportedFamilies([.systemSmall, .systemMedium, .accessoryCircular])
    }
}

struct WeightWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: WidgetKind.weight, provider: SnapshotProvider()) { entry in
            WeightWidgetView(weight: entry.snapshot?.weight)
                .containerBackground(Color.surface, for: .widget)
        }
        .configurationDisplayName("Gewicht")
        .description("Deine letzte Wiegung und die Veränderung.")
        .supportedFamilies([.systemSmall, .accessoryRectangular])
    }
}

private struct WeekRing: View {
    let week: WidgetSnapshot.Week
    let lineWidth: CGFloat

    var body: some View {
        ZStack {
            Circle().stroke(Color.inkSecondary.opacity(0.25), lineWidth: lineWidth)
            Circle()
                .trim(from: 0, to: week.fraction)
                .stroke(Color.kraft, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                .rotationEffect(.degrees(-90))
            Text("\(week.strengthDone)/\(week.target)")
                .font(.system(.title3, design: .rounded, weight: .bold).monospacedDigit())
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .padding(lineWidth)
        }
        .widgetAccentable()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Kraft diese Woche: \(week.strengthDone) von \(week.target)")
    }
}

struct WeekWidgetView: View {
    let week: WidgetSnapshot.Week?
    @Environment(\.widgetFamily) private var family
    /// The ring grows with the digits inside it; the widget's height caps it.
    @ScaledMetric(relativeTo: .title3) private var mediumRing: CGFloat = 96
    @ScaledMetric(relativeTo: .title3) private var smallRing: CGFloat = 72
    @ScaledMetric(relativeTo: .title3) private var mediumTrack: CGFloat = 10
    @ScaledMetric(relativeTo: .title3) private var smallTrack: CGFloat = 8

    var body: some View {
        if let week {
            switch family {
            case .accessoryCircular:
                Gauge(value: week.fraction) {
                    Image(systemName: "dumbbell.fill")
                } currentValueLabel: {
                    Text("\(week.strengthDone)/\(week.target)")
                }
                .gaugeStyle(.accessoryCircularCapacity)
                .accessibilityLabel("Kraft diese Woche: \(week.strengthDone) von \(week.target)")
            case .systemMedium:
                HStack(spacing: 16) {
                    WeekRing(week: week, lineWidth: mediumTrack)
                        .frame(maxWidth: mediumRing, maxHeight: mediumRing)
                        .aspectRatio(1, contentMode: .fit)
                    WeekDetails(week: week)
                    Spacer(minLength: 0)
                }
            default:
                VStack(alignment: .leading, spacing: 8) {
                    WeekRing(week: week, lineWidth: smallTrack)
                        .frame(maxWidth: smallRing, maxHeight: smallRing)
                        .aspectRatio(1, contentMode: .fit)
                        .layoutPriority(-1)
                    Text(week.metTarget ? "Ziel erreicht" : "Kraft diese Woche")
                        .font(.footnote)
                        .foregroundStyle(week.metTarget ? Color.kraft : Color.inkSecondary)
                        .lineLimit(2)
                        .minimumScaleFactor(0.8)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
        } else {
            EmptySnapshot(symbol: "dumbbell")
        }
    }
}

private struct WeekDetails: View {
    let week: WidgetSnapshot.Week

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Kraft diese Woche")
                .font(.subheadline)
                .foregroundStyle(Color.inkSecondary)
            if week.metTarget {
                Text("Ziel erreicht")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Color.kraft)
            } else {
                Text("Noch \(week.target - week.strengthDone) offen")
                    .font(.footnote)
                    .foregroundStyle(Color.ink)
            }
            Label("\(week.rides) \(week.rides == 1 ? "Fahrt" : "Fahrten")", systemImage: "bicycle")
                .font(.footnote.monospacedDigit())
                .foregroundStyle(Color.rad)
        }
    }
}

struct WeightWidgetView: View {
    let weight: WidgetSnapshot.Weight?
    @Environment(\.widgetFamily) private var family

    var body: some View {
        if let weight {
            switch family {
            case .accessoryRectangular:
                VStack(alignment: .leading, spacing: 2) {
                    Label("Gewicht", systemImage: "scalemass.fill").font(.footnote)
                    Text(WidgetFormat.kg(weight.kg)).font(.headline.monospacedDigit()).widgetAccentable()
                    if let delta = WidgetFormat.delta(weight.deltaKg) { Text(delta).font(.footnote.monospacedDigit()) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            default:
                VStack(alignment: .leading, spacing: 6) {
                    Label("Gewicht", systemImage: "scalemass.fill")
                        .font(.caption)
                        .foregroundStyle(Color.inkSecondary)
                    Spacer(minLength: 0)
                    Text(WidgetFormat.kg(weight.kg))
                        .font(.system(.title, design: .rounded, weight: .bold).monospacedDigit())
                        .foregroundStyle(Color.stahl)
                        .minimumScaleFactor(0.6)
                        .widgetAccentable()
                    if let delta = WidgetFormat.delta(weight.deltaKg) {
                        Text(delta)
                            .font(.footnote.monospacedDigit())
                            .foregroundStyle(Color.inkSecondary)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
        } else {
            EmptySnapshot(symbol: "scalemass")
        }
    }
}

private struct EmptySnapshot: View {
    let symbol: String

    var body: some View {
        VStack(spacing: 4) {
            Image(systemName: symbol).accessibilityHidden(true)
            Text("Öffne Makarra").font(.caption)
        }
        .foregroundStyle(Color.inkSecondary)
    }
}

enum WidgetFormat {
    static func kg(_ value: Double, locale: Locale = .current) -> String {
        value.formatted(.number.precision(.fractionLength(1)).locale(locale)) + " kg"
    }

    static func delta(_ value: Double?, locale: Locale = .current) -> String? {
        guard let value else { return nil }
        return value.formatted(.number.precision(.fractionLength(1)).sign(strategy: .always()).locale(locale)) + " kg"
    }
}

#Preview("Woche klein", as: .systemSmall) { WeekWidget() } timeline: { SnapshotEntry(date: .now, snapshot: .sample) }
#Preview("Woche mittel", as: .systemMedium) { WeekWidget() } timeline: { SnapshotEntry(date: .now, snapshot: .sample) }
#Preview("Woche rund", as: .accessoryCircular) { WeekWidget() } timeline: { SnapshotEntry(date: .now, snapshot: .sample) }
#Preview("Gewicht klein", as: .systemSmall) { WeightWidget() } timeline: { SnapshotEntry(date: .now, snapshot: .sample) }
#Preview("Gewicht Sperrbildschirm", as: .accessoryRectangular) { WeightWidget() } timeline: { SnapshotEntry(date: .now, snapshot: .sample) }
#Preview("Leer", as: .systemSmall) { WeekWidget() } timeline: { SnapshotEntry(date: .now, snapshot: nil) }
