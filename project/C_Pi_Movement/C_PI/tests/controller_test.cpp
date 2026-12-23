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
    fake::watchdog_reset = false;
    fake_watchdog = {};
    app = {};
    boot = {};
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
static void advance(uint64_t until) {
    while (fake::now < until) step(fake::now + 50 < until ? fake::now + 50 : until);
}
// The old association ends and a new one comes up; MQTT starts on the second step.
static void finish_rejoin() {
    CHECK(app.state == State::WIFI_LEAVING);
    fake::wifi = CYW43_LINK_DOWN;
    step(fake::now + 50);
    CHECK(app.state == State::WIFI_CONNECTING);
    fake::wifi = CYW43_LINK_UP;
    step(fake::now + 50);
    CHECK(app.state == State::MQTT_CONNECTING);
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
    CHECK(fake::leaves == 0 && app.mqtt_failures == 0); // Refusals prove the network path.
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
        CHECK(fake::disconnects == 1 && fake::aborts == 1 && fake::request == nullptr);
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
    int rejoins = 0;
    for (int failure = 0; failure < 8; ++failure) {
        CHECK(app.mqtt_backoff == expected);
        if (failure % 2 == 0) step(app.publication.ack_deadline);
        else {
            ack(ERR_TIMEOUT);
            step(fake::now + 50);
        }
        if (app.state == State::WIFI_LEAVING) {
            // A rejoin replaces the retry delay and leaves the backoff where it was.
            CHECK(failure > 0 && app.mqtt_backoff == expected);
            ++rejoins;
            finish_rejoin();
            CHECK(app.mqtt_backoff == expected);
            connection(MQTT_CONNECT_ACCEPTED);
            continue;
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
    CHECK(app.mqtt_backoff == RETRY_CAP_MS && rejoins == 1);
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

static void failures_that_count_towards_a_rejoin() {
    online();
    step(app.publication.ack_deadline); // Missing acknowledgment.
    CHECK(app.mqtt_failures == 1 && app.state == State::RETRY_WAIT);
    step(app.deadline);
    connection(5); // A refusal neither counts nor clears earlier failures.
    step(fake::now + 50);
    CHECK(app.mqtt_failures == 1 && app.state == State::RETRY_WAIT);
    step(app.deadline);
    connection(MQTT_CONNECT_ACCEPTED);
    CHECK(app.mqtt_failures == 1); // Only a PUBACK clears the count.
    ack();
    CHECK(app.mqtt_failures == 0);

    connection(MQTT_CONNECT_DISCONNECTED); // Lost session.
    step(fake::now + 50);
    CHECK(app.mqtt_failures == 1);
    fake::connect_error = ERR_MEM; // Failed connection start.
    step(app.deadline);
    CHECK(app.mqtt_failures == 2 && app.state == State::WIFI_LEAVING && fake::leaves == 1);

    reset();
    step(0);
    fake::wifi = CYW43_LINK_UP;
    step(50);
    step(app.deadline); // Expired connection attempts.
    step(app.deadline);
    step(app.deadline);
    CHECK(app.mqtt_failures == 2 && app.state == State::WIFI_LEAVING);
}
static void rejoin_ignores_the_stale_link() {
    online();
    ack();
    step(app.next_liveness);
    step(app.publication.ack_deadline);
    step(app.deadline);
    const auto backoff = app.mqtt_backoff;
    step(app.deadline);
    CHECK(app.state == State::WIFI_LEAVING && fake::leaves == 1 && app.mqtt_backoff == backoff);
    const auto started = fake::now;
    const int attempts = fake::mqtt_attempts;
    // The driver never reports the lost association.
    advance(started + WIFI_LEAVE_MS - 50);
    CHECK(app.state == State::WIFI_LEAVING && fake::wifi_attempts == 1 && !fake::forced_link_downs);
    step(started + WIFI_LEAVE_MS);
    CHECK(app.state == State::WIFI_CONNECTING && fake::wifi_attempts == 2 && fake::forced_link_downs == 1);
    advance(fake::now + 1000);
    CHECK(fake::mqtt_attempts == attempts);
    fake::wifi = CYW43_LINK_UP;
    step(fake::now + 50);
    CHECK(fake::mqtt_attempts == attempts + 1 && app.mqtt_backoff == backoff);

    // Still no broker: keep retrying MQTT, and rejoin again only after the interval.
    while (app.state != State::WIFI_LEAVING) {
        CHECK(fake::now < started + REJOIN_INTERVAL_MS + MQTT_ATTEMPT_MS + RETRY_CAP_MS);
        step(fake::now + 50);
    }
    CHECK(fake::now >= started + REJOIN_INTERVAL_MS);
    CHECK(fake::leaves == 2 && fake::mqtt_attempts > attempts + 2);
}
static void unusable_link_recovers_before_offline_threshold() {
    online();
    const auto accepted = fake::now;
    ack();
    // Nothing is delivered any more, but the link stays reported as up.
    while (app.state != State::WIFI_CONNECTING) {
        CHECK(fake::now < accepted + 35000);
        step(fake::now + 50);
    }
    CHECK(fake::sent.size() == 2 && fake::forced_link_downs == 1);
    advance(fake::now + 4900);
    fake::wifi = CYW43_LINK_UP;
    step(fake::now + 50);
    fake::now += 50;
    connection(MQTT_CONNECT_ACCEPTED);
    CHECK(fake::sent.size() == 3 && fake::now - accepted < 35000);
    ack();
    CHECK(app.mqtt_failures == 0);
}
static void led_is_written_only_on_change() {
    online();
    ack();
    for (int i = 0; i < 6; ++i) step(app.next_sample);
    CHECK(fake::led_writes == 0);
    fake::motion = true;
    step(app.next_sample);
    CHECK(fake::led && fake::led_writes == 1);
    ack();
    step(app.next_sample);
    CHECK(fake::led_writes == 1);
    fake::wifi = 0;
    step(fake::now + 50);
    CHECK(!fake::led && fake::led_writes == 2);
}
static void no_response_restart_waits() {
    const uint64_t minutes[] = {5, 10, 20, 40, 60, 60};
    for (uint32_t earlier = 0; earlier < 6; ++earlier) {
        reset();
        watchdog_hw->scratch[NO_RESPONSE_RESTARTS] = earlier;
        const uint64_t due = minutes[earlier] * 60000;
        advance(due - 50);
        CHECK(!app.restart_due);
        step(due);
        CHECK(app.restart_due);
    }
    // An acknowledgment restores the initial wait.
    online();
    watchdog_hw->scratch[RESTARTS] = 7;
    watchdog_hw->scratch[NO_RESPONSE_RESTARTS] = 4;
    ack();
    CHECK(!watchdog_hw->scratch[RESTARTS] && !watchdog_hw->scratch[NO_RESPONSE_RESTARTS]);
    const auto answered = fake::now;
    fake::wifi = 0;
    advance(answered + NO_RESPONSE_RESTART_MS - 50);
    CHECK(!app.restart_due);
    step(answered + NO_RESPONSE_RESTART_MS);
    CHECK(app.restart_due);
}
static void refusals_prevent_restart_but_connections_do_not() {
    for (bool refused : {true, false}) {
        reset();
        fake::wifi = CYW43_LINK_UP;
        while (fake::now < 2 * NO_RESPONSE_RESTART_MS && !app.restart_due) {
            step(fake::now + 50);
            if (app.state == State::WIFI_LEAVING) fake::wifi = CYW43_LINK_DOWN;
            else if (app.state == State::WIFI_CONNECTING) fake::wifi = CYW43_LINK_UP;
            else if (app.state == State::MQTT_CONNECTING && fake::connection && app.deadline)
                connection(refused ? 5 : MQTT_CONNECT_ACCEPTED);
        }
        CHECK(app.restart_due != refused);
        CHECK(refused ? fake::leaves == 0 : fake::now == NO_RESPONSE_RESTART_MS && !fake::sent.empty());
    }
}
enum class End { STOPPED, REBOOTED, HUNG };
static End run_firmware(uint64_t stop_at) {
    app = {};
    captured.clear();
    fake::stop_at = stop_at;
    try { firmware_main(); }
    catch (const fake::StopFirmware&) { return End::STOPPED; }
    catch (const fake::Rebooted&) { return End::REBOOTED; }
    catch (const fake::WatchdogExpired&) { return End::HUNG; }
    throw std::runtime_error("Firmware returned from main");
}
static bool logged(const char* text) { return captured.find(text) != std::string::npos; }
static void startup_configures_radio_and_survives_refusal() {
    for (int error : {0, -1}) {
        reset();
        fake::reset();
        fake::power_error = error;
        CHECK(run_firmware(2000) == End::STOPPED);
        CHECK(fake::power_calls == 1 && fake::power_before_wifi == 1 && fake::wifi_attempts == 1);
        CHECK(logged("Power saving could not be disabled") == (error != 0));
        CHECK(fake::watchdog_timeout == WATCHDOG_TIMEOUT_MS);
        CHECK(logged("Build type: "));
    }
}
static void invalid_address_stops_without_restart() {
    reset();
    fake::reset();
    fake::address_valid = false;
    CHECK(run_firmware(600000) == End::STOPPED);
    CHECK(logged("Invalid broker IP configuration"));
    CHECK(!fake::radio_initializations && !fake::watchdog_timeout && !fake::allocations);
}
static void outage_feeds_watchdog_until_controlled_restart() {
    reset();
    fake::reset();
    CHECK(run_firmware(UINT64_MAX) == End::REBOOTED);
    CHECK(fake::now >= NO_RESPONSE_RESTART_MS && fake::now < NO_RESPONSE_RESTART_MS + 1000);
    CHECK(logged("No broker response for 300 s") && logged("no-broker-response"));
    // The next boot names the cause, skips the console wait, and waits twice as long.
    fake::reset();
    fake::usb_connected = false;
    CHECK(run_firmware(1000) == End::STOPPED);
    CHECK(logged("Start cause: no-broker-response; automatic restarts=1"));
    CHECK(fake::radio_initializations == 1);
    fake::reset();
    fake_watchdog.scratch[CAUSE] = (uint32_t)Cause::NO_RESPONSE;
    CHECK(run_firmware(UINT64_MAX) == End::REBOOTED);
    CHECK(fake::now >= 4 * NO_RESPONSE_RESTART_MS); // Second consecutive restart: 20 minutes.
}
static void only_the_main_program_feeds_the_watchdog() {
    online();
    ack();
    connection(MQTT_CONNECT_DISCONNECTED);
    advance(60000);
    CHECK(fake::watchdog_feeds == 0);
}
static void hang_and_invalid_registers() {
    reset();
    fake::reset();
    CHECK(run_firmware(1000) == End::STOPPED); // Leaves the running marker behind.
    CHECK(logged("Start cause: power-on; automatic restarts=0"));
    bool expired = false;
    try { sleep_ms(WATCHDOG_TIMEOUT_MS); } catch (const fake::WatchdogExpired&) { expired = true; }
    CHECK(expired);
    fake::reset();
    CHECK(run_firmware(1000) == End::STOPPED);
    CHECK(logged("Start cause: firmware-hang; automatic restarts=1"));
    CHECK(fake_watchdog.scratch[NO_RESPONSE_RESTARTS] == 0);
    // A reset over USB leaves the running marker behind, but nothing hung.
    fake::reset();
    fake_watchdog.scratch[4] = 0;
    CHECK(run_firmware(1000) == End::STOPPED);
    CHECK(logged("Start cause: power-on; automatic restarts=0"));
    // A power cycle clears the reset reason; garbage must not be trusted either.
    fake::reset();
    fake::watchdog_reset = false;
    CHECK(run_firmware(1000) == End::STOPPED);
    CHECK(logged("Start cause: power-on; automatic restarts=0"));
    const uint32_t invalid[][4] = {{1, 0, 0, 0}, {RESTART_MAGIC, 99, 0, 0},
                                   {RESTART_MAGIC, 0, 0xffffffff, 0}, {RESTART_MAGIC, 0, 1, 2}};
    for (const auto& values : invalid) {
        fake::reset();
        fake::watchdog_reset = true;
        for (int i = 0; i < 4; ++i) fake_watchdog.scratch[i] = values[i];
        CHECK(run_firmware(1000) == End::STOPPED);
        CHECK(logged("Start cause: power-on; automatic restarts=0"));
    }
}
static void failed_initialization_restarts_with_growing_wait() {
    enum { DRIVER, CHIP, CLIENT };
    for (int failing : {DRIVER, CHIP, CLIENT}) {
        reset();
        const uint64_t waits[] = {1000, 2000, 4000, 8000, 16000, 32000, 60000, 60000};
        for (uint32_t attempt = 0; attempt < 8; ++attempt) {
            fake::reset();
            if (failing == DRIVER) fake::radio_error = -1;
            fake::station_fails = failing == CHIP;
            fake::allocation_fails = failing == CLIENT;
            CHECK(run_firmware(UINT64_MAX) == End::REBOOTED); // Not HUNG: the wait is fed.
            CHECK(fake::now >= waits[attempt] && fake::now < waits[attempt] + 500);
            CHECK(logged(failing == DRIVER ? "Radio initialization failed"
                         : failing == CHIP ? "Radio start failed" : "MQTT allocation failed"));
        }
        fake::reset();
        CHECK(run_firmware(UINT64_MAX) == End::REBOOTED);
        CHECK(logged("Start cause: init-failed; automatic restarts=8"));
        CHECK(fake::now < NO_RESPONSE_RESTART_MS + 1000); // The last-resort wait is unaffected.
    }
}
static void late_monitor_gets_the_cause_once() {
    reset();
    fake::reset();
    fake::watchdog_reset = true;
    fake_watchdog.scratch[MAGIC] = RESTART_MAGIC;
    fake_watchdog.scratch[4] = WATCHDOG_NON_REBOOT_MAGIC;
    fake::usb_connected = false;
    // The monitor attaches while the firmware is running.
    fake::usb_attach_at = 3000;
    CHECK(run_firmware(6000) == End::STOPPED);
    const std::string entry = "Start cause: firmware-hang";
    const auto first = captured.find(entry);
    const auto second = captured.find(entry, first + 1);
    CHECK(first != std::string::npos && second != std::string::npos);
    CHECK(captured.find(entry, second + 1) == std::string::npos);
}
static void diagnostics_are_optional_and_separate() {
    online();
    ack();
    const auto liveness = app.next_liveness;
    step(fake::now + 50);
    if (DIAGNOSTICS_INTERVAL_MS == 0) {
        for (int i = 0; i < 20; ++i) { step(app.next_liveness); ack(); }
        for (const auto& sent : fake::sent) CHECK(sent.topic == "pico-data");
        return;
    }
    CHECK(fake::sent.size() == 2);
    const auto message = fake::sent.back();
    CHECK(message.topic == "pico-diagnostics" && message.qos == 0 && message.retain == 0);
    CHECK(message.payload == std::string("{\"id\":\"") + DEVICE_NAME + "\",\"uptimeSeconds\":0,"
          "\"startCause\":\"power-on\",\"restarts\":0,\"wifiRejoins\":0,\"mqttReconnects\":0,\"rssi\":-61}");
    for (const char* secret : {WIFI_NAME, WIFI_PASSWORDV, MQTT_USERNAMEV, MQTT_PASSWORDV})
        CHECK(message.payload.find(secret) == std::string::npos);
    CHECK(app.next_liveness == liveness && !app.publication.pending);
    const auto next = app.next_diagnostics;
    CHECK(next == fake::now + DIAGNOSTICS_INTERVAL_MS);
    // A rejected message is dropped without touching the heartbeat schedule.
    app.next_liveness = next + 1000;
    fake::publish_error = ERR_MEM;
    fake::rssi_error = -1;
    step(next);
    CHECK(app.next_liveness == next + 1000 && fake::sent.size() == 2);
    CHECK(app.next_diagnostics == next + DIAGNOSTICS_INTERVAL_MS && app.state == State::ONLINE);
    fake::publish_error = ERR_OK;
    step(next + 1000);
    CHECK(fake::sent.back().topic == "pico-data");
    ack();
    // Heartbeats win when both are due, and an unknown signal strength is not invented.
    app.next_liveness = app.next_diagnostics;
    step(app.next_diagnostics);
    CHECK(fake::sent.back().topic == "pico-data");
    ack();
    step(fake::now + 50);
    CHECK(fake::sent.back().payload.find("\"rssi\":null") != std::string::npos);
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
        {"failures that count towards a rejoin", failures_that_count_towards_a_rejoin},
        {"rejoin ignores the stale link", rejoin_ignores_the_stale_link},
        {"unusable link recovers before offline threshold", unusable_link_recovers_before_offline_threshold},
        {"led written only on change", led_is_written_only_on_change},
        {"no-response restart waits", no_response_restart_waits},
        {"refusals prevent restart, connections do not", refusals_prevent_restart_but_connections_do_not},
        {"startup radio setup", startup_configures_radio_and_survives_refusal},
        {"invalid address stops without restart", invalid_address_stops_without_restart},
        {"outage feeds watchdog until restart", outage_feeds_watchdog_until_controlled_restart},
        {"only the main program feeds the watchdog", only_the_main_program_feeds_the_watchdog},
        {"hang and invalid registers", hang_and_invalid_registers},
        {"failed initialization restarts", failed_initialization_restarts_with_growing_wait},
        {"late monitor gets the cause once", late_monitor_gets_the_cause_once},
        {"optional diagnostics", diagnostics_are_optional_and_separate},
    };
    int failures = 0;
    for (const auto& test : tests) {
#ifdef DIAGNOSTICS_TESTS_ONLY // The other scenarios count every publication.
        if (test.second != diagnostics_are_optional_and_separate) continue;
#endif
        try { test.second(); std::cout << "PASS " << test.first << '\n'; }
        catch (const std::exception& error) { ++failures; std::cerr << "FAIL " << test.first << ": " << error.what() << '\n'; }
    }
    return failures ? 1 : 0;
}
