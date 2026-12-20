cmake_minimum_required(VERSION 3.22.1)
project("vedinsta_native")

add_library(
    vedinsta_native
    SHARED
    native_bridge.cpp
    html_scanner.cpp
)

find_library(
    log-lib
    log
)

target_link_libraries(
    vedinsta_native
    ${log-lib}
)
