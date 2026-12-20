# ADR-039: KI-Coach in Makarra

Status: angenommen, 19.12.2026. Details: [Entwurf und Betrieb](../design/coach-agent.md).

Der KI-Coach ist eine Funktion für das eigene Training. Der menschliche Trainer aus ADR-033 behält seine eigenen Rechte und Wege. Der KI-Coach erbt keine Freigaben.

## Entscheidung

Der Worker spricht per `fetch` mit genau einem OpenAI-kompatiblen Endpunkt. URL, Schlüssel und Modell kommen aus der Umgebung. Start: Vercel AI Gateway, `deepseek/deepseek-v4.1-flash` über Wafer, ausschließlich Token Pass. `v4-flash` gehört nicht zum Pass. Kein zweiter Anbieter, Modellwechsel oder Rückgriff auf bezahltes Guthaben bei Fehlern. Ein Betreiber kann das Ziel über die Umgebung ändern; ein anderer Endpunkt braucht eine neue Einwilligung.

Token-Pass-Nutzung geprüft und für diesen Fall erlaubt: Vercel nennt ausdrücklich „applications on any host“. Makarra nutzt das Modell für die eigene Funktion. Das Verbot, Dritten Zugang per Proxy zu gewähren, betrifft den Weiterverkauf des Zugangs als API. Makarra stellt keine solche API bereit.

Bei 5 US-Dollar für bis zu 100 US-Dollar Tokenwert stehen pro Fünfstundenfenster höchstens 20 % (20 US-Dollar) zur Verfügung. Listenpreis je Million Eingabe-/Cache-/Ausgabetokens ca. 0,15/0,003/0,60 US-Dollar. Beispiel: 10.000 Eingabe- und 1.000 Ausgabetokens kosten 0,0021 US-Dollar. Mit Werkzeugaufrufen rechnen wir mit ca. 0,002–0,01 US-Dollar pro Nachricht. 50 Nachrichten pro Person kosten damit etwa 0,10–0,50 US-Dollar am Tag. 1.000 Nachrichten insgesamt begrenzen Ausreißer auf geschätzt 2–10 US-Dollar am Tag. Das ist eine Notbremse, keine Garantie für einen ganzen Monat. Die tatsächliche Passgrenze gilt zuerst.

Ein kurzer Aufruf desselben Modells prüft das Thema, bevor der Coach Verlauf oder Werkzeuge erhält. Auch Ablehnungen zählen. Das Modell darf Änderungen nur vorschlagen. Der Server prüft Ziel und Parameter und erstellt die Karte. Nur eine gesonderte Bestätigung löst die Aktion aus. Eine vollständige JSON-Antwort statt Streaming erlaubt diese Prüfung vor der Anzeige und hält beide Clients einfach.

Einwilligung nach Art. 9 DSGVO und Apple 5.1.2(i) vor der ersten Übermittlung. Der Worker speichert nur den Gesprächsinhalt für 30 Tage, keine Werkzeugprotokolle. Widerruf löscht Verlauf und ausstehende Aktionen. Start nur für freigeschaltete Konten. Offen vor breiter Freigabe: Standort des Unterauftragsverarbeiters Wafer und Rechtsgrundlage des EU-US-Transfers klären.
