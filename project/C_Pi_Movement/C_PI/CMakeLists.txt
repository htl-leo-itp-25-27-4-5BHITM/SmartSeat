# Generated Cmake Pico project file

cmake_minimum_required(VERSION 3.13)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_EXPORT_COMPILE_COMMANDS ON)

# Initialise pico_sdk from installed location
# (note this can come from environment, CMake cache etc)

# == DO NOT EDIT THE FOLLOWING LINES for the Raspberry Pi Pico VS Code Extension to work ==
if(WIN32)
    set(USERHOME $ENV{USERPROFILE})
else()
    set(USERHOME $ENV{HOME})
endif()
set(sdkVersion 2.2.0)
set(toolchainVersion 14_2_Rel1)
set(picotoolVersion 2.2.0-a4)
set(picoVscode ${USERHOME}/.pico-sdk/cmake/pico-vscode.cmake)
if (EXISTS ${picoVscode})
    include(${picoVscode})
endif()
# ====================================================================================
set(PICO_BOARD pico2_w CACHE STRING "Board type")

include(pico_sdk_import.cmake)

project(C_PI C CXX ASM)
# MQTT config from an .env file
# file(STRINGS ${CMAKE_HOME_DIRECTORY}/MqttConf.env ENV_FILE)
# foreach(VAR ${ENV_FILE})
#     string(REGEX MATCH "^[^=]*" KEY ${VAR})
#     string(REGEX REPLACE "^[^=]*=" "" VALUE ${VAR})
#     set(ENV{${KEY}} ${VALUE})
# endforeach()


pico_sdk_init()
#MQTT
# if (DEFINED ENV{MQTT_SERVER} AND (NOT MQTT_SERVER))
#     set(MQTT_SERVER $ENV{MQTT_SERVER})
#     message("Using MQTT_SERVER from environment ('${MQTT_SERVER}')")
# endif()
# if (NOT MQTT_SERVER)
#     message("Skipping MQTT example as MQTT_SERVER is not defined")
#     return()
# endif()
# # Define the name of an MQTT broker/server to enable this example
# set(MQTT_SERVER "${MQTT_SERVER}" CACHE INTERNAL "MQTT server for examples")

# if (DEFINED ENV{MQTT_USERNAME} AND (NOT MQTT_USERNAME))
#     set(MQTT_USERNAME $ENV{MQTT_USERNAME})
#     message("Using MQTT_USERNAME from environment ('${MQTT_USERNAME}')")
# endif()
# set(MQTT_USERNAME "${MQTT_USERNAME}" CACHE INTERNAL "MQTT user name for examples")
# if (DEFINED ENV{MQTT_PASSWORD} AND (NOT MQTT_PASSWORD))
#     set(MQTT_PASSWORD $ENV{MQTT_PASSWORD})
#     message("Using MQTT_PASSWORD from environment")
# endif()
# set(MQTT_PASSWORD "${MQTT_PASSWORD}" CACHE INTERNAL "MQTT password for examples")

# Set path to the certificate include file
if (NOT MQTT_CERT_PATH)
    set(MQTT_CERT_PATH ${CMAKE_CURRENT_LIST_DIR}/certs/${MQTT_SERVER})
endif()

# Set the name of the certificate include file
if (NOT MQTT_CERT_INC)
    set(MQTT_CERT_INC mqtt_client.inc)
endif()

#ADD EXEUTABLE
add_executable(C_PI main.cpp )

# A microcontroller has no host process environment. Embed local configuration
# at build time; keep the generated credentials inside the ignored build folder.
set(device_config "${CMAKE_CURRENT_BINARY_DIR}/DeviceCredentials.h")
file(WRITE "${device_config}" "#pragma once\n")
set(SMARTSEAT_DEVICE_ENV_FILE "${CMAKE_CURRENT_LIST_DIR}/.env" CACHE FILEPATH
    "Device configuration file embedded at build time")
set(device_env "${SMARTSEAT_DEVICE_ENV_FILE}")
if(EXISTS "${device_env}")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${device_env}")
    file(STRINGS "${device_env}" device_env_lines)
    foreach(line IN LISTS device_env_lines)
        if(line MATCHES "^[ \t]*([A-Z_][A-Z_0-9]*)[ \t]*=(.*)$")
            set(key "${CMAKE_MATCH_1}")
            string(STRIP "${CMAKE_MATCH_2}" value)
            if(key MATCHES "^(WIFI_NAME|WIFI_PASSWORDV|MQTT_SERVERV|MQTT_USERNAMEV|MQTT_PASSWORDV)$")
                if(value MATCHES "^\"(.*)\"$")
                    set(value "${CMAKE_MATCH_1}")
                elseif(value MATCHES "^'(.*)'$")
                    set(value "${CMAKE_MATCH_1}")
                endif()
                string(REPLACE "\\" "\\\\" value "${value}")
                string(REPLACE "\"" "\\\"" value "${value}")
                file(APPEND "${device_config}" "#define ${key} \"${value}\"\n")
            endif()
        endif()
    endforeach()
endif()
target_include_directories(C_PI PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")

pico_set_program_name(C_PI "C_PI")
pico_set_program_version(C_PI "0.1")

pico_enable_stdio_uart(C_PI 0)
pico_enable_stdio_usb(C_PI 1)

target_link_libraries(C_PI
    pico_stdlib
    hardware_adc
    hardware_watchdog
    pico_cyw43_arch_lwip_threadsafe_background
    pico_lwip_mqtt
    pico_mbedtls
    pico_lwip_mbedtls
)
        
# Add the standard include files to the build
target_include_directories(C_PI PRIVATE
        ${CMAKE_CURRENT_LIST_DIR}
        ${CMAKE_CURRENT_LIST_DIR}/..
)
target_compile_definitions(C_PI PRIVATE
    WIFI_SSID=\"${WIFI_SSID}\"
    WIFI_PASSWORD=\"${WIFI_PASSWORD}\"
    MQTT_SERVER=\"${MQTT_SERVER}\"
)
if (EXISTS "${MQTT_CERT_PATH}/${MQTT_CERT_INC}")
    target_compile_definitions(C_PI PRIVATE
        MQTT_CERT_INC=\"${MQTT_CERT_INC}\" # contains the tls certificates for MQTT_SERVER needed by the client
        ALTCP_MBEDTLS_AUTHMODE=MBEDTLS_SSL_VERIFY_REQUIRED
        )
    target_include_directories(C_PI PRIVATE
        ${MQTT_CERT_PATH}
        )
endif()
if (MQTT_USERNAME AND MQTT_PASSWORD)
    target_compile_definitions(C_PI PRIVATE
        MQTT_USERNAME=\"${MQTT_USERNAME}\"
        MQTT_PASSWORD=\"${MQTT_PASSWORD}\"
    )
endif()


pico_add_extra_outputs(C_PI)


