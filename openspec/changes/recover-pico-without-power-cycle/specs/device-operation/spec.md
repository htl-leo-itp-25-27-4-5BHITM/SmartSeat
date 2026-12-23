# Spec Delta

## ADDED Requirements

### Requirement: Wi-Fi rejoin after repeated MQTT failures
After two consecutive MQTT failures without a broker response, the device SHALL leave and rejoin Wi-Fi even if the link is still reported as up. Failed connection attempts, lost sessions and acknowledgment timeouts SHALL count. An explicit broker rejection SHALL NOT count. A timely publication acknowledgment SHALL reset the count. Forced rejoins SHALL start at least 60 seconds apart, and the link state from before the rejoin SHALL NOT count as a new connection.

#### Scenario: Link looks healthy but carries no traffic
- **WHEN** a publication acknowledgment times out, the following MQTT connection attempt expires, and Wi-Fi is still reported as up
- **THEN** the device leaves Wi-Fi, joins it again, and starts MQTT only after the new association is up

#### Scenario: Stale link status during a rejoin
- **WHEN** a forced rejoin starts and the previous link is still reported as up
- **THEN** the device does not treat that status as a successful Wi-Fi connection

#### Scenario: Broker rejects the connection
- **WHEN** the broker answers successive connection attempts with a rejection
- **THEN** the device keeps retrying MQTT with capped backoff and does not force a Wi-Fi rejoin

#### Scenario: Broker stays unreachable
- **WHEN** MQTT keeps failing less than 60 seconds after the last forced rejoin started
- **THEN** the device continues MQTT retries and does not start another forced rejoin until the 60 seconds have passed

### Requirement: Radio power saving disabled
The device SHALL operate its Wi-Fi radio without power saving from before the first connection attempt. If the radio refuses the setting, the device SHALL log a warning and continue.

#### Scenario: Startup
- **WHEN** the radio has been initialized
- **THEN** power saving is disabled before the device starts its first Wi-Fi connection attempt

### Requirement: Automatic restart after a firmware hang
The device SHALL restart without manual intervention within 20 seconds if its controller stops running, including during radio initialization. Normal connection attempts, retry waits and outages SHALL NOT trigger this restart. A failed radio or MQTT client initialization SHALL also lead to a restart instead of a permanent halt.

#### Scenario: Controller stops running
- **WHEN** the controller loop stops because of a crash, failed assertion or blocked call
- **THEN** the device restarts within 20 seconds and resumes normal startup

#### Scenario: Radio initialization fails
- **WHEN** the radio cannot be initialized at startup
- **THEN** the device logs the failure and restarts to try again

#### Scenario: Invalid configuration
- **WHEN** required configuration is missing or the broker address is invalid
- **THEN** the device reports the configuration error on the serial output and does not enter a restart loop

### Requirement: Last-resort restart without broker response
The device SHALL restart in a controlled way after five minutes without a broker response, measured from startup or the last response. A timely publication acknowledgment and an explicit connection rejection SHALL count as responses; an accepted connection alone SHALL NOT. Each further last-resort restart without an acknowledged publication in between SHALL double the wait, up to 60 minutes. A timely acknowledgment SHALL reset the wait to five minutes.

#### Scenario: Ordinary recovery does not work
- **WHEN** five minutes pass without a broker response despite MQTT retries and Wi-Fi rejoins
- **THEN** the device logs the reason and restarts

#### Scenario: Short broker outage
- **WHEN** the broker returns and acknowledges a publication less than five minutes after the last response
- **THEN** the device has recovered without restarting

#### Scenario: Long network or broker outage
- **WHEN** the outage continues across several restarts
- **THEN** the waits before the following restarts are 10, 20, 40 and then 60 minutes

#### Scenario: Broker rejects the credentials
- **WHEN** the broker keeps answering connection attempts with a rejection
- **THEN** the device keeps retrying and does not restart for lack of a broker response

### Requirement: Recovery within the offline threshold
With default settings, the device SHALL limit a Wi-Fi attempt to 15 seconds, an MQTT connection attempt to 8 seconds and every retry delay to 8 seconds. If one disturbance invalidates the network path and a rejoin succeeds within five seconds, the device SHALL attempt a fresh publication less than 35 seconds after the last acknowledged publication was accepted for sending.

#### Scenario: Unusable link with a working access point
- **WHEN** the link stops carrying traffic right after an acknowledged heartbeat, and the forced rejoin and following MQTT connection complete within five seconds
- **THEN** the device attempts a fresh publication less than 35 seconds after that heartbeat was accepted for sending

#### Scenario: Extended outage
- **WHEN** connection attempts keep failing
- **THEN** no retry delay exceeds 8 seconds

### Requirement: Independent reconnect attempts
The device SHALL abandon an interrupted MQTT connection before it starts the next one. Unacknowledged data of earlier connections SHALL NOT prevent or delay a new connection attempt.

#### Scenario: Earlier connections ended without acknowledgment
- **WHEN** several connections were interrupted while publications were unacknowledged and the network path works again
- **THEN** the first MQTT connection attempt over the restored path is sent without waiting for the earlier connections to time out

### Requirement: Restart and recovery diagnostics
At startup the device SHALL log whether it started after power-on, a firmware hang, failed initialization or a last-resort restart, together with the number of consecutive automatic restarts. It SHALL repeat this entry when a serial monitor first connects after startup. It SHALL log every forced Wi-Fi rejoin and every controlled restart with its reason.

#### Scenario: Startup after a hang
- **WHEN** the watchdog has restarted a hung device
- **THEN** the startup log names a firmware hang as the cause and shows the restart count

#### Scenario: Monitor connects after an automatic restart
- **WHEN** a serial monitor connects after the startup log was already written
- **THEN** the device repeats the restart cause and count once

#### Scenario: Startup after unplugging
- **WHEN** the device starts after its power supply was disconnected
- **THEN** the startup log names power-on as the cause and shows a restart count of zero

### Requirement: Optional remote diagnostics
When enabled at build time, the device SHALL publish its seat identifier, uptime, restart cause, restart count, rejoin count, MQTT reconnect count and signal strength on `pico-diagnostics` after connecting and then every 60 seconds. It SHALL be disabled by default. These messages SHALL be non-retained, SHALL contain no credentials or network names, and SHALL NOT delay or replace motion and heartbeat messages on `pico-data`.

#### Scenario: Default build
- **WHEN** a device runs firmware built without the diagnostics setting
- **THEN** it publishes nothing on `pico-diagnostics`

#### Scenario: Diagnostics enabled
- **WHEN** diagnostics are enabled and the first publication of a session has been acknowledged
- **THEN** the device publishes one diagnostics message and repeats it every 60 seconds while connected

#### Scenario: Diagnostics cannot be queued
- **WHEN** a diagnostics message cannot be queued
- **THEN** the device drops it, and the motion and heartbeat schedule is unaffected

## MODIFIED Requirements

### Requirement: Connection recovery
The device SHALL recover from temporary Wi-Fi or MQTT loss without a manual power cycle. It SHALL retry with capped backoff, restore Wi-Fi before MQTT when necessary, escalate from MQTT retries to a Wi-Fi rejoin and finally to a controlled restart when recovery does not succeed, and inspect the current sensor input after reconnecting. It SHALL NOT record, buffer, or replay offline sensor observations.

#### Scenario: MQTT connection drops
- **WHEN** an established MQTT connection is lost while Wi-Fi remains available
- **THEN** publication stops, MQTT reconnect attempts use capped backoff, and normal operation resumes after connection succeeds

#### Scenario: Wi-Fi connection drops
- **WHEN** Wi-Fi is lost
- **THEN** publication stops and the device restores Wi-Fi before establishing a new MQTT session

#### Scenario: Reconnect with active motion
- **WHEN** MQTT reconnects and the current sensor input indicates motion
- **THEN** the device immediately attempts a fresh motion observation and resumes periodic refreshes

#### Scenario: Motion occurred only during an outage
- **WHEN** motion starts and ends while disconnected and no motion is present on reconnection
- **THEN** no observation representing that offline motion is sent

#### Scenario: Publication fails
- **WHEN** an observation cannot be queued or its acknowledgment fails
- **THEN** the device logs the failure without an immediate reboot or creating an offline backlog, and future attempts use a fresh reading while connected
