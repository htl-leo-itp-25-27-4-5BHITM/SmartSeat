# SmartSeat Continuation

Stand 2026-11-30

Den aktuellen OpenSpec-Stand zeigt `openspec list --json`. Die
Hauptspezifikationen stehen unter [`openspec/specs/`](../openspec/specs/).

## Sensorprotokoll und Simulator

Die Anforderungen für Sensor-Health und den Pico-Terminalsimulator sind in
den Hauptspezifikationen übernommen. Der Simulator prüft den MQTT-Vertrag und
den Softwarepfad über einen realen Broker bis zum Dashboard.

- [Archivierter Sensor-Lifecycle-Change](../openspec/changes/archive/2026-11-30-harden-admin-sensor-lifecycle/)
- [Archivierter Simulator-Change](../openspec/changes/archive/2026-11-25-add-pico-terminal-simulator/)
- [Software-Abnahme mit Simulator](../project/pico-terminal-simulator/docs/end-to-end-acceptance.md)

## Live-Belegung

Der öffentliche Chart zeigt heute laufende und abgeschlossene Belegungen.
Die Software-Abnahme mit Simulator, Broker und Browser ist abgeschlossen.
[Archivierter Chart-Change](../openspec/changes/archive/2026-11-30-add-live-occupancy-chart/)

## Offene Hardwareabnahme

Aufgabe 4.3 des Sensor-Lifecycle-Changes benötigt einen dokumentierten Lauf
mit einem echten Pico und Broker. Zu prüfen sind Leerlauf, Dauerbewegung,
Abstecken, WLAN-Ausfall, Broker-Neustart, Wiederverbindung und der gemischte
Alt-/Neu-Rollout. Der Nachweis umfasst Broker-Traces und die beobachteten
Dashboard-Statuswechsel. [Aufgabe 4.3](../openspec/changes/archive/2026-11-30-harden-admin-sensor-lifecycle/tasks.md)
