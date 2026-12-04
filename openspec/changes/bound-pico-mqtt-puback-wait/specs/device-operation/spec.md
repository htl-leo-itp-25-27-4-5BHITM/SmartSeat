# Spec Delta

## ADDED Requirements

### Requirement: Bounded wait for MQTT publication acknowledgment

The device SHALL allow at most one outstanding QoS 1 motion or heartbeat publication per MQTT session. A publication accepted for sending SHALL have a five-second deadline for successful broker acknowledgment, measured from queue acceptance to the device's acknowledgment callback. Only a successful acknowledgment for the current publication and session before that deadline SHALL count as broker confirmation. If the deadline expires while the session still appears connected, the device SHALL log the publication type and acknowledgment timeout once, close that MQTT session, and start bounded recovery at its next check even if the MQTT library reports no error. The device SHALL discard the outstanding publication and ignore later completion notifications from the expired session. After reconnecting, the device SHALL sample the sensor and attempt to publish a fresh motion observation if the input is active or a heartbeat if the input is idle.

After a publication times out or its acknowledgment fails and causes a reconnect, MQTT retry delays SHALL continue advancing within the configured cap across reconnects. MQTT backoff SHALL reset after the first successful acknowledgment within the five-second deadline. For connection-only failures, the device SHALL retain the existing backoff reset on successful MQTT connection.

#### Scenario: An acknowledgment arrives before the deadline

- **WHEN** the current motion or heartbeat publication receives a successful broker acknowledgment less than five seconds after queue acceptance
- **THEN** the device records broker confirmation and frees the publication slot on the same MQTT session

#### Scenario: No acknowledgment arrives on an apparently connected session

- **WHEN** five seconds elapse after queue acceptance and the MQTT session still appears connected without an acknowledgment or error notification
- **THEN** the controller detects the expiry at its next check, logs an acknowledgment timeout, and starts bounded MQTT recovery without waiting for a library callback

#### Scenario: Input changes before recovery completes

- **WHEN** an unacknowledged motion publication times out and the sensor input is idle when MQTT reconnects
- **THEN** the device sends a fresh heartbeat after reconnecting and discards the old motion publication

#### Scenario: A late acknowledgment arrives

- **WHEN** an acknowledgment arrives at or after the publication deadline or belongs to an earlier session
- **THEN** it has no effect on liveness, backoff, or the current session's outstanding publication

#### Scenario: The broker accepts connections but repeatedly fails to acknowledge publications
- **WHEN** MQTT connects successfully on successive attempts but each session ends after an acknowledgment timeout or a publication error callback requiring reconnect
- **THEN** MQTT retry delays progress to the configured cap even though each connection was accepted
- **AND** the first timely acknowledgment resets the retry delay so the next failure starts at the initial delay

## MODIFIED Requirements

### Requirement: Seat-specific observation publication
Each device SHALL be configured with one seat identifier and SHALL attempt to publish `{"messageType":"motion","data":{"id":"<seat-id>","motion":true}}` on `pico-data` when it detects the start of motion while connected. Motion messages SHALL be non-retained. The device SHALL NOT publish a no-motion observation. If a publication is outstanding when motion starts, the device SHALL remember one pending motion start for that MQTT session. It SHALL give that observation priority at the first controller check with a free publication slot on the same session, even if the input has returned to idle. The device SHALL clear the pending motion start after its enqueue attempt or when that session ends. After a local queue rejection, future attempts SHALL use a fresh reading.

#### Scenario: Motion begins
- **WHEN** the connected device detects the input changing from no motion to motion and the publication slot is free
- **THEN** it immediately attempts to publish the configured seat identifier in a `motion` envelope with `motion=true`

#### Scenario: Brief motion while a heartbeat awaits acknowledgment
- **WHEN** the device detects motion beginning and ending while a heartbeat is outstanding and the heartbeat receives a timely acknowledgment on the same session
- **THEN** at the first controller check with a free slot, the device attempts one motion publication for the detected start even though the input is now idle

#### Scenario: The session ends with a deferred motion start
- **WHEN** the MQTT session ends before the deferred motion start can be published and the input is idle on reconnect
- **THEN** the device discards the deferred motion start and attempts an idle heartbeat on the new session

#### Scenario: Motion ends
- **WHEN** the sensor changes from motion detected to no motion
- **THEN** the falling edge triggers no publication and seat release follows backend inactivity rules while fallback heartbeats remain eligible

### Requirement: Continued occupancy refresh
While connected and motion remains detected, the device SHALL publish periodic current motion observations at a configured interval shorter than the deployed backend inactivity duration. These observations SHALL refresh occupancy without creating another interval.

#### Scenario: Continuous motion state
- **WHEN** motion remains detected longer than the configured inactivity duration with connectivity available
- **THEN** periodic valid observations prevent expiration solely because no edge transition occurred

#### Scenario: No motion between refreshes
- **WHEN** the current input is no motion at a scheduled refresh
- **THEN** no periodic motion observation is sent

### Requirement: Fallback heartbeat publication
While MQTT is connected, the device SHALL schedule its next liveness publication attempt one configured liveness interval after the most recent motion or heartbeat was accepted for sending. It SHALL attempt the publication on the first controller check at or after the scheduled time when the publication slot is free. The device SHALL attempt motion if a deferred motion start is eligible or the current input is active. Otherwise it SHALL attempt a non-retained heartbeat. Local queue rejection SHALL keep the existing short retry using a fresh input reading. The interval SHALL govern the attempt schedule, and broker acknowledgment SHALL be subject to its own five-second deadline. The default liveness interval SHALL be 10 seconds. Deployment documentation SHALL expose the configured interval so the backend offline threshold can be validated as at least three times that interval plus a positive safety margin.

#### Scenario: Idle connected sensor
- **WHEN** the device remains connected and idle, and the next liveness attempt becomes due with a free publication slot
- **THEN** it attempts to publish `{"messageType":"heartbeat","data":{"id":"<seat-id>"}}` on `pico-data`

#### Scenario: Motion supplies liveness
- **WHEN** a motion publication is accepted for sending before or at the next liveness attempt
- **THEN** the next attempt is scheduled one interval after that acceptance and no redundant heartbeat is attempted

#### Scenario: A timely acknowledgment arrives after several seconds
- **WHEN** a heartbeat is accepted for sending at second zero and acknowledged at second four, the default interval is in effect, and the input remains idle
- **THEN** the next heartbeat becomes due at second ten

#### Scenario: The liveness interval elapses while the slot is busy
- **WHEN** a liveness attempt is due and the publication slot remains busy until a timely acknowledgment arrives
- **THEN** the device attempts a supported publication at the first subsequent check with a free slot

#### Scenario: Reconnect without motion
- **WHEN** MQTT reconnects and the current sensor input indicates no motion
- **THEN** the device immediately attempts a heartbeat and resumes liveness scheduling

#### Scenario: Heartbeat publication fails
- **WHEN** a heartbeat cannot be queued or acknowledged
- **THEN** the device logs the failure, does not retain an offline heartbeat for replay, and continues normal connection recovery and future current-message attempts

#### Scenario: Liveness interval is configured
- **WHEN** deployment overrides the default device liveness interval
- **THEN** the deployed value is documented and the backend offline threshold is validated against three liveness opportunities plus a positive safety margin
