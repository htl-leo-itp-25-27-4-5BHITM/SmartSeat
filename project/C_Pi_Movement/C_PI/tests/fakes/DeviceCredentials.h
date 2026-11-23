#pragma once
#define WIFI_NAME "test-network"
#define WIFI_PASSWORDV "test-wifi-secret"
#ifdef TEST_MISSING_CONFIG
#define MQTT_SERVERV static_cast<const char*>(nullptr)
#else
#define MQTT_SERVERV "192.0.2.1"
#endif
#define MQTT_USERNAMEV "test-user"
#define MQTT_PASSWORDV "test-broker-secret"
