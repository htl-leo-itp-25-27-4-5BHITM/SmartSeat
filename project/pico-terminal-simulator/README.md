# SmartSeat Pico terminal simulator

This standalone Java 21 program represents exactly one SmartSeat sensor per process. It publishes through a real MQTT broker into the unchanged application path:

`simulator -> MQTT broker -> existing Quarkus backend -> /ws/seats -> existing dashboard`

It does not use Quarkus, the Pico SDK, physical hardware, a simulator-specific backend route, or a second transport. The only MQTT topic is `pico-data`, every publication uses QoS 1 and `retain=false`, and broker PUBACK means only broker acknowledgment—not backend processing.

## Build and run

Install a Java 21 or newer JDK. The Maven wrapper downloads Maven itself.

Windows PowerShell:

```powershell
cd project\pico-terminal-simulator
.\mvnw.cmd test
.\mvnw.cmd package
$env:SMARTSEAT_SIM_BROKER_HOST = '127.0.0.1'
$env:SMARTSEAT_SIM_SEAT_ID = '1'
java -jar .\target\pico-terminal-simulator.jar
```

Linux or macOS:

```sh
cd project/pico-terminal-simulator
sh ./mvnw test
sh ./mvnw package
export SMARTSEAT_SIM_BROKER_HOST=127.0.0.1
export SMARTSEAT_SIM_SEAT_ID=1
java -jar ./target/pico-terminal-simulator.jar
```

`java -jar target/pico-terminal-simulator.jar --help` works without a broker. Configuration is validated before an MQTT client is created.

## Configuration

Command-line values override matching environment values. Broker host and seat id are required; the other values have defaults or are optional.

| CLI option | Environment | Default/meaning |
| --- | --- | --- |
| `--broker-host` | `SMARTSEAT_SIM_BROKER_HOST` | Required broker DNS name or address |
| `--broker-port` | `SMARTSEAT_SIM_BROKER_PORT` | `1883` |
| `--username` | `SMARTSEAT_SIM_USERNAME` | Optional |
| `--password` | `SMARTSEAT_SIM_PASSWORD` | Optional |
| `--seat-id` | `SMARTSEAT_SIM_SEAT_ID` | Required positive integer encoded as a string |
| `--motion-refresh` | `SMARTSEAT_SIM_MOTION_REFRESH` | `PT5S` |
| `--liveness` | `SMARTSEAT_SIM_LIVENESS` | `PT10S` |
| `--mode envelope|legacy` | `SMARTSEAT_SIM_MODE` | `envelope`; `--legacy` is an alias |
| `--log-level info|debug` | `SMARTSEAT_SIM_LOG_LEVEL` | `info`; `--debug` is an alias |
| `--scenario NAME_OR_FILE` | `SMARTSEAT_SIM_SCENARIO` | Interactive terminal when absent |
| `--evidence PATH` | `SMARTSEAT_SIM_EVIDENCE` | Disabled; destination must not exist |

Credentials are centrally redacted, but a CLI password can still remain in shell history or process inspection. Prefer environment injection from a non-committed secret source. Do not paste real credentials into command examples, evidence, issue reports, or test names. An anonymous broker needs neither credential variable.

## Exact wire contracts

Envelope motion:

```json
{"messageType":"motion","data":{"id":"1","motion":true}}
```

Envelope heartbeat:

```json
{"messageType":"heartbeat","data":{"id":"1"}}
```

Explicit legacy motion:

```json
{"id":"1","motion":true}
```

The simulator never publishes `motion=false`. Envelope mode uses broker-confirmed motion as liveness and sends a heartbeat only when motion has not satisfied the liveness deadline. Legacy mode emits only motion-on and active refreshes: it has no heartbeat, envelope, or invented liveness message.

## Interactive operation

Supported commands are:

```text
motion on
motion off
disconnect
reconnect
status
quit
help
```

`disconnect` intentionally stays offline. `reconnect` starts a fresh disposable MQTT session and publishes only current state: motion when active, otherwise an envelope heartbeat; inactive legacy mode emits nothing. Offline transitions and failed/unconfirmed publications are not replayed.

Useful interactive runs:

```powershell
# Idle: start the process and leave motion off to observe the PT10S heartbeat cadence.
java -jar .\target\pico-terminal-simulator.jar

# Continuous motion: enter "motion on" and leave it on for PT5S refreshes.
# Intentional outage: enter "disconnect", change motion, then enter "reconnect".
```

## Reproducible scenarios

Scenario files are line-oriented. They reuse terminal commands and add:

- `wait PT2S`, `wait refresh`, or `wait liveness`
- `await connected PT10S`, `await disconnected PT2S`, `await motion-on PT1S`
- `await publications>=2 PT10S` or `await sessions>=2 PT10S`

Every await is bounded, and the sum of waits and await timeouts may not exceed ten minutes. Malformed/unbounded scenarios fail with a non-zero exit without publishing an arbitrary message.

Distributed names are `idle-heartbeat`, `continuous-motion`, `shared-deadline`, `motion-ending-between-deadlines`, `delayed-reconnect`, `active-reconnect`, `inactive-reconnect`, and `multiple-sessions-no-replay`.

```powershell
java -jar .\target\pico-terminal-simulator.jar --scenario idle-heartbeat
java -jar .\target\pico-terminal-simulator.jar --scenario continuous-motion
java -jar .\target\pico-terminal-simulator.jar --scenario shared-deadline --motion-refresh PT2S --liveness PT2S
java -jar .\target\pico-terminal-simulator.jar --scenario multiple-sessions-no-replay --debug
```

## Logging and evidence

INFO output retains configuration (with credentials redacted), state changes, connection/reconnect events, and failures while routine refreshes/heartbeats remain quiet. DEBUG adds elapsed timing, message kind, purpose, local `publication_queued`, broker `broker_puback`, deadlines, and reconnect details. It never calls PUBACK backend acceptance.

`--evidence target/run.ndjson` creates a new versioned NDJSON file and refuses overwrite. Records can contain `schemaVersion`, UTC time, elapsed milliseconds, run/session, seat, mode, component/event/result, reconnect delay, message kind/purpose, and the non-secret `topic`, `qos`, `retain`, and exact `payload`. They never contain username, password, a credential-bearing URI, environment dump, or connection object.

## Local and external real-broker tests

The local Docker path starts anonymous Mosquitto on host port `18883`:

```powershell
.\scripts\run-broker-it.ps1
```

```sh
sh ./scripts/run-broker-it.sh
```

The script runs the Failsafe `broker-it` profile and always stops the local broker. If Docker is unavailable, unit/contract tests still run with `mvnw test`; broker integration is deliberately skipped unless `-Pbroker-it` is selected.

To use an already-running local or external broker, configure only test-scoped environment variables and run the same profile unchanged:

```powershell
$env:SMARTSEAT_SIM_IT_HOST = 'broker.example.invalid'
$env:SMARTSEAT_SIM_IT_PORT = '1883'
# Obtain SMARTSEAT_SIM_IT_USERNAME/PASSWORD from a non-committed secret source if required.
.\mvnw.cmd verify -Pbroker-it
```

The independent subscriber asserts complete payload bytes, `pico-data`, QoS 1, `retain=false`, idle heartbeat, continuous motion, priority, current-state reconnect, absence of offline replay, and separate envelope/legacy seats. A connection failure explains that the chosen broker path is unavailable; no credential is written to Surefire/Failsafe reports.

The Docker outage orchestration stops and restarts Mosquitto while the simulator remains alive, then validates sanitized connection-loss and recovery evidence:

```powershell
.\mvnw.cmd package
.\scripts\outage-recovery.ps1
```

For a mixed rollout, package once, set broker host/port in the normal `SMARTSEAT_SIM_*` environment, and run `scripts/mixed-rollout.ps1` or `.sh`. It starts distinct envelope seat `901` and legacy seat `902`; use an independent `mosquitto_sub -t pico-data -q 1 -v` capture to observe the single topic and exact contract of each process. The broker integration test makes the same byte-level assertion automatically.

## Acceptance boundary

See [end-to-end-acceptance.md](docs/end-to-end-acceptance.md) for backend/dashboard acceptance and [hardware-acceptance.md](docs/hardware-acceptance.md) for the separate optional physical checklist. Simulator success can accept MQTT, backend ingestion, sensor health, occupancy/history independence, realtime recovery, and dashboard behavior. It cannot verify Pico radio, GPIO, USB serial, electrical power, or real Pico SDK/lwIP callbacks and does not complete the upstream physical-hardware task.
