# ADR-033: Traineranfragen und Pläne für Sportler

Status: vorgeschlagen, 2026-12-14

## Kontext

Jedes Konto kann andere beim Training begleiten. Bei einer Einladung nach ADR-015 teilt der Absender eigene Daten. Bei einer Traineranfrage gibt erst der Empfänger Daten frei. Eine Vorschau, auch durch einen Messenger, darf keine Freigabe erteilen.

## Entscheidung

Migration `0030` legt `share_requests` neben `share_invitations` an. So kann selbst ein älterer Worker bei einem Rollback eine Anfrage nicht als Freigabe in Gegenrichtung lesen. Die Tabelle hat keinen Empfänger. Eine unabhängige UUID dient zum Zurückziehen. Nur der SHA-256-Hash des zufälligen 32-Byte-Codes liegt in D1. Der Link gilt einmal für sieben Tage. Der bestehende Login-Rückweg über `ft_share` bleibt erhalten.

Der Sportler sieht Name, E-Mail und angefragte Bereiche, kann Bereiche abwählen oder ablehnen. Nur angemeldete Konten mit passendem Origin dürfen per POST entscheiden. Eine bedingte D1-Änderung schließt parallele Annahme, Ablehnung und Rücknahme aus. Die Liste offener Links enthält keine Empfängerdaten.

Mehrere Keto-Tupel sind keine gemeinsame Transaktion. Vor dem Schreiben prüft Makarra bestehende Rechte und lässt sie unangetastet. Schlägt ein Schreibzugriff fehl, entfernt Makarra neue Tupel, bevor der Link wieder verwendbar ist. Ist die Rücknahme ungewiss, bleibt der Link gesperrt. Die Seite verweist dann auf die Freigaben im Konto.

Keto bleibt die einzige Quelle für Rechte. Eine zweite Rechteverwaltung in D1 müsste Widerruf, Verlassen und Kontolöschung synchronisieren. Training und Körpergewicht bleiben reine Leserechte. Für Pläne ist das Objekt die Nutzer-ID des Sportlers, das Subjekt die des Trainers. Vor dem Worker braucht `identity/config/keto/namespaces.ts` direkt nach `MakarraBodyweight` diese Ergänzung:

```diff
+class MakarraPlans implements Namespace {
+  related: {
+    editors: User[]
+  }
+
+  permits = {
+    edit: (ctx: Context): boolean => this.related.editors.includes(ctx.subject),
+  }
+}
```

`identity/compose.prod.yaml` und `deploy/README.md` erlauben GET auf `/relation-tuples/check/openapi` und `/relation-tuples`, PUT und DELETE auf `/admin/relation-tuples`. Die Regeln prüfen Methode und Pfad, nicht den Namespace. Das Gate braucht keine Änderung.

## Folgen

Web, REST und MCP prüfen `edit` bei jedem Zugriff. Ohne Recht gilt 404, bei Ausfall 503 ohne Schreibzugriff. `plans.user_id` bleibt der Sportler. `created_by_user_id` begrenzt Liste, Änderung und Löschung zusätzlich auf den Autor. Nur offene Pläne (`status='planned'`) darf der Trainer ändern oder löschen. Trainer dürfen Katalogübungen verwenden und Datum, Titel sowie Notizen ändern, aber keine Einheiten verknüpfen. Ein Widerruf entfernt das Tupel, nicht die Pläne. Bei Kontolöschung des Trainers setzt D1 den Autor auf `NULL`. Apps zeigen `created_by_name` optional an. Alte Antworten ohne Autor bleiben gültig.
