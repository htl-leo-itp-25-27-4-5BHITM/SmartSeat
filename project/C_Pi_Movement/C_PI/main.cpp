#include <stdio.h>
#include <stdarg.h>
#include <stdint.h>
#include <cstdlib>
#include "pico/cyw43_arch.h"
#include "pico/stdlib.h"
#include "pico/stdio_usb.h"
#include "pico/unique_id.h"
#include "lwip/apps/mqtt.h"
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

enum class State { WIFI_CONNECTING, MQTT_CONNECTING, ONLINE, RETRY_WAIT };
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
    Publication publication;
} app;

static void clear_session() {
    // lwIP 2.2 SDK mqtt_disconnect detaches TCP callbacks, cancels the timer and
    // clears pending request callbacks synchronously before these contexts are reused.
    if (app.client) mqtt_disconnect(app.client);
    ++app.session;
    app.publication = {};
    app.last_motion = false;
    app.deferred_motion = false;
    app.next_sample = app.next_refresh = app.next_liveness = 0;
    cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, false);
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

static void connected(mqtt_client_t* client, void*, mqtt_connection_status_t status) {
    if (client != app.client || (app.state != State::MQTT_CONNECTING && app.state != State::ONLINE)) return;
    if (status != MQTT_CONNECT_ACCEPTED) {
        // Controller owns cleanup and retries; callback only reports failure.
        app.deadline = 0;
        log_event(1, "MQTT", "Connection ended/rejected (%d)", (int)status);
        return;
    }
    app.state = State::ONLINE;
    if (!app.recovering_publish) app.mqtt_backoff = RETRY_INITIAL_MS;
    app.deadline = UINT64_MAX;
    log_event(2, "MQTT", "Connected");
    app.last_motion = gpio_get(18);
    cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, app.last_motion);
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
    app.deadline = uptime() + MQTT_ATTEMPT_MS;
    log_event(2, "MQTT", "Starting connection attempt");
    err_t error = mqtt_client_connect(app.client, &app.address, 1883, connected, nullptr, &app.info);
    if (error != ERR_OK) retry(Layer::MQTT, "Connection start failed");
}

static void publish_online(uint64_t now) {
    bool liveness_due = now >= app.next_liveness;
    bool refresh_due = app.last_motion && now >= app.next_refresh;
    bool rising = false;
    if (now >= app.next_sample || (!app.publication.pending && (liveness_due || refresh_due))) {
        app.next_sample = now + 500;
        bool motion = gpio_get(18);
        cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, motion);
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
    }
}

static void tick() {
    uint64_t now = uptime();
    int wifi = cyw43_tcpip_link_status(&cyw43_state, CYW43_ITF_STA);
    if (app.state == State::RETRY_WAIT) {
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
        if (now >= app.deadline) retry(Layer::MQTT, "Connection failed or deadline expired");
    } else if (app.deadline == 0 || !mqtt_client_is_connected(app.client)) {
        retry(Layer::MQTT, "Session lost");
    } else if (app.publication.pending && now >= app.publication.ack_deadline) {
        app.recovering_publish = true;
        retry(Layer::MQTT, app.publication.kind == MessageKind::MOTION
              ? "motion acknowledgment timeout" : "heartbeat acknowledgment timeout");
    } else {
        publish_online(now);
    }
}

int main() {
    stdio_init_all();
    // Allow a monitor to attach before initialization diagnostics are emitted.
    // Headless startup remains bounded when no USB host is present.
    uint64_t console_deadline = uptime() + 10000;
    while (!stdio_usb_connected() && uptime() < console_deadline) sleep_ms(50);
    sleep_ms(200);
    log_event(2, "SYSTEM", "Starting motion reporter; refresh=%lu ms, liveness=%lu ms",
              (unsigned long)MOTION_REFRESH_MS, (unsigned long)LIVENESS_INTERVAL_MS);
    if (!WIFI_NAME || !*WIFI_NAME || !WIFI_PASSWORDV || !*WIFI_PASSWORDV
            || !MQTT_SERVERV || !*MQTT_SERVERV) {
        log_event(0, "SYSTEM", "Missing configuration; provide local .env and rebuild firmware");
        while (true) sleep_ms(1000);
    }
    gpio_init(18);
    gpio_set_dir(18, GPIO_IN);
    gpio_pull_down(18);
    log_event(2, "SYSTEM", "Initializing radio");
    if (cyw43_arch_init()) {
        log_event(0, "SYSTEM", "Radio initialization failed; manual intervention required");
        return 1;
    }
    log_event(2, "SYSTEM", "Radio initialized; enabling station mode");
    cyw43_arch_enable_sta_mode();
    log_event(2, "SYSTEM", "Station mode enabled");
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
    if (!ipaddr_aton(MQTT_SERVERV, &app.address)) {
        log_event(0, "SYSTEM", "Invalid broker IP configuration; manual intervention required");
        return 1;
    }
    log_event(2, "SYSTEM", "Broker address validated; allocating MQTT client");
    cyw43_arch_lwip_begin();
    app.client = mqtt_client_new(); // One client for the complete device lifetime.
    cyw43_arch_lwip_end();
    if (!app.client) {
        log_event(0, "SYSTEM", "MQTT allocation failed; manual intervention required");
        return 1;
    }
    log_event(2, "SYSTEM", "MQTT client allocated; starting controller");
    while (true) {
        cyw43_arch_lwip_begin();
        tick();
        cyw43_arch_lwip_end();
        sleep_ms(50);
    }
}
