# SmartSeat Continuation

Stand: 2026-11-23

Dieser Ordner hält den aktuellen Arbeitsstand unabhängig von Codex oder einem
bestimmten Chat fest. Vor neuer Arbeit immer den Live-Status prüfen:

```powershell
openspec list --json
```

## Aktuelle Abhängigkeit

```text
harden-admin-sensor-lifecycle (15/16)
                  |
                  | finaler MQTT- und Scheduler-Vertrag
                  v
add-pico-terminal-simulator (Planung läuft)
```

Der Simulator darf die Software-End-to-End-Abnahme mit einem realen Broker
ermöglichen. Er ersetzt keine Nachweise für Pico-Funk, GPIO, USB-Serial,
Stromversorgung oder reale Pico-SDK/lwIP-Callbacks.

## Offene OpenSpec-Changes

### `add-pico-terminal-simulator`

Status: Planung läuft, noch keine Implementierungs-Tasks.

- Proposal: fertig
- Delta-Specs: bereit, noch offen
- Design: bereit, noch offen
- Tasks: durch Specs und Design blockiert
- Implementierung: noch nicht begonnen

Ziel ist ein plattformübergreifendes Terminalprogramm, das einen Sensor über
den realen MQTT-Pfad simuliert und dabei den finalen Vertrag exakt einhält:
`pico-data`, QoS 1, `retain=false`, Motion-/Heartbeat-Envelopes,
PUBACK-basierte Liveness, Motion-Priorität, Reconnect aus dem aktuellen Zustand
und kein Offline-Replay.

Nächster Schritt: laufende Proposal-Arbeit abschließen und danach prüfen:

```powershell
openspec status --change "add-pico-terminal-simulator" --json
openspec validate add-pico-terminal-simulator --strict
```

Artefakte: `openspec/changes/add-pico-terminal-simulator/`

### `harden-admin-sensor-lifecycle`

Status: 15 von 16 Tasks abgeschlossen.

Offen ist ausschließlich Task 4.3: reale Pico-/Broker-Abnahme für Idle,
Dauerbewegung, Abstecken, WLAN-Ausfall, Broker-Neustart, Reconnect und gemischten
Alt-/Neu-Rollout. Ohne echte Hardware darf dieser Task nicht als erledigt gelten.

Der Terminal-Simulator kann später die MQTT-, Backend-, Health-, Occupancy-,
History- und Dashboard-Anteile reproduzierbar prüfen. Hardwaregebundene Aussagen
bleiben separat offen beziehungsweise optional dokumentiert.

Status prüfen:

```powershell
openspec status --change "harden-admin-sensor-lifecycle" --json
openspec instructions apply --change "harden-admin-sensor-lifecycle" --json
```

Artefakte: `openspec/changes/harden-admin-sensor-lifecycle/`

### `add-building-map-view`

Status: angelegt, aber noch ohne Proposal, Specs, Design oder Tasks.

Dieser Change hat derzeit keinen dokumentierten Implementierungsfortschritt.
Vor weiterer Arbeit klären, ob er fortgesetzt oder als veralteter Entwurf
bereinigt werden soll.

Status prüfen:

```powershell
openspec status --change "add-building-map-view" --json
```

Artefakte: `openspec/changes/add-building-map-view/`

## Pflege

Diese Übersicht aktualisieren, wenn ein Change vorgeschlagen, implementiert,
blockiert, archiviert oder durch eine andere Planung ersetzt wird. OpenSpec bleibt
die fachliche Quelle der Wahrheit; diese Datei ist der Einstiegspunkt für Menschen.
