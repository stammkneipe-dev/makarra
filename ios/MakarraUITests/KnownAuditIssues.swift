/// What the audit finds today that the app can't fix with a modifier (#204, #238), by screen, audit
/// type and, where the audit names one, element label. A listed element passes; any other element
/// of the same type on the same screen fails. Issues the audit reports without an element are
/// matched by screen and type only. Remove a line when its fix lands.
enum KnownAuditIssues {
    static func key(screen: String, type: UInt64, element: String?) -> String {
        guard let element, !element.isEmpty else { return "\(screen)|\(type)" }
        return "\(screen)|\(type)|\(element)"
    }

    static let all: Set<String> = [
        // contrast. System colours, accepted for good (#239; Increase Contrast raises them): plain
        // `Section` headers ("Profil", "Training", "Heute", "Wiegungen", "Fahrten", "Schwimmen", exercise
        // names), ContentUnavailableView text on Kraft leer, the destructive "Verwerfen". Glass: text
        // measured against the blurred backdrop, not its own fill: white on kraftFill ("Anmelden",
        // "Training planen", the "Satz erledigt" subtitle), the toolbar item "Bearbeiten", and whatever
        // scrolled under the tab bar or the floating bar (weekday letters, "Eigene Übungen", the settings
        // footer, a set label ("Satz 1"), "Rudern vorgebeugt", "nicht gemacht", "Gestern"). The one-line set
        // rows leave the glass "Überspringen" over the list's paper and finish row; without an element: the
        // same rows half under the floating bar, which the audit only names as nodes.
        "Einstellungen|1|Die Standardpause gilt für freies Training und hinzugefügte Übungen, Pläne bringen ihre eigene mit. Gong und Vibration spielen auch im Lautlos-Modus, solange die App läuft. Aufwärmsätze vorschlagen setzt vor jede Kraftübung mit Gewicht leere Stange, 50, 70 und 85 % des Arbeitsgewichts. Aufwärmsätze zählen nicht in Bestleistungen und Statistiken.",
        "Einstellungen|1|Eigene Übungen",
        "Einstellungen|1|Profil",
        "Einstellungen|1|Training",
        "Einstellungen AX XXXL|1|Kraft-Ziel pro Woche",
        "Kraft leer|1|Di",
        "Kraft leer|1|Do",
        "Kraft leer|1|Fr",
        "Kraft leer|1|Letzte 8 Wochen",
        "Kraft leer|1|Heute ist nichts geplant",
        "Kraft leer|1|Mi",
        "Kraft leer|1|Mo",
        "Kraft leer|1|Ohne Plan starten",
        "Kraft leer|1|Sa",
        "Kraft leer|1|So",
        "Kraft leer|1|Training planen",
        "Kraft live|1",
        "Kraft live|1|Bankdrücken",
        "Kraft live|1|Rudern vorgebeugt",
        "Kraft live|1|Satz 1",
        "Kraft live|1|Pause",
        "Kraft live|1|Pause überspringen",
        "Kraft live AX XXXL|1",
        "Kraft live AX XXXL|1|Rudern vorgebeugt",
        "Login|1|Anmelden oder registrieren",
        "Tracking Gewicht|1|Wiegungen",
        "Tracking Gewicht AX XXXL|1|Weiter",
        "Tracking Rad|1|Fahrten",
        "Tracking Schwimmen|1|Schwimmen",
        "Training|1|Bankdrücken",
        "Training|1|Bearbeiten",
        "Training AX XXXL|1|Bearbeiten",
        "Training AX XXXL|1|nicht gemacht",
        "Verlauf AX XXXL|1|Gestern",
        "Verlauf AX XXXL|1|SCHWIMMEN",
        // elementDetection: text inside the system alert and a settings footer, no element attached.
        "Beenden bestätigen|2",
        "Einstellungen|2",
        // hitRegion: rows partly under the floating bar, measured by their visible slice; without
        // the bar the audit finds none (#238). Not a control size, and the audit gives no element, or
        // in some runs the label of the set row's text ("Satz 3"), which is no control.
        "Kraft live|4",
        "Kraft live|4|Satz 3",
        // The plate caption (ADR-029) is static text; the audit measures its slice as a control.
        "Kraft live|4|pro Seite 20 Kilogramm.",
        "Kraft live AX XXXL|4|pro Seite 20 Kilogramm.",
        // dynamicType: `typeRole` fonts scale with Dynamic Type (ScaledMetric, see ProjectTests), the
        // audit misreads them, and switching to text styles did not clear them (#204). The set number
        // ("3", read by VoiceOver as "Satz 3") and the chips' digits and units ("8", "WH", "60", "kg") show up in some runs only. Also the system alert labels and the glass toolbar's
        // "Verwerfen" and "Bearbeiten", which the app can't restyle, and the list's body-style
        // "Training beenden · 1 Satz", on screen at the default size now that set rows are one line.
        "Beenden bestätigen|65536",
        "Beenden bestätigen|65536|Noch 4 Sätze offen. Offene Sätze werden nicht gespeichert.",
        "Beenden bestätigen|65536|Training beenden?",
        "Beenden bestätigen AX XXXL|65536",
        "Beenden bestätigen AX XXXL|65536|Noch 4 Sätze offen. Offene Sätze werden nicht gespeichert.",
        "Beenden bestätigen AX XXXL|65536|Training beenden?",
        "Einstellungen|65536|Aufwärmsätze vorschlagen",
        "Einstellungen|65536|Gong bei Pausenende",
        "Einstellungen|65536|Speichern",
        "Einstellungen|65536|Training",
        "Einstellungen|65536|Vibration bei Pausenende",
        "Kraft leer|65536|2/3",
        "Kraft leer|65536|Diese Woche",
        "Kraft leer|65536|Kraft diese Woche",
        "Kraft live|65536|60",
        "Kraft live|65536|Satz erledigt",
        "Kraft live AX XXXL|65536|Satz erledigt",
        "Kraft live|65536|8",
        "Kraft live|65536|3",
        "Kraft live|65536|WH",
        "Kraft live|65536|kg",
        "Kraft live AX XXXL|65536|60",
        "Kraft live AX XXXL|65536|8",
        "Kraft live AX XXXL|65536|3",
        "Kraft live AX XXXL|65536|WH",
        "Kraft live AX XXXL|65536|kg",
        // Native Text(timerInterval:) reports this even with title3 and no size cap.
        // testLargeRestCountdownStaysInsideItsTile proves AX growth and containment; scope to its ID.
        "Kraft live|65536|workout.rest-countdown",
        "Kraft live AX XXXL|65536|workout.rest-countdown",
        // #259: the API-key explanation in the token section's footer; a system .caption fails
        // the same probe, so this is the audit's known misread of footer text, not a fixed font.
        "Login|65536|Für die App brauchst du keinen API-Schlüssel. Schlüssel sind für Coach-Bots und MCP-Verbindungen gedacht.",
        "Tracking Gewicht|65536|+0,0 kg im Fenster",
        "Tracking Gewicht|65536|84,2 kg",
        "Tracking Gewicht|65536|Gestern",
        "Tracking Gewicht|65536|Wiegungen",
        "Tracking Rad|65536|1",
        "Tracking Rad|65536|62",
        "Tracking Rad|65536|62 min · 28,4 km",
        "Tracking Rad|65536|Fahrten",
        "Tracking Rad|65536|Fahrten diese Woche",
        "Tracking Rad|65536|Gestern",
        "Tracking Rad|65536|Minuten diese Woche",
        "Tracking Rad|65536|RAD",
        "Tracking Schwimmen|65536|1",
        "Tracking Schwimmen|65536|1.500",
        "Tracking Schwimmen|65536|40",
        "Tracking Schwimmen|65536|40 min · 1.500 m · 2:40 /100 m · 60 Bahnen",
        "Tracking Schwimmen|65536|Einheiten diese Woche",
        "Tracking Schwimmen|65536|Gestern",
        "Tracking Schwimmen|65536|Meter",
        "Tracking Schwimmen|65536|Minuten",
        "Tracking Schwimmen|65536|SCHWIMMEN",
        "Tracking Schwimmen|65536|Schwimmen",
        "Training|65536|Bearbeiten",
        "Training AX XXXL|65536|Bearbeiten",
        // textClipped: the system's inline navigation title ("Oberkörper A") and system buttons
        // ("Anmelden", "Training planen", "Speichern", a Toggle label) that the audit predicts would
        // clip at sizes beyond the one tested; at AX XXXL they wrap. The swim summary is lineLimit(2)
        // at default size and 4 lines at AX sizes. The set number has its own line
        // at AX sizes and may wrap there ("3", some runs). Without a label: rows under the floating bar.
        "Einstellungen|131072|Speichern",
        "Einstellungen|131072|Vibration bei Pausenende",
        "Kraft leer|131072|Training planen",
        "Kraft live|131072",
        "Kraft live|131072|Oberkörper A",
        "Kraft live AX XXXL|131072",
        "Kraft live AX XXXL|131072|Oberkörper A",
        "Kraft live AX XXXL|131072|3",
        "Tracking Schwimmen|131072|40 min · 1.500 m · 2:40 /100 m · 60 Bahnen",
        "Verlauf|131072|40 min · 1.500 m · 2:40 /100 m · 60 Bahnen",
        // The live bar's own small texts (#310, #313, #317) and the week letters of the capped
        // Kraft chart, all `typeRole` fonts that scale but the audit misreads.
        "Kraft live|65536|Pause",
        // The bar keeps the set number on one line with a non-breaking space.
        "Kraft live|65536|Bankdrücken · Satz\u{00A0}2",
        "Kraft live AX XXXL|65536|Bankdrücken · Satz\u{00A0}2",
        "Kraft live|65536|Als Nächstes",
        "Kraft live|65536|Gewicht",
        "Kraft live|65536|1 von 5 Sätzen erledigt",
        "Kraft live|65536|Trainingsoptionen",
        "Kraft live AX XXXL|65536|Pause",
        "Kraft live AX XXXL|65536|Als Nächstes",
        "Kraft live AX XXXL|65536|Gewicht",
        "Kraft live AX XXXL|65536|1 von 5 Sätzen erledigt",
        "Kraft live AX XXXL|65536|Trainingsoptionen",
        "Kraft leer|65536|Mo",
        "Kraft leer|65536|Di",
        "Kraft leer|65536|Mi",
        "Kraft leer|65536|Do",
        "Kraft leer|65536|Fr",
        "Kraft leer|65536|Sa",
        "Kraft leer|65536|So",
        "Kraft leer AX XXXL|65536|Mo",
        "Kraft leer AX XXXL|65536|Di",
        "Kraft leer AX XXXL|65536|Mi",
        "Kraft leer AX XXXL|65536|Do",
        "Kraft leer AX XXXL|65536|Fr",
        "Kraft leer AX XXXL|65536|Sa",
        "Kraft leer AX XXXL|65536|So",
    ]
}
