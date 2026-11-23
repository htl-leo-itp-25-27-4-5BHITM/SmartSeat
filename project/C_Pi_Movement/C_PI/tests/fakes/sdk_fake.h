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
constexpr int CYW43_LINK_UP = 3, CYW43_ITF_STA = 0;
constexpr int CYW43_AUTH_WPA2_AES_PSK = 1, CYW43_WL_GPIO_LED_PIN = 0;
constexpr int GPIO_IN = 0, PICO_UNIQUE_BOARD_ID_SIZE_BYTES = 8;
constexpr int MQTT_CONNECT_ACCEPTED = 0, MQTT_CONNECT_DISCONNECTED = 256;
using mqtt_connection_status_t = int;
struct mqtt_client_t { bool connected = false; };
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
inline int radio_initializations = 0;
inline int wifi = 0, wifi_error = 0, connect_error = 0, publish_error = 0;
inline int wifi_attempts = 0, mqtt_attempts = 0, allocations = 0, disconnects = 0, reads = 0;
inline int lock_depth = 0;
inline bool motion = false, led = false;
inline mqtt_client_t client;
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
    wifi = wifi_error = connect_error = publish_error = 0;
    wifi_attempts = mqtt_attempts = allocations = disconnects = reads = lock_depth = 0;
    motion = led = false;
    client = {};
    connection = nullptr;
    request = nullptr;
    connection_arg = request_arg = nullptr;
    sent.clear();
}
}
inline int cyw43_state;
inline absolute_time_t get_absolute_time() { return fake::now; }
inline uint64_t to_ms_since_boot(absolute_time_t time) { return time; }
inline void sleep_ms(unsigned ms) {
    fake::now += ms;
    if (fake::now >= fake::stop_at) throw fake::StopFirmware{};
}
inline void stdio_init_all() {}
inline bool stdio_usb_connected() { return true; }
inline void gpio_init(int) {}
inline void gpio_set_dir(int, int) {}
inline void gpio_pull_down(int) {}
inline bool gpio_get(int) { ++fake::reads; return fake::motion; }
inline void cyw43_arch_gpio_put(int, bool value) { fake::led = value; }
inline int cyw43_arch_init() { ++fake::radio_initializations; return 0; }
inline void cyw43_arch_enable_sta_mode() {}
inline void cyw43_arch_lwip_begin() { ++fake::lock_depth; }
inline void cyw43_arch_lwip_end() { --fake::lock_depth; }
inline int cyw43_tcpip_link_status(int*, int) { return fake::wifi; }
inline int cyw43_arch_wifi_connect_async(const char*, const char*, int) {
    ++fake::wifi_attempts;
    return fake::wifi_error;
}
inline void pico_get_unique_board_id_string(char* buffer, unsigned size) {
    snprintf(buffer, size, "0123456789ABCDEF");
}
inline int ipaddr_aton(const char* address, ip_addr_t*) { return address && *address; }
inline mqtt_client_t* mqtt_client_new() {
    fake::locked();
    ++fake::allocations;
    return &fake::client;
}
inline void mqtt_disconnect(mqtt_client_t* client) {
    fake::locked();
    ++fake::disconnects;
    client->connected = false;
    // Model the documented SDK guarantee: disconnect detaches all pending callbacks.
    fake::request = nullptr;
    fake::connection = nullptr;
    fake::request_arg = fake::connection_arg = nullptr;
}
inline int mqtt_client_connect(mqtt_client_t*, const ip_addr_t*, int,
                               connection_cb callback, void* arg,
                               const mqtt_connect_client_info_t*) {
    fake::locked();
    ++fake::mqtt_attempts;
    fake::connection = callback;
    fake::connection_arg = arg;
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
