#include <stdio.h>
#include <stdarg.h>
#include <stdint.h>
#include <cstdlib>
#include "pico/cyw43_arch.h"
#include "pico/stdlib.h"
#include "pico/stdio_usb.h"
#include "pico/unique_id.h"
#include "hardware/watchdog.h"
#include "lwip/apps/mqtt.h"
#include "lwip/apps/mqtt_priv.h"
#include "lwip/ip_addr.h"
#include "DeviceCredentials.h"
#include "WLANConf.h"
#include "MotionConfig.h"

static uint64_t uptime() { return to_ms_since_boot(get_absolute_time()); }
static void log_event(int level, const char* component, const char* format, ...) {
    if (level > LOG_LEVEL) return;
    static const char* levels[] = {"ERROR", "WARN", "INFO", "DEBUG"};
    printf("[%llu ms] %s %s ", (unsigned long long)uptime(), levels[level], component);
    va_list args;
    va_start(args, format);
    vprintf(format, args);
    va_end(args);
    printf("\n");
}

enum class State { WIFI_LEAVING, WIFI_CONNECTING, MQTT_CONNECTING, ONLINE, RETRY_WAIT };
enum class Layer { WIFI, MQTT };
enum class MessageKind { MOTION, HEARTBEAT };
enum class PublishPurpose { CONNECTION, MOTION_CHANGE, MOTION_REFRESH, LIVENESS };
struct Publication {
    bool pending = false;
    MessageKind kind = MessageKind::HEARTBEAT;
    PublishPurpose purpose = PublishPurpose::LIVENESS;
    uint32_t session = 0;
    uint64_t ack_deadline = 0;
};
// Stored in watchdog scratch registers, which survive a watchdog reset but not a power cycle.
enum class Cause : uint32_t { RUNNING, POWER_ON, HANG, INIT_FAILED, NO_RESPONSE };
enum Scratch { MAGIC, CAUSE, RESTARTS, NO_RESPONSE_RESTARTS }; // The SDK owns registers 4 to 7.
static constexpr uint32_t RESTART_MAGIC = 0x53534431;
static constexpr uint32_t RESTART_COUNT_MAX = 0xffff;
static struct {
    Cause cause = Cause::POWER_ON;
    uint32_t restarts = 0; // Consecutive automatic restarts before this boot.
    bool console_pending = false;
} boot;

static const char* cause_name(Cause cause) {
    switch (cause) {
        case Cause::HANG: return "firmware-hang";
        case Cause::INIT_FAILED: return "init-failed";
        case Cause::NO_RESPONSE: return "no-broker-response";
        default: return "power-on";
    }
}

static void load_restart_state() {
    auto& scratch = watchdog_hw->scratch;
    boot = {};
    uint32_t no_response = 0;
    // A running marker counts as a hang only if the watchdog expired, not after a reset over USB.
    const bool expired = watchdog_enable_caused_reboot();
    if (watchdog_caused_reboot() && scratch[MAGIC] == RESTART_MAGIC
            && (expired || scratch[CAUSE] != (uint32_t)Cause::RUNNING)
            && scratch[CAUSE] <= (uint32_t)Cause::NO_RESPONSE && scratch[CAUSE] != (uint32_t)Cause::POWER_ON
            && scratch[RESTARTS] <= RESTART_COUNT_MAX && scratch[NO_RESPONSE_RESTARTS] <= scratch[RESTARTS]) {
        // A controlled restart stores its cause first; a hang cannot.
        boot.cause = scratch[CAUSE] == (uint32_t)Cause::RUNNING ? Cause::HANG : (Cause)scratch[CAUSE];
        boot.restarts = scratch[RESTARTS] < RESTART_COUNT_MAX ? scratch[RESTARTS] + 1 : RESTART_COUNT_MAX;
        no_response = scratch[NO_RESPONSE_RESTARTS];
        if (boot.cause == Cause::NO_RESPONSE && no_response < boot.restarts) ++no_response;
    }
    scratch[MAGIC] = RESTART_MAGIC;
    scratch[CAUSE] = (uint32_t)Cause::RUNNING;
    scratch[RESTARTS] = boot.restarts;
    scratch[NO_RESPONSE_RESTARTS] = no_response;
}

static void log_restart_state() {
    log_event(boot.cause == Cause::POWER_ON ? 2 : 1, "SYSTEM", "Start cause: %s; automatic restarts=%lu",
              cause_name(boot.cause), (unsigned long)boot.restarts);
}

static uint32_t doubled(uint32_t initial, uint32_t times, uint32_t cap) {
    while (times-- && initial < cap) initial = initial > cap / 2 ? cap : initial * 2;
    return initial;
}

// Sleep in short steps that keep the watchdog fed. Only the main program may call this.
static void wait_fed(uint32_t ms) {
    for (uint32_t waited = 0; waited < ms; waited += 50) {
        watchdog_update();
        sleep_ms(50);
    }
    watchdog_update();
}

static void restart(Cause cause, uint32_t delay) {
    watchdog_hw->scratch[CAUSE] = (uint32_t)cause;
    log_event(0, "SYSTEM", "Restarting in %lu ms: %s", (unsigned long)delay, cause_name(cause));
    wait_fed(delay); // Also lets the serial output drain.
    watchdog_reboot(0, 0, 0);
    while (true) tight_loop_contents();
}

static void restart_after_failed_init(const char* reason) {
    log_event(0, "SYSTEM", "%s", reason);
    restart(Cause::INIT_FAILED, doubled(1000, boot.restarts, INIT_RESTART_CAP_MS));
}

// All controller/client access, including callbacks, is serialized by the lwIP lock.
static struct {
    mqtt_client_t* client = nullptr;
    mqtt_connect_client_info_t info{};
    ip_addr_t address{};
    State state = State::RETRY_WAIT;
    Layer retry = Layer::WIFI;
    uint64_t deadline = 0;
    uint64_t next_sample = 0;
    uint64_t next_refresh = 0;
    uint64_t next_liveness = 0;
    uint32_t wifi_backoff = RETRY_INITIAL_MS;
    uint32_t mqtt_backoff = RETRY_INITIAL_MS;
    uint32_t session = 0;
    bool last_motion = false;
    bool deferred_motion = false;
    bool recovering_publish = false;
    bool led = false;
    bool rejected = false;       // The broker answered the last connection attempt with a refusal.
    bool restart_due = false;
    uint32_t mqtt_failures = 0;  // Consecutive, without a timely PUBACK in between.
    uint64_t next_rejoin = 0;
    uint64_t last_response = 0;  // Last PUBACK or refusal; zero is the start of the firmware.
    uint64_t next_diagnostics = UINT64_MAX;
    uint32_t rejoins = 0;
    uint32_t connections = 0;
    Publication publication;
} app;

// The LED is wired to the radio, so every write is a radio command.
static void set_led(bool on) {
    if (on == app.led) return;
    app.led = on;
    cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, on);
}

// mqtt_disconnect() closes gracefully, so a dead connection keeps its unacknowledged data
// in the small lwIP heap for a minute or more. The next CONNECT then finds no memory and is
// never sent, although TCP connects. Must not run inside a callback of this connection.
static void abort_connection() {
    altcp_pcb* connection = app.client->conn;
    if (!connection) return;
    app.client->conn = nullptr;
    altcp_err(connection, nullptr);
    altcp_abort(connection);
}

static void clear_session() {
    // lwIP 2.2 SDK mqtt_disconnect detaches TCP callbacks, cancels the timer and
    // clears pending request callbacks synchronously before these contexts are reused.
    if (app.client) {
        abort_connection();
        mqtt_disconnect(app.client);
    }
    ++app.session;
    app.publication = {};
    app.last_motion = false;
    app.deferred_motion = false;
    app.next_sample = app.next_refresh = app.next_liveness = 0;
    app.next_diagnostics = UINT64_MAX;
    set_led(false);
}

static void retry(Layer layer, const char* reason) {
    clear_session();
    app.state = State::RETRY_WAIT;
    app.retry = layer;
    uint32_t& backoff = layer == Layer::WIFI ? app.wifi_backoff : app.mqtt_backoff;
    // Positive bounded jitter; total delay never exceeds the configured cap.
    uint32_t room = RETRY_CAP_MS - backoff;
    uint32_t jitter = (uint32_t)(uptime() % 251);
    uint32_t delay = backoff + (jitter < room ? jitter : room);
    app.deadline = uptime() + delay;
    backoff = backoff > RETRY_CAP_MS / 2 ? RETRY_CAP_MS : backoff * 2;
    log_event(1, layer == Layer::WIFI ? "WIFI" : "MQTT", "%s; retry in %lu ms", reason, (unsigned long)delay);
}

// A link can stay reported as up after it stopped carrying traffic. Rebuild it after
// repeated failures, unless the broker itself refused and thereby proved the path.
static void mqtt_failed(const char* reason) {
    const bool rejected = app.rejected;
    app.rejected = false;
    if (!rejected && app.mqtt_failures < UINT32_MAX) ++app.mqtt_failures;
    uint64_t now = uptime();
    if (rejected || app.mqtt_failures < MQTT_FAILURES_BEFORE_REJOIN || now < app.next_rejoin) {
        retry(Layer::MQTT, reason);
        return;
    }
    clear_session();
    app.state = State::WIFI_LEAVING;
    app.deadline = now + WIFI_LEAVE_MS;
    app.next_rejoin = now + REJOIN_INTERVAL_MS;
    ++app.rejoins;
    log_event(1, "WIFI", "%s; rejoining after %lu MQTT failures", reason, (unsigned long)app.mqtt_failures);
    int error = cyw43_wifi_leave(&cyw43_state, CYW43_ITF_STA);
    if (error) log_event(1, "WIFI", "Leave request failed (%d)", error);
}

static void published(void* arg, err_t error) {
    uint64_t now = uptime();
    auto* publication = static_cast<Publication*>(arg);
    if (app.state != State::ONLINE || app.deadline == 0 || !publication->pending
            || publication->session != app.session || now >= publication->ack_deadline) return;
    const char* kind = publication->kind == MessageKind::MOTION ? "motion" : "heartbeat";
    int success_level = publication->purpose == PublishPurpose::CONNECTION
                        || publication->purpose == PublishPurpose::MOTION_CHANGE ? 2 : 3;
    *publication = {};
    if (error == ERR_OK) {
        app.recovering_publish = false;
        app.mqtt_backoff = RETRY_INITIAL_MS;
        app.mqtt_failures = 0;
        app.last_response = now;
        watchdog_hw->scratch[RESTARTS] = 0;
        watchdog_hw->scratch[NO_RESPONSE_RESTARTS] = 0;
        if (DIAGNOSTICS_INTERVAL_MS > 0 && app.next_diagnostics == UINT64_MAX) app.next_diagnostics = now;
        log_event(success_level, "MQTT", "Broker acknowledged %s", kind);
    } else {
        // Defer disconnect until tick(): this callback runs inside lwIP request handling.
        app.recovering_publish = true;
        app.deadline = 0;
        log_event(1, "MQTT", "%s acknowledgment failed (%d)", kind, (int)error);
    }
}

static void publish_current(MessageKind kind, PublishPurpose purpose) {
    if (app.publication.pending) return;
    char payload[128];
    int length = kind == MessageKind::MOTION
        ? snprintf(payload, sizeof(payload),
                   "{\"messageType\":\"motion\",\"data\":{\"id\":\"%s\",\"motion\":true}}", DEVICE_NAME)
        : snprintf(payload, sizeof(payload),
                   "{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"%s\"}}", DEVICE_NAME);
    if (length < 0 || length >= (int)sizeof(payload)) {
        log_event(0, "MQTT", "Seat identifier exceeds payload capacity");
        return;
    }
    err_t error = mqtt_publish(app.client, "pico-data", payload, (u16_t)length,
                               1, 0, published, &app.publication);
    // The lwIP lock keeps the QoS 1 callback from running before queue acceptance.
    uint64_t now = uptime();
    if (kind == MessageKind::MOTION) app.next_refresh = now + MOTION_REFRESH_MS;
    const char* label = kind == MessageKind::MOTION ? "Motion" : "Heartbeat";
    if (error != ERR_OK) {
        app.next_liveness = now + RETRY_INITIAL_MS;
        log_event(1, "MQTT", "%s queue rejected (%d); retry scheduled", label, (int)error);
    } else {
        app.publication = {true, kind, purpose, app.session, now + MQTT_PUBACK_TIMEOUT_MS};
        app.next_liveness = now + LIVENESS_INTERVAL_MS;
        int level = purpose == PublishPurpose::CONNECTION || purpose == PublishPurpose::MOTION_CHANGE ? 2 : 3;
        log_event(level, "MQTT", "%s queued; awaiting broker acknowledgment", label);
    }
}

// QoS 0 keeps the single acknowledged publication slot free. A failure is dropped on purpose.
static void publish_diagnostics(uint64_t now) {
    app.next_diagnostics = now + DIAGNOSTICS_INTERVAL_MS;
    int32_t rssi = 0;
    char signal[12] = "null";
    if (cyw43_wifi_get_rssi(&cyw43_state, &rssi) == 0) snprintf(signal, sizeof(signal), "%ld", (long)rssi);
    char payload[192];
    int length = snprintf(payload, sizeof(payload),
        "{\"id\":\"%s\",\"uptimeSeconds\":%llu,\"startCause\":\"%s\",\"restarts\":%lu,"
        "\"wifiRejoins\":%lu,\"mqttReconnects\":%lu,\"rssi\":%s}",
        DEVICE_NAME, (unsigned long long)(now / 1000), cause_name(boot.cause), (unsigned long)boot.restarts,
        (unsigned long)app.rejoins, (unsigned long)(app.connections - 1), signal);
    err_t error = length > 0 && length < (int)sizeof(payload)
        ? mqtt_publish(app.client, "pico-diagnostics", payload, (u16_t)length, 0, 0, nullptr, nullptr) : ERR_MEM;
    if (error != ERR_OK) log_event(1, "MQTT", "Diagnostics dropped (%d)", (int)error);
}

static void connected(mqtt_client_t* client, void*, mqtt_connection_status_t status) {
    if (client != app.client || (app.state != State::MQTT_CONNECTING && app.state != State::ONLINE)) return;
    if (status != MQTT_CONNECT_ACCEPTED) {
        // Controller owns cleanup and retries; callback only reports failure.
        app.deadline = 0;
        app.rejected = status < MQTT_CONNECT_DISCONNECTED;
        if (app.rejected) app.last_response = uptime();
        log_event(1, "MQTT", "Connection ended/rejected (%d)", (int)status);
        return;
    }
    app.state = State::ONLINE;
    ++app.connections;
    if (!app.recovering_publish) app.mqtt_backoff = RETRY_INITIAL_MS;
    app.deadline = UINT64_MAX;
    log_event(2, "MQTT", "Connected");
    app.last_motion = gpio_get(18);
    set_led(app.last_motion);
    log_event(2, "SENSOR", "Current input %s", app.last_motion ? "active" : "inactive");
    uint64_t now = uptime();
    app.next_liveness = UINT64_MAX;
    app.next_refresh = now + MOTION_REFRESH_MS;
    app.next_sample = now + 500;
    publish_current(app.last_motion ? MessageKind::MOTION : MessageKind::HEARTBEAT,
                    PublishPurpose::CONNECTION);
}

static void start_wifi() {
    app.state = State::WIFI_CONNECTING;
    app.deadline = uptime() + WIFI_ATTEMPT_MS;
    log_event(2, "WIFI", "Starting connection attempt");
    int error = cyw43_arch_wifi_connect_async(WIFI_NAME, WIFI_PASSWORDV, CYW43_AUTH_WPA2_AES_PSK);
    if (error) retry(Layer::WIFI, "Connection start failed");
}

static void start_mqtt() {
    app.state = State::MQTT_CONNECTING;
    app.rejected = false;
    app.deadline = uptime() + MQTT_ATTEMPT_MS;
    log_event(2, "MQTT", "Starting connection attempt");
    err_t error = mqtt_client_connect(app.client, &app.address, 1883, connected, nullptr, &app.info);
    if (error != ERR_OK) mqtt_failed("Connection start failed");
}

static void publish_online(uint64_t now) {
    bool liveness_due = now >= app.next_liveness;
    bool refresh_due = app.last_motion && now >= app.next_refresh;
    bool rising = false;
    if (now >= app.next_sample || (!app.publication.pending && (liveness_due || refresh_due))) {
        app.next_sample = now + 500;
        bool motion = gpio_get(18);
        set_led(motion);
        rising = motion && !app.last_motion;
        if (motion != app.last_motion) log_event(2, "SENSOR", "Input %s", motion ? "active" : "inactive");
        app.last_motion = motion;
    }
    if (app.publication.pending) {
        if (rising) app.deferred_motion = true;
        return;
    }
    if (rising || app.deferred_motion) {
        app.deferred_motion = false;
        publish_current(MessageKind::MOTION, PublishPurpose::MOTION_CHANGE);
    } else if (app.last_motion && now >= app.next_refresh) {
        publish_current(MessageKind::MOTION, PublishPurpose::MOTION_REFRESH);
    } else if (liveness_due) {
        publish_current(app.last_motion ? MessageKind::MOTION : MessageKind::HEARTBEAT,
                        PublishPurpose::LIVENESS);
    } else if (DIAGNOSTICS_INTERVAL_MS > 0 && now >= app.next_diagnostics) {
        publish_diagnostics(now);
    }
}

static void tick() {
    uint64_t now = uptime();
    if (now - app.last_response >= doubled(NO_RESPONSE_RESTART_MS, watchdog_hw->scratch[NO_RESPONSE_RESTARTS],
                                           NO_RESPONSE_RESTART_CAP_MS)) {
        app.restart_due = true; // main() restarts after releasing the lwIP lock.
        return;
    }
    int wifi = cyw43_tcpip_link_status(&cyw43_state, CYW43_ITF_STA);
    if (app.state == State::WIFI_LEAVING) {
        // Joining earlier would accept the old link, or lose the new one to a late event.
        if (wifi > CYW43_LINK_DOWN && now < app.deadline) return;
        if (wifi > CYW43_LINK_DOWN) cyw43_cb_tcpip_set_link_down(&cyw43_state, CYW43_ITF_STA);
        start_wifi();
    } else if (app.state == State::RETRY_WAIT) {
        if (now >= app.deadline) {
            if (app.retry == Layer::WIFI || wifi != CYW43_LINK_UP) start_wifi();
            else start_mqtt();
        }
    } else if (app.state == State::WIFI_CONNECTING) {
        if (wifi == CYW43_LINK_UP) {
            app.wifi_backoff = RETRY_INITIAL_MS;
            log_event(2, "WIFI", "Connected");
            start_mqtt();
        } else if (wifi < 0 || now >= app.deadline) retry(Layer::WIFI, "Connection failed or deadline expired");
    } else if (wifi != CYW43_LINK_UP) {
        retry(Layer::WIFI, "Link lost");
    } else if (app.state == State::MQTT_CONNECTING) {
        if (now >= app.deadline) mqtt_failed("Connection failed or deadline expired");
    } else if (app.deadline == 0 || !mqtt_client_is_connected(app.client)) {
        mqtt_failed("Session lost");
    } else if (app.publication.pending && now >= app.publication.ack_deadline) {
        app.recovering_publish = true;
        mqtt_failed(app.publication.kind == MessageKind::MOTION
              ? "motion acknowledgment timeout" : "heartbeat acknowledgment timeout");
    } else {
        publish_online(now);
    }
}

// Configuration errors need new firmware, so restarting would not help.
static void stop_for_configuration(const char* reason) {
    log_event(0, "SYSTEM", "%s", reason);
    while (true) sleep_ms(1000);
}

int main() {
    stdio_init_all();
    load_restart_state();
    // Allow a monitor to attach before initialization diagnostics are emitted.
    // Headless startup remains bounded when no USB host is present. Unattended restarts skip the wait.
    uint64_t console_deadline = uptime() + 10000;
    while (boot.cause == Cause::POWER_ON && !stdio_usb_connected() && uptime() < console_deadline) sleep_ms(50);
    sleep_ms(200);
    boot.console_pending = !stdio_usb_connected();
    log_restart_state();
#ifdef NDEBUG
    log_event(2, "SYSTEM", "Build type: release");
#else
    log_event(1, "SYSTEM", "Build type: debug; use a release build for deployed units");
#endif
    log_event(2, "SYSTEM", "Starting motion reporter; refresh=%lu ms, liveness=%lu ms",
              (unsigned long)MOTION_REFRESH_MS, (unsigned long)LIVENESS_INTERVAL_MS);
    if (!WIFI_NAME || !*WIFI_NAME || !WIFI_PASSWORDV || !*WIFI_PASSWORDV
            || !MQTT_SERVERV || !*MQTT_SERVERV) {
        stop_for_configuration("Missing configuration; provide local .env and rebuild firmware");
    }
    if (!ipaddr_aton(MQTT_SERVERV, &app.address)) stop_for_configuration("Invalid broker IP configuration");
    log_event(2, "SYSTEM", "Broker address validated");
    watchdog_enable(WATCHDOG_TIMEOUT_MS, true);
    gpio_init(18);
    gpio_set_dir(18, GPIO_IN);
    gpio_pull_down(18);
    log_event(2, "SYSTEM", "Initializing radio");
    if (cyw43_arch_init()) restart_after_failed_init("Radio initialization failed");
    watchdog_update();
    log_event(2, "SYSTEM", "Radio initialized; enabling station mode");
    cyw43_arch_enable_sta_mode();
    // The chip starts here, not in cyw43_arch_init(), and a failure is only visible in this flag.
    if (!(cyw43_state.itf_state & (1u << CYW43_ITF_STA))) restart_after_failed_init("Radio start failed");
    watchdog_update();
    log_event(2, "SYSTEM", "Station mode enabled");
    // The units are mains powered, and a sleeping radio risks missed traffic.
    int power_error = cyw43_wifi_pm(&cyw43_state, CYW43_NONE_PM);
    if (power_error) log_event(1, "WIFI", "Power saving could not be disabled (%d)", power_error);
    watchdog_update();
    static char client_id[64];
    char unique[PICO_UNIQUE_BOARD_ID_SIZE_BYTES * 2 + 1];
    pico_get_unique_board_id_string(unique, sizeof(unique));
    snprintf(client_id, sizeof(client_id), "seat-%s-%s", DEVICE_NAME, unique);
    app.info.client_id = client_id;
    app.info.keep_alive = 60;
    log_event(2, "SYSTEM", "MQTT identity configured");
#if defined(MQTT_USERNAMEV) && defined(MQTT_PASSWORDV)
    app.info.client_user = MQTT_USERNAMEV;
    app.info.client_pass = MQTT_PASSWORDV;
#endif
    log_event(2, "SYSTEM", "Allocating MQTT client");
    cyw43_arch_lwip_begin();
    app.client = mqtt_client_new(); // One client for the complete device lifetime.
    cyw43_arch_lwip_end();
    if (!app.client) restart_after_failed_init("MQTT allocation failed");
    log_event(2, "SYSTEM", "MQTT client allocated; starting controller");
    while (true) {
        cyw43_arch_lwip_begin();
        tick();
        cyw43_arch_lwip_end();
        if (app.restart_due) {
            log_event(0, "SYSTEM", "No broker response for %llu s",
                      (unsigned long long)((uptime() - app.last_response) / 1000));
            restart(Cause::NO_RESPONSE, 200);
        }
        watchdog_update();
        if (boot.console_pending && stdio_usb_connected()) {
            boot.console_pending = false;
            log_restart_state();
        }
        sleep_ms(50);
    }
}
