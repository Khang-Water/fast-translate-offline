cmake_minimum_required(VERSION 3.22.1)

project(translation_app_aec LANGUAGES CXX)

set(WEBRTC_APM_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/third_party/webrtc-audio-processing")
set(WEBRTC_APM_INCLUDE "${WEBRTC_APM_ROOT}/include/webrtc-audio-processing-2")
set(WEBRTC_APM_LIB "${WEBRTC_APM_ROOT}/lib/${ANDROID_ABI}/libwebrtc-audio-processing-2.a")

add_library(webrtc_apm STATIC IMPORTED)
set_target_properties(
    webrtc_apm
    PROPERTIES
        IMPORTED_LOCATION "${WEBRTC_APM_LIB}"
        INTERFACE_INCLUDE_DIRECTORIES "${WEBRTC_APM_INCLUDE};${WEBRTC_APM_ROOT}/include"
)

add_library(aec SHARED aec_jni.cpp)

target_compile_features(aec PRIVATE cxx_std_17)
target_compile_definitions(
    aec
    PRIVATE
        WEBRTC_LIBRARY_IMPL
        WEBRTC_POSIX
)
target_compile_options(
    aec
    PRIVATE
        -Wall
        -Wextra
        -Werror
        -fexceptions
        -frtti
        -pthread
)
target_link_options(aec PRIVATE -pthread)

find_library(log_lib log)

target_link_libraries(
    aec
    PRIVATE
        webrtc_apm
        ${log_lib}
)
