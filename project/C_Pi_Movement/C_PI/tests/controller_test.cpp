// Execute the real firmware controller with deterministic SDK boundary doubles.
// No copied state machine, wall-clock sleeps, network access or device credentials.
#include "sdk_fake.h"
#include <cstdarg>
#include <functional>
#include <iostream>

static std::string captured;
static int capture_vprintf(const char* format, va_list args) {
    char buffer[512];
    int size = vsnprintf(buffer, sizeof(buffer), format, args);
    captured += buffer;
    return size;
}
static int capture_printf(const char* format, ...) {
    va_list args;
    va_start(args, format);
    int size = capture_vprintf(format, args);
    va_end(args);
    return size;
}
#define printf capture_printf
#define vprintf capture_vprintf
#define main firmware_main
#include "../main.cpp"
#undef main
#undef printf
#undef vprintf

#define CHECK(condition) do { if (!(condition)) throw std::runtime_error( \
    std::string(__func__) + ":" + std::to_string(__LINE__) + ": " #condition); } while (false)

static void locked(const std::function<void()>& action) {
    cyw43_arch_lwip_begin();
    action();
    cyw43_arch_lwip_end();
    CHECK(fake::lock_depth == 0);
}
static void reset() {
    fake::reset();
    app = {};
    captured.clear();
    locked([] { app.client = mqtt_client_new(); });
}
static void step(uint64_t time) {
    fake::now = time;
    locked([] { tick(); });
}
static void connection(int status) {
    CHECK(fake::connection != nullptr);
    fake::client.connected = status == MQTT_CONNECT_ACCEPTED;
    locked([&] { fake::connection(app.client, fake::connection_arg, status); });
}
static void ack(int error = ERR_OK) {
    CHECK(fake::request != nullptr);
    auto callback = fake::request;
    auto arg = fake::request_arg;
    fake::request = nullptr;
    fake::request_arg = nullptr;
    locked([&] { callback(arg, error); });
}
static void online(bool motion = false) {
    reset();
    fake::motion = motion;
    step(0);
    CHECK(app.state == State::WIFI_CONNECTING);
    fake::wifi = CYW43_LINK_UP;
    step(50);
    CHECK(app.state == State::MQTT_CONNECTING);
    connection(MQTT_CONNECT_ACCEPTED);
    CHECK(app.state == State::ONLINE);
}
static void wifi_deadline_and_no_overlap() {
    reset();
    step(0);
    CHECK(fake::wifi_attempts == 1);
    step(WIFI_ATTEMPT_MS - 1);
    CHECK(fake::wifi_attempts == 1);
    CHECK(app.state == State::WIFI_CONNECTING);
    step(WIFI_ATTEMPT_MS);
    CHECK(app.state == State::RETRY_WAIT);
    CHECK(app.deadline >= fake::now + RETRY_INITIAL_MS);
    step(app.deadline - 1);
    CHECK(fake::wifi_attempts == 1);
    step(app.deadline);
    CHECK(fake::wifi_attempts == 2);
    CHECK(fake::allocations == 1);
    CHECK(fake::reads == 0);
}
static void start_failures_backoff_and_cap() {
    reset();
    fake::wifi_error = ERR_TIMEOUT;
    uint32_t expected = RETRY_INITIAL_MS;
    for (int i = 0; i < 20; ++i) {
        step(app.deadline);
        CHECK(app.state == State::RETRY_WAIT);
        uint64_t delay = app.deadline - fake::now;
        CHECK(delay >= expected && delay <= RETRY_CAP_MS);
        CHECK(delay <= expected + 250);
        expected = expected > RETRY_CAP_MS / 2 ? RETRY_CAP_MS : expected * 2;
    }
    CHECK(fake::allocations == 1);
    fake::wifi_error = 0;
    step(app.deadline);
    fake::wifi = CYW43_LINK_UP;
    step(fake::now + 50);
    CHECK(app.wifi_backoff == RETRY_INITIAL_MS);
    CHECK(app.state == State::MQTT_CONNECTING);
}
static void mqtt_deadline_and_wifi_preserved() {
    reset();
    step(0);
    fake::wifi = CYW43_LINK_UP;
    step(50);
    step(50 + MQTT_ATTEMPT_MS - 1);
    CHECK(fake::mqtt_attempts == 1);
    step(50 + MQTT_ATTEMPT_MS);
    CHECK(app.state == State::RETRY_WAIT && app.retry == Layer::MQTT);
    step(app.deadline);
    CHECK(fake::wifi_attempts == 1 && fake::mqtt_attempts == 2);
    CHECK(fake::allocations == 1);
}
static void wifi_rejection_and_mqtt_backoff_cap() {
    reset();
    step(0);
    fake::wifi = -3; // Authentication rejection from the Wi-Fi status API.
    step(50);
    CHECK(app.state == State::RETRY_WAIT && app.retry == Layer::WIFI);
    step(app.deadline);
    fake::wifi = CYW43_LINK_UP;
    step(fake::now + 50);
    uint32_t expected = RETRY_INITIAL_MS;
    for (int i = 0; i < 20; ++i) {
        connection(5);
        step(fake::now + 50);
        uint64_t delay = app.deadline - fake::now;
        CHECK(delay >= expected && delay <= RETRY_CAP_MS);
        CHECK(delay <= expected + 250);
        CHECK(app.retry == Layer::MQTT);
        expected = expected > RETRY_CAP_MS / 2 ? RETRY_CAP_MS : expected * 2;
        step(app.deadline);
    }
    connection(MQTT_CONNECT_ACCEPTED);
    CHECK(app.mqtt_backoff == RETRY_INITIAL_MS);
    CHECK(fake::wifi_attempts == 2 && fake::allocations == 1);
}
static void mqtt_rejection_and_queue_start_error() {
    reset();
    fake::connect_error = ERR_MEM;
    step(0);
    fake::wifi = CYW43_LINK_UP;
    step(50);
    CHECK(app.state == State::RETRY_WAIT);
    CHECK(app.retry == Layer::MQTT);
    fake::connect_error = ERR_OK;
    step(app.deadline);
    connection(5); // Broker rejects authentication.
    step(fake::now + 50);
    CHECK(app.state == State::RETRY_WAIT);
    step(app.deadline);
    connection(MQTT_CONNECT_ACCEPTED);
    CHECK(app.mqtt_backoff == RETRY_INITIAL_MS);
}
static void rising_edge_payload_refresh_and_falling_edge() {
    online();
    CHECK(fake::sent.size() == 1);
    CHECK(fake::sent[0].payload == std::string("{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"") + DEVICE_NAME + "\"}}");
    ack();
    fake::motion = true;
    step(app.next_sample);
    CHECK(fake::sent.size() == 2);
    CHECK(fake::sent[1].topic == "pico-data");
    CHECK(fake::sent[1].payload == std::string("{\"messageType\":\"motion\",\"data\":{\"id\":\"") + DEVICE_NAME + "\",\"motion\":true}}");
    CHECK(fake::sent[1].qos == 1 && fake::sent[1].retain == 0);
    ack();
    auto refresh = app.next_refresh;
    step(refresh - 500);
    CHECK(fake::sent.size() == 2);
    step(refresh);
    CHECK(fake::sent.size() == 3);
    ack();
    fake::motion = false;
    step(app.next_sample);
    step(app.next_refresh);
    CHECK(fake::sent.size() == 3);
    step(app.next_liveness);
    CHECK(fake::sent.size() == 4);
    CHECK(fake::sent.back().payload == std::string("{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"") + DEVICE_NAME + "\"}}");
}
static void reconnect_samples_active_and_inactive() {
    for (bool motion : {false, true}) {
        online();
        ack();
        fake::wifi = 0;
        step(100);
        CHECK(app.state == State::RETRY_WAIT && app.retry == Layer::WIFI);
        CHECK(!app.last_motion && !app.publication.pending);
        CHECK(app.next_sample == 0 && app.next_refresh == 0 && app.next_liveness == 0);
        fake::motion = motion;
        step(app.deadline);
        fake::wifi = CYW43_LINK_UP;
        step(fake::now + 50);
        connection(MQTT_CONNECT_ACCEPTED);
        CHECK(fake::sent.size() == 2u);
        CHECK(fake::sent.back().payload == (motion
              ? std::string("{\"messageType\":\"motion\",\"data\":{\"id\":\"") + DEVICE_NAME + "\",\"motion\":true}}"
              : std::string("{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"") + DEVICE_NAME + "\"}}"));
        CHECK(fake::allocations == 1);
    }
}
static void offline_pulse_is_not_sampled_or_replayed() {
    online();
    ack();
    connection(MQTT_CONNECT_DISCONNECTED);
    step(100);
    int reads = fake::reads;
    fake::motion = true;
    step(200);
    fake::motion = false;
    step(300);
    CHECK(fake::reads == reads);
    step(app.deadline);
    connection(MQTT_CONNECT_ACCEPTED);
    CHECK(fake::sent.size() == 2);
    CHECK(fake::sent.back().payload.find("heartbeat") != std::string::npos);
}
static void wifi_loss_during_mqtt_attempt_recovers_wifi_first() {
    reset();
    step(0);
    fake::wifi = CYW43_LINK_UP;
    step(50);
    fake::wifi = 0;
    step(100);
    CHECK(app.retry == Layer::WIFI);
    step(app.deadline);
    CHECK(fake::wifi_attempts == 2 && fake::mqtt_attempts == 1);
}
static void failed_queue_does_not_replay_after_motion_ends() {
    online();
    ack();
    fake::publish_error = ERR_MEM;
    fake::motion = true;
    step(app.next_sample);
    CHECK(!app.publication.pending && fake::sent.size() == 1);
    CHECK(captured.find("Motion queue rejected") != std::string::npos);
    auto retry_at = app.next_liveness;
    CHECK(retry_at == fake::now + RETRY_INITIAL_MS);
    fake::publish_error = ERR_OK;
    step(retry_at - 1);
    CHECK(fake::sent.size() == 1 && app.next_sample > retry_at);
    fake::motion = false;
    step(retry_at);
    CHECK(fake::sent.size() == 2);
    CHECK(fake::sent.back().payload.find("heartbeat") != std::string::npos);
    ack();
    fake::motion = true;
    step(app.next_sample);
    CHECK(fake::sent.size() == 3);
}
static void failed_ack_and_bounded_inflight() {
    online(true);
    CHECK(fake::sent.size() == 1 && app.publication.pending);
    step(app.publication.ack_deadline - 1);
    CHECK(fake::sent.size() == 1); // No second payload while an ack is outstanding.
    ack(ERR_TIMEOUT);
    CHECK(!app.publication.pending && app.state == State::ONLINE);
    CHECK(captured.find("motion acknowledgment failed") != std::string::npos);
    CHECK(app.deadline == 0);
    fake::motion = false;
    step(fake::now + 50);
    CHECK(app.state == State::RETRY_WAIT && app.retry == Layer::MQTT);
    CHECK(fake::request == nullptr);
    CHECK(fake::sent.size() == 1);
    step(app.deadline);
    CHECK(app.state == State::MQTT_CONNECTING);
    connection(MQTT_CONNECT_ACCEPTED);
    CHECK(app.state == State::ONLINE && app.publication.pending);
    CHECK(fake::sent.back().payload.find("heartbeat") != std::string::npos);
    ack();
    fake::motion = true;
    step(app.next_sample);
    CHECK(fake::sent.size() == 3);
}
static void ack_deadline_boundary() {
    for (uint64_t elapsed : {4999, 5000, 5001}) {
        online();
        const auto due = app.publication.ack_deadline;
        const auto liveness = app.next_liveness;
        CHECK(due == fake::now + 5000);
        fake::now += elapsed;
        ack();
        CHECK(app.next_liveness == liveness);
        if (fake::now < due) {
            CHECK(!app.publication.pending);
            CHECK(captured.find("Broker acknowledged heartbeat") != std::string::npos);
            step(due);
            CHECK(app.state == State::ONLINE && fake::disconnects == 0);
        } else {
            CHECK(app.publication.pending);
            CHECK(captured.find("Broker acknowledged heartbeat") == std::string::npos);
            step(fake::now);
            CHECK(app.state == State::RETRY_WAIT);
            CHECK(captured.find("heartbeat acknowledgment timeout") != std::string::npos);
        }
    }
}
static void missing_ack_reconnects_with_current_input() {
    for (bool motion : {false, true}) {
        online(motion);
        const auto due = app.publication.ack_deadline;
        const auto old_session = app.session;
        step(due - 1);
        CHECK(fake::client.connected && fake::disconnects == 0);
        CHECK(fake::request != nullptr && fake::sent.size() == 1);
        fake::motion = !motion;
        step(due + 25);
        CHECK(app.state == State::RETRY_WAIT && app.retry == Layer::MQTT);
        CHECK(fake::disconnects == 1 && fake::request == nullptr);
        CHECK(!app.publication.pending && app.session != old_session);
        const std::string timeout = motion ? "motion acknowledgment timeout" : "heartbeat acknowledgment timeout";
        const auto first_log = captured.find(timeout);
        CHECK(first_log != std::string::npos);
        step(app.deadline - 1);
        CHECK(fake::sent.size() == 1 && fake::mqtt_attempts == 1);
        step(app.deadline);
        connection(MQTT_CONNECT_ACCEPTED);
        CHECK(fake::wifi_attempts == 1 && fake::sent.size() == 2);
        CHECK(fake::sent.back().payload.find(motion ? "heartbeat" : "motion") != std::string::npos);
        CHECK(captured.find(timeout, first_log + timeout.size()) == std::string::npos);
        ack();
    }
}
static void repeated_publication_failures_increase_backoff_until_ack() {
    online();
    uint32_t expected = RETRY_INITIAL_MS;
    for (int failure = 0; failure < 8; ++failure) {
        CHECK(app.mqtt_backoff == expected);
        if (failure % 2 == 0) step(app.publication.ack_deadline);
        else {
            ack(ERR_TIMEOUT);
            step(fake::now + 50);
        }
        CHECK(app.state == State::RETRY_WAIT && app.retry == Layer::MQTT);
        const auto delay = app.deadline - fake::now;
        CHECK(delay >= expected && delay <= RETRY_CAP_MS && delay <= expected + 250);
        expected = expected > RETRY_CAP_MS / 2 ? RETRY_CAP_MS : expected * 2;
        if (failure == 0) {
            fake::wifi = 0;
            step(app.deadline);
            CHECK(app.state == State::WIFI_CONNECTING);
            fake::wifi = CYW43_LINK_UP;
            step(fake::now + 50);
        } else {
            step(app.deadline);
        }
        connection(MQTT_CONNECT_ACCEPTED);
    }
    CHECK(app.mqtt_backoff == RETRY_CAP_MS);
    ack();
    CHECK(app.mqtt_backoff == RETRY_INITIAL_MS);
    step(app.next_liveness);
    step(app.publication.ack_deadline);
    CHECK(app.deadline - fake::now >= RETRY_INITIAL_MS);
    CHECK(app.deadline - fake::now <= RETRY_INITIAL_MS + 250);
}
static void disconnect_cancels_callbacks_and_stale_outcomes() {
    online(true);
    Publication old_context = app.publication;
    fake::wifi = 0;
    step(100);
    CHECK(fake::request == nullptr && fake::connection == nullptr);
    CHECK(!app.publication.pending && app.session != old_context.session);
    locked([&] { published(&old_context, ERR_TIMEOUT); });
    CHECK(app.state == State::RETRY_WAIT);
    fake::motion = false;
    step(app.deadline);
    fake::wifi = CYW43_LINK_UP;
    step(fake::now + 50);
    connection(MQTT_CONNECT_ACCEPTED);
    CHECK(fake::now < old_context.ack_deadline);
    const auto new_deadline = app.publication.ack_deadline;
    auto logs = captured;
    locked([&] { published(&old_context, ERR_OK); });
    CHECK(captured == logs && app.publication.pending);
    CHECK(app.publication.ack_deadline == new_deadline);
    CHECK(fake::sent.size() == 2);
}
static void repeated_mqtt_recovery_reuses_client() {
    online();
    ack();
    for (int i = 0; i < 100; ++i) {
        connection(MQTT_CONNECT_DISCONNECTED);
        step(fake::now + 50);
        step(app.deadline);
        connection(MQTT_CONNECT_ACCEPTED);
        ack();
    }
    CHECK(fake::allocations == 1 && fake::wifi_attempts == 1);
    CHECK(fake::mqtt_attempts == 101);
    CHECK(app.state == State::ONLINE);
}
static void idle_cadence_and_motion_suppresses_heartbeat() {
    online(false);
    CHECK(fake::sent.size() == 1 && fake::sent.back().payload.find("heartbeat") != std::string::npos);
    const auto accepted_at = fake::now;
    fake::now = accepted_at + 4000;
    ack();
    uint64_t deadline = app.next_liveness;
    CHECK(deadline == accepted_at + LIVENESS_INTERVAL_MS);
    step(deadline - 1);
    CHECK(fake::sent.size() == 1);
    step(deadline);
    CHECK(fake::sent.size() == 2 && fake::sent.back().payload.find("heartbeat") != std::string::npos);
    ack();

    fake::motion = true;
    step(app.next_sample);
    CHECK(fake::sent.back().payload.find("motion") != std::string::npos);
    ack();
    deadline = app.next_liveness;
    app.next_refresh = deadline;
    step(deadline);
    CHECK(fake::sent.size() == 4);
    CHECK(fake::sent.back().payload.find("motion") != std::string::npos);
}
static void busy_slot_delays_due_liveness() {
    online();
    app.next_liveness = fake::now + 1000; // Model a configured interval shorter than the ACK deadline.
    step(app.next_liveness);
    CHECK(app.publication.pending && fake::sent.size() == 1);
    fake::now += 100;
    CHECK(fake::now < app.next_sample);
    ack();
    step(fake::now);
    CHECK(fake::sent.size() == 2 && fake::sent.back().payload.find("heartbeat") != std::string::npos);
}
static void sampled_motion_starts_are_coalesced_and_prioritized() {
    online();
    for (bool motion : {true, false, true, false}) {
        fake::motion = motion;
        step(app.next_sample);
    }
    CHECK(fake::sent.size() == 1);
    app.next_liveness = fake::now;
    ack();
    step(fake::now + 50);
    CHECK(fake::sent.size() == 2 && fake::sent.back().payload.find("motion") != std::string::npos);
    ack();
    step(app.next_refresh);
    CHECK(fake::sent.size() == 2); // Idle refresh does not repeat the deferred motion.
}
static void rejected_deferred_motion_retries_with_current_input() {
    online();
    fake::motion = true;
    step(app.next_sample);
    fake::motion = false;
    step(app.next_sample);
    ack();
    fake::publish_error = ERR_MEM;
    step(fake::now + 50);
    CHECK(fake::now < app.next_sample);
    CHECK(fake::sent.size() == 1 && !app.publication.pending);
    CHECK(captured.find("Motion queue rejected") != std::string::npos);
    CHECK(app.next_liveness == fake::now + RETRY_INITIAL_MS);
    fake::publish_error = ERR_OK;
    step(app.next_liveness);
    CHECK(fake::sent.size() == 2 && fake::sent.back().payload.find("heartbeat") != std::string::npos);
}
static void deferred_motion_is_discarded_on_session_loss() {
    for (bool timeout : {false, true}) {
        online();
        fake::motion = true;
        step(app.next_sample);
        fake::motion = false;
        step(app.next_sample);
        if (timeout) step(app.publication.ack_deadline);
        else {
            connection(MQTT_CONNECT_DISCONNECTED);
            step(fake::now + 50);
        }
        CHECK(app.state == State::RETRY_WAIT && fake::sent.size() == 1);
        step(app.deadline);
        connection(MQTT_CONNECT_ACCEPTED);
        CHECK(fake::sent.size() == 2 && fake::sent.back().payload.find("heartbeat") != std::string::npos);
        ack();
        step(fake::now + 50);
        CHECK(fake::sent.size() == 2);
    }
}
static void logging_levels_and_secrets() {
    online(true);
    CHECK(captured.find("INFO MQTT Motion queued; awaiting broker acknowledgment") != std::string::npos);
    CHECK(captured.find("Broker acknowledged motion") == std::string::npos);
    ack();
    CHECK(captured.find("INFO MQTT Broker acknowledged motion") != std::string::npos);
    auto initial_logs = captured;
    captured.clear();
    for (int i = 0; i < 12; ++i) { step(app.next_refresh); ack(); }
    if (LOG_LEVEL == 2) CHECK(captured.empty());
    else {
        CHECK(captured.find("DEBUG MQTT Motion queued") != std::string::npos);
        CHECK(captured.find("DEBUG MQTT Broker acknowledged motion") != std::string::npos);
    }
    auto all_logs = initial_logs + captured;
    CHECK(all_logs.find(WIFI_PASSWORDV) == std::string::npos);
    CHECK(all_logs.find(MQTT_PASSWORDV) == std::string::npos);
    CHECK(all_logs.find(MQTT_USERNAMEV) == std::string::npos);
    CHECK(all_logs.find(WIFI_NAME) == std::string::npos);
}

int main() {
    const std::pair<const char*, void (*)()> tests[] = {
        {"wifi deadline and single attempt", wifi_deadline_and_no_overlap},
        {"start errors and capped backoff", start_failures_backoff_and_cap},
        {"mqtt deadline preserves wifi", mqtt_deadline_and_wifi_preserved},
        {"wifi rejection and mqtt backoff cap", wifi_rejection_and_mqtt_backoff_cap},
        {"mqtt rejection and immediate error", mqtt_rejection_and_queue_start_error},
        {"payload, refresh, falling edge", rising_edge_payload_refresh_and_falling_edge},
        {"current active/inactive reconnect", reconnect_samples_active_and_inactive},
        {"offline-only pulse discarded", offline_pulse_is_not_sampled_or_replayed},
        {"wifi loss during mqtt acceptance", wifi_loss_during_mqtt_attempt_recovers_wifi_first},
        {"queue failure uses fresh input", failed_queue_does_not_replay_after_motion_ends},
        {"ack failure and bounded inflight", failed_ack_and_bounded_inflight},
        {"five-second acknowledgment boundary", ack_deadline_boundary},
        {"missing acknowledgment recovers current input", missing_ack_reconnects_with_current_input},
        {"publication failures preserve backoff", repeated_publication_failures_increase_backoff_until_ack},
        {"callback cleanup and stale session", disconnect_cancels_callbacks_and_stale_outcomes},
        {"100 recoveries reuse one client", repeated_mqtt_recovery_reuses_client},
        {"idle cadence and motion priority", idle_cadence_and_motion_suppresses_heartbeat},
        {"busy slot delays a due liveness attempt", busy_slot_delays_due_liveness},
        {"sampled motion starts coalesce before liveness", sampled_motion_starts_are_coalesced_and_prioritized},
        {"deferred motion rejection retries with current input", rejected_deferred_motion_retries_with_current_input},
        {"deferred motion is discarded on session loss", deferred_motion_is_discarded_on_session_loss},
        {"quiet info and detailed debug", logging_levels_and_secrets},
    };
    int failures = 0;
    for (const auto& test : tests) {
        try { test.second(); std::cout << "PASS " << test.first << '\n'; }
        catch (const std::exception& error) { ++failures; std::cerr << "FAIL " << test.first << ": " << error.what() << '\n'; }
    }
    return failures ? 1 : 0;
}
