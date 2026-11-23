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
struct Publication {
    bool pending = false;
    bool refresh = false;
    uint32_t session = 0;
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
    uint32_t wifi_backoff = RETRY_INITIAL_MS;
    uint32_t mqtt_backoff = RETRY_INITIAL_MS;
    uint32_t session = 0;
    bool last_motion = false;
    Publication publication;
} app;

static void clear_session() {
    // lwIP 2.2 SDK mqtt_disconnect detaches TCP callbacks, cancels the timer and
    // clears pending request callbacks synchronously before these contexts are reused.
    if (app.client) mqtt_disconnect(app.client);
    ++app.session;
    app.publication = {};
    app.last_motion = false;
    app.next_sample = app.next_refresh = 0;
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
    auto* publication = static_cast<Publication*>(arg);
    if (app.state != State::ONLINE || !publication->pending || publication->session != app.session) return;
    log_event(error == ERR_OK ? (publication->refresh ? 3 : 2) : 1, "MQTT",
              error == ERR_OK ? "Broker acknowledged motion" : "Motion acknowledgment failed (%d)", (int)error);
    publication->pending = false;
    // Defer disconnect until tick(): this callback runs inside lwIP request handling.
    // A TCP session can still appear connected while broker acknowledgments time out.
    if (error != ERR_OK) app.deadline = 0;
}

static void observe(bool refresh) {
    // No stored payload and no offline queue. Every attempt checks the input anew.
    if (!gpio_get(18) || app.publication.pending) return;
    char payload[96];
    int length = snprintf(payload, sizeof(payload), "{\"id\":\"%s\",\"motion\":true}", DEVICE_NAME);
    if (length < 0 || length >= (int)sizeof(payload)) {
        log_event(0, "MQTT", "Seat identifier exceeds payload capacity");
        return;
    }
    app.publication = {true, refresh, app.session};
    err_t error = mqtt_publish(app.client, "pico-data", payload, (u16_t)length,
                               1, 0, published, &app.publication);
    if (error != ERR_OK) {
        app.publication.pending = false;
        log_event(1, "MQTT", "Motion queue rejected (%d)", (int)error);
    } else {
        log_event(refresh ? 3 : 2, "MQTT", "Motion queued; awaiting broker acknowledgment");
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
    app.mqtt_backoff = RETRY_INITIAL_MS;
    app.deadline = UINT64_MAX;
    log_event(2, "MQTT", "Connected");
    app.last_motion = gpio_get(18);
    cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, app.last_motion);
    log_event(2, "SENSOR", "Current input %s", app.last_motion ? "active" : "inactive");
    if (app.last_motion) observe(false);
    app.next_refresh = uptime() + MOTION_REFRESH_MS;
    app.next_sample = uptime() + 500;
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
    } else if (now >= app.next_sample) {
        app.next_sample = now + 500;
        bool motion = gpio_get(18);
        cyw43_arch_gpio_put(CYW43_WL_GPIO_LED_PIN, motion);
        bool rising = motion && !app.last_motion;
        if (motion != app.last_motion) log_event(2, "SENSOR", "Input %s", motion ? "active" : "inactive");
        app.last_motion = motion;
        if (rising || now >= app.next_refresh) {
            if (motion) observe(!rising);
            app.next_refresh = now + MOTION_REFRESH_MS;
        }
    }
}

int main() {
    stdio_init_all();
    // Allow a monitor to attach before initialization diagnostics are emitted.
    // Headless startup remains bounded when no USB host is present.
    uint64_t console_deadline = uptime() + 10000;
    while (!stdio_usb_connected() && uptime() < console_deadline) sleep_ms(50);
    sleep_ms(200);
    log_event(2, "SYSTEM", "Starting motion reporter; refresh=%lu ms", (unsigned long)MOTION_REFRESH_MS);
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
