# ADR-028: History umgeschrieben auf die private Mailadresse

Status: angenommen, 2026-12-14

## Kontext

Makarra ist ein privates Projekt. Viele Commits trugen als Autor, Committer oder im `Signed-off-by` eine dienstliche Adresse. Bevor das Repository öffentlich wird, soll nur die private Adresse in der Historie stehen.

## Entscheidung

Die Historie von `main` und `docs/app-hydra-sessions` wurde mit `git filter-repo --sensitive-data-removal` umgeschrieben. Eine Mailmap ersetzt Autor und Committer, `--replace-message` und `--replace-text` ersetzen die Adresse in Commit-Nachrichten und Dateien. Gemergte Branches wurden vorher gelöscht. Der Inhalt jedes Commits blieb gleich; `.mailmap` hat jetzt nur noch eine Zeile.

Alle Commit-Hashes haben sich geändert. Die Guard-Tests, die auf festen Commits arbeiten, zeigen auf die neuen Hashes derselben Commits (Guard, Vitest, ADR-024, ADR-025, `decisions.tsv`). `scripts/find-old-hashes` war ein einmaliges Werkzeug außerhalb des Repos.

## Abgelehnt

- Nur `.mailmap`: zeigt die Adresse in `git log` nicht mehr an, entfernt sie aber nicht aus den Commits.
- Ein neues Repository: hätte Issues und Pull Requests verloren.

## Folgen

- Alte Hashes in Issues, Pull-Request-Texten und Commit-Nachrichten zeigen ins Leere.
- GitHub behält die alten Commits unter `refs/pull/*`. Diese Refs sind schreibgeschützt; nur GitHub Support kann sie dereferenzieren und Caches leeren.
- Alte Klone dürfen nicht mehr gepusht werden. Neu klonen.
- Die Änderungen an `scripts/guard/**` und `vitest.config.ts` betreffen nur Commit-Hashes, keine Regel.
