cmake_minimum_required(VERSION 3.22.1)
project("vedinsta_native")

add_library(
    vedinsta_native
    SHARED
    native_bridge.cpp
    html_scanner.cpp
    media_probe.cpp
    bitmap_ops.cpp
    native_hash.cpp
)

find_library(
    log-lib
    log
)

find_library(
    mediandk-lib
    mediandk
)

find_library(
    jnigraphics-lib
    jnigraphics
)

target_link_libraries(
    vedinsta_native
    ${log-lib}
    ${mediandk-lib}
    ${jnigraphics-lib}
)
