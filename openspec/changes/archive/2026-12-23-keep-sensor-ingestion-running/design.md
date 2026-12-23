# Design

## Context

See [proposal.md](proposal.md) for motivation. `SensorService.handleIncoming` receives an `MqttMessage` and returns a `CompletionStage`. For this method shape SmallRye 4.29.0 defaults to manual acknowledgment. When the method throws, `SubscriberMediator` does not nack the message but passes the failure downstream, which ends the subscription. The connector's `failure-strategy` applies only to nacked messages, so setting it to `ignore` would not help.

`quarkus.messaging.health.enabled` is `false`, and `MqttHealth` checks only whether the MQTT client is connected. The Kubernetes probes use `/q/health/live` and `/q/health/ready`. Neither covers a stopped consumer.

The connector holds up to 128 waiting messages. When that buffer overflows, Mutiny fails the stream, which also ends the consumer. Messages are processed in order, so slow failures during a database outage fill the buffer within minutes even if every exception is caught.

`SensorServiceTest.processingFailureDoesNotPublishHealthOrACombinedSnapshot` currently expects the exception to leave the method.

## Goals / Non-Goals

**Goals:**

- One failed message has no effect beyond that message.
- A consumer that stops for another reason is noticed and replaced automatically.

**Non-Goals:**

- Retrying or storing failed observations. Sensors send a fresh observation every five to ten seconds.
- Persisting sensor health across restarts.
- Changing the subscription QoS or adding a dead-letter topic.

## Decisions

1. **Catch exceptions inside the handler.** Split processing into the seat update, recording liveness, and publishing the snapshot. An exception in the first two ends processing of that message. An exception in the third is logged separately and leaves liveness recorded. Every path ends in `message.ack()`. Catch `Exception` and let `Error` through, because the application state is then unreliable and decision 4 handles the stop. *Alternatives:* a payload-only method signature with `failure-strategy=ignore` would lose access to the retained flag. A `@Retry` annotation would delay all other sensors, because messages are processed in order.

2. **Discard waiting messages after slow processing.** If a message fails after more than one second, consume and drop all messages for the next five seconds without touching the database, then let the next message try again. If a message succeeds after more than one second, for example because the database resumed while it waited, drop messages for one second. That is enough to empty the buffer, and a database that is merely slow still receives reports. This empties the buffer faster than sensors fill it. It also matters for correctness: observations get their time when they are processed, so an old backlog would look like current motion. Fast failures do not start the pause, so a fault limited to one seat cannot silence the others. *Alternative:* a larger `buffer-size`. Rejected because it only delays the overflow and increases the stale backlog.

3. **Limit logging during an outage.** For each seat, log seat identifier, message kind and exception class at `ERROR` for the first failure and a single recovery line after the next success, with further failures at `DEBUG`. Tracking this per seat avoids alternating error and recovery lines when only one seat fails. Exception messages are left out because they can contain connection details. Otherwise several sensors at five-second intervals flood the log.

4. **Detect a stopped consumer through the connector's liveness report.** `MqttSource` sets its alive flag after subscribing and clears it when the stream is cancelled or fails, but not when the connection drops. Before the first subscription it is also `false`. A small check therefore remembers that the channel was alive once and reports `DOWN` only after that. It also looks when a message arrives, so a stop before the first probe is noticed. Only the connector's flag counts as proof, not the message itself. Expose it as an application liveness check, and include the same state in `MqttHealth`. *Alternative:* enable SmallRye's own health checks. Rejected because they would also fail liveness before the first broker connection and readiness during broker outages, contrary to the existing dependency health requirement.

5. **Set a PostgreSQL socket timeout of 15 seconds in production** through `%prod.quarkus.datasource.jdbc.additional-jdbc-properties.socketTimeout`. The existing three-second acquisition timeout covers only waiting for a pool connection. Limit it to the production profile, since H2 in development does not accept the property.

## Risks / Trade-offs

- [A motion message lost during a database outage delays an occupancy] → Active motion is repeated every five seconds. A single brief movement during the outage is lost, as it already is today.
- [Dropping messages for five seconds delays recovery] → Sensors report every five to ten seconds, so the next observation arrives well inside the 35-second offline threshold.
- [The socket timeout also applies to history queries] → Check the slowest history request against the restored production data before release.
- [A wrong liveness result would restart the application in a loop] → The check needs a previous successful subscription, and the release check covers broker outages with liveness staying healthy.
- [Behavior was derived from library sources] → The first task reproduces the stop before the fix.

## Migration Plan

Deploy through the existing release workflow. There is no schema or contract change. Roll back to the previous image digest if needed.
