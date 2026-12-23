#pragma once
#include <cstdint>
#include <cstdio>
#include <stdexcept>
#include <string>
#include <vector>

using err_t = int;
using u16_t = uint16_t;
using absolute_time_t = uint64_t;
constexpr int ERR_OK = 0, ERR_MEM = -1, ERR_TIMEOUT = -3;
constexpr int CYW43_LINK_DOWN = 0, CYW43_LINK_JOIN = 1, CYW43_LINK_UP = 3, CYW43_ITF_STA = 0;
constexpr uint32_t CYW43_NONE_PM = 0xa0;
constexpr int CYW43_AUTH_WPA2_AES_PSK = 1, CYW43_WL_GPIO_LED_PIN = 0;
constexpr int GPIO_IN = 0, PICO_UNIQUE_BOARD_ID_SIZE_BYTES = 8;
constexpr int MQTT_CONNECT_ACCEPTED = 0, MQTT_CONNECT_DISCONNECTED = 256;
using mqtt_connection_status_t = int;
struct altcp_pcb { bool error_callback = true; };
struct mqtt_client_t { bool connected = false; altcp_pcb* conn = nullptr; };
struct ip_addr_t {};
struct mqtt_connect_client_info_t {
    const char* client_id = nullptr;
    unsigned keep_alive = 0;
    const char* client_user = nullptr;
    const char* client_pass = nullptr;
};
using connection_cb = void (*)(mqtt_client_t*, void*, mqtt_connection_status_t);
using request_cb = void (*)(void*, err_t);
struct Sent {
    std::string topic, payload;
    int qos, retain;
};
namespace fake {
inline uint64_t now = 0;
inline uint64_t stop_at = UINT64_MAX;
struct StopFirmware {};
struct Rebooted {};       // Controlled watchdog_reboot().
struct WatchdogExpired {};
inline int radio_initializations = 0;
inline int radio_error = 0, power_error = 0, power_calls = 0, power_before_wifi = 0;
inline int leaves = 0, forced_link_downs = 0, led_writes = 0, rssi_error = 0;
inline bool usb_connected = true, address_valid = true, allocation_fails = false, station_fails = false;
inline bool watchdog_reset = false; // Survives reset() like the scratch registers.
inline uint64_t usb_attach_at = UINT64_MAX;
inline uint64_t watchdog_timeout = 0, watchdog_fed = 0;
inline int watchdog_feeds = 0;
inline int wifi = 0, wifi_error = 0, connect_error = 0, publish_error = 0;
inline int wifi_attempts = 0, mqtt_attempts = 0, allocations = 0, disconnects = 0, reads = 0;
inline int lock_depth = 0;
inline bool motion = false, led = false;
inline mqtt_client_t client;
inline altcp_pcb tcp;
inline int aborts = 0;
inline connection_cb connection = nullptr;
inline request_cb request = nullptr;
inline void* connection_arg = nullptr;
inline void* request_arg = nullptr;
inline std::vector<Sent> sent;
inline void locked() {
    if (!lock_depth) throw std::runtime_error("Unprotected lwIP access");
}
inline void reset() {
    now = 0;
    stop_at = UINT64_MAX;
    radio_initializations = 0;
    radio_error = power_error = power_calls = power_before_wifi = 0;
    leaves = forced_link_downs = led_writes = rssi_error = 0;
    usb_connected = address_valid = true;
    allocation_fails = station_fails = false;
    usb_attach_at = UINT64_MAX;
    watchdog_timeout = watchdog_fed = 0;
    watchdog_feeds = 0;
    wifi = wifi_error = connect_error = publish_error = 0;
    wifi_attempts = mqtt_attempts = allocations = disconnects = reads = lock_depth = 0;
    motion = led = false;
    client = {};
    tcp = {};
    aborts = 0;
    connection = nullptr;
    request = nullptr;
    connection_arg = request_arg = nullptr;
    sent.clear();
}
}
struct FakeRadio { uint8_t itf_state; };
inline FakeRadio cyw43_state{};
inline absolute_time_t get_absolute_time() { return fake::now; }
inline uint64_t to_ms_since_boot(absolute_time_t time) { return time; }
inline void sleep_ms(unsigned ms) {
    fake::now += ms;
    if (fake::watchdog_timeout && fake::now - fake::watchdog_fed >= fake::watchdog_timeout) {
        fake::watchdog_reset = true;
        throw fake::WatchdogExpired{};
    }
    if (fake::now >= fake::stop_at) throw fake::StopFirmware{};
}
struct FakeWatchdog { uint32_t scratch[8]; };
inline FakeWatchdog fake_watchdog{};
inline FakeWatchdog* const watchdog_hw = &fake_watchdog;
constexpr uint32_t WATCHDOG_NON_REBOOT_MAGIC = 0x6ab73121;
inline bool watchdog_caused_reboot() { return fake::watchdog_reset; }
inline bool watchdog_enable_caused_reboot() {
    return fake::watchdog_reset && watchdog_hw->scratch[4] == WATCHDOG_NON_REBOOT_MAGIC;
}
inline void watchdog_update() { fake::watchdog_fed = fake::now; ++fake::watchdog_feeds; }
inline void watchdog_enable(uint32_t ms, bool) {
    watchdog_hw->scratch[4] = WATCHDOG_NON_REBOOT_MAGIC;
    fake::watchdog_timeout = ms;
    fake::watchdog_fed = fake::now;
}
inline void watchdog_reboot(uint32_t, uint32_t, uint32_t) {
    watchdog_hw->scratch[4] = 0;
    fake::watchdog_reset = true;
    throw fake::Rebooted{};
}
inline void tight_loop_contents() {}
inline void stdio_init_all() {}
inline bool stdio_usb_connected() { return fake::usb_connected || fake::now >= fake::usb_attach_at; }
inline void gpio_init(int) {}
inline void gpio_set_dir(int, int) {}
inline void gpio_pull_down(int) {}
inline bool gpio_get(int) { ++fake::reads; return fake::motion; }
inline void cyw43_arch_gpio_put(int, bool value) { fake::led = value; ++fake::led_writes; }
inline int cyw43_arch_init() { ++fake::radio_initializations; return fake::radio_error; }
// Like the SDK, a failed chip start is visible only in itf_state.
inline void cyw43_arch_enable_sta_mode() { cyw43_state.itf_state = fake::station_fails ? 0 : 1 << CYW43_ITF_STA; }
inline void cyw43_arch_lwip_begin() { ++fake::lock_depth; }
inline void cyw43_arch_lwip_end() { --fake::lock_depth; }
inline int cyw43_wifi_pm(FakeRadio*, uint32_t mode) {
    if (mode == CYW43_NONE_PM) ++fake::power_calls;
    return fake::power_error;
}
// Leaving does not change the link by itself; tests decide whether the event arrives.
inline int cyw43_wifi_leave(FakeRadio*, int) { ++fake::leaves; return 0; }
inline void cyw43_cb_tcpip_set_link_down(FakeRadio*, int) {
    fake::locked();
    ++fake::forced_link_downs;
    fake::wifi = CYW43_LINK_JOIN;
}
inline int cyw43_wifi_get_rssi(FakeRadio*, int32_t* rssi) { *rssi = -61; return fake::rssi_error; }
inline int cyw43_tcpip_link_status(FakeRadio*, int) { return fake::wifi; }
inline int cyw43_arch_wifi_connect_async(const char*, const char*, int) {
    if (!fake::wifi_attempts++) fake::power_before_wifi = fake::power_calls;
    return fake::wifi_error;
}
inline void pico_get_unique_board_id_string(char* buffer, unsigned size) {
    snprintf(buffer, size, "0123456789ABCDEF");
}
inline int ipaddr_aton(const char* address, ip_addr_t*) { return address && *address && fake::address_valid; }
inline mqtt_client_t* mqtt_client_new() {
    fake::locked();
    ++fake::allocations;
    return fake::allocation_fails ? nullptr : &fake::client;
}
inline void altcp_err(altcp_pcb* connection, void (*callback)(void*, err_t)) {
    connection->error_callback = callback != nullptr;
}
inline void altcp_abort(altcp_pcb* connection) {
    fake::locked();
    if (connection->error_callback) throw std::runtime_error("Abort would call back into the client");
    ++fake::aborts;
}
inline void mqtt_disconnect(mqtt_client_t* client) {
    fake::locked();
    if (client->conn) throw std::runtime_error("Graceful close keeps data of a dead connection");
    ++fake::disconnects;
    client->connected = false;
    // Model the documented SDK guarantee: disconnect detaches all pending callbacks.
    fake::request = nullptr;
    fake::connection = nullptr;
    fake::request_arg = fake::connection_arg = nullptr;
}
inline int mqtt_client_connect(mqtt_client_t* client, const ip_addr_t*, int,
                               connection_cb callback, void* arg,
                               const mqtt_connect_client_info_t*) {
    fake::locked();
    ++fake::mqtt_attempts;
    fake::connection = callback;
    fake::connection_arg = arg;
    fake::tcp.error_callback = true;
    client->conn = fake::connect_error ? nullptr : &fake::tcp;
    return fake::connect_error;
}
inline bool mqtt_client_is_connected(mqtt_client_t* client) {
    fake::locked();
    return client->connected;
}
inline int mqtt_publish(mqtt_client_t*, const char* topic, const void* payload,
                        u16_t length, int qos, int retain, request_cb callback, void* arg) {
    fake::locked();
    if (fake::publish_error) return fake::publish_error;
    fake::sent.push_back({topic, std::string(static_cast<const char*>(payload), length), qos, retain});
    fake::request = callback;
    fake::request_arg = arg;
    return ERR_OK;
}
