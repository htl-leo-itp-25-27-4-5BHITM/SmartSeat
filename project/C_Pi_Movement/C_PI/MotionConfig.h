#pragma once
#ifndef DEVICE_NAME
#define DEVICE_NAME "2"
#endif
#ifndef MOTION_REFRESH_MS
#define MOTION_REFRESH_MS 5000
#endif
#ifndef LIVENESS_INTERVAL_MS
#define LIVENESS_INTERVAL_MS 10000
#endif
#ifndef WIFI_ATTEMPT_MS
#define WIFI_ATTEMPT_MS 15000
#endif
#ifndef MQTT_ATTEMPT_MS
#define MQTT_ATTEMPT_MS 8000
#endif
#ifndef RETRY_INITIAL_MS
#define RETRY_INITIAL_MS 1000
#endif
#ifndef RETRY_CAP_MS
#define RETRY_CAP_MS 8000
#endif
#ifndef NO_RESPONSE_RESTART_MS
#define NO_RESPONSE_RESTART_MS 300000
#endif
#ifndef DIAGNOSTICS_INTERVAL_MS
#define DIAGNOSTICS_INTERVAL_MS 0 // Off: the broker must allow publishing to pico-diagnostics first.
#endif
#ifndef LOG_LEVEL
#define LOG_LEVEL 2 // 0 ERROR, 1 WARN, 2 INFO, 3 DEBUG
#endif
static constexpr unsigned MQTT_PUBACK_TIMEOUT_MS = 5000;
static constexpr unsigned MQTT_FAILURES_BEFORE_REJOIN = 2;
static constexpr unsigned REJOIN_INTERVAL_MS = 60000;
static constexpr unsigned WIFI_LEAVE_MS = 2000;
static constexpr unsigned NO_RESPONSE_RESTART_CAP_MS = 3600000;
static constexpr unsigned INIT_RESTART_CAP_MS = 60000;
static constexpr unsigned WATCHDOG_TIMEOUT_MS = 15000; // RP2350 supports at most about 16.7 seconds.

static_assert(MOTION_REFRESH_MS > 0 && LIVENESS_INTERVAL_MS > 0
              && WIFI_ATTEMPT_MS > 0 && MQTT_ATTEMPT_MS > 0);
static_assert(NO_RESPONSE_RESTART_MS > 0 && NO_RESPONSE_RESTART_MS <= NO_RESPONSE_RESTART_CAP_MS
              && DIAGNOSTICS_INTERVAL_MS >= 0);
static_assert(RETRY_INITIAL_MS > 0 && RETRY_CAP_MS >= RETRY_INITIAL_MS);
