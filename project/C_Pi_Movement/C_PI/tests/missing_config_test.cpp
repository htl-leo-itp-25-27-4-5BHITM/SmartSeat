#define main firmware_main
#include "../main.cpp"
#undef main

int main() {
    fake::reset();
    fake::stop_at = 1200;
    try {
        firmware_main();
        return 1;
    } catch (const fake::StopFirmware&) {
        // Missing getenv configuration must not reach radio or broker parsing.
        if (fake::watchdog_timeout || fake::radio_initializations || fake::allocations || fake::wifi_attempts) return 1;
        puts("PASS missing broker configuration stays responsive without dereferencing null");
        return 0;
    }
}
