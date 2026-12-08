cmake_minimum_required(VERSION 3.22.1)
project("mirage_jni" LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(CACTUS_PREBUILT_PATH "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}/libcactus.a")

add_library(mirage_jni SHARED mirage_jni.cpp)

target_include_directories(mirage_jni PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/include")

# Ensure 16 KB ELF segment alignment for Android 15+ devices
target_link_options(mirage_jni PRIVATE "-Wl,-z,max-page-size=16384")

find_library(LOG_LIB log)
find_library(JNIGRAPHICS_LIB jnigraphics)
find_library(ANDROID_LIB android)

if(EXISTS "${CACTUS_PREBUILT_PATH}")
    message(STATUS "Linking official Cactus 4.2.2 runtime for ABI ${ANDROID_ABI}: ${CACTUS_PREBUILT_PATH}")
    add_library(cactus_static STATIC IMPORTED)
    set_target_properties(cactus_static PROPERTIES IMPORTED_LOCATION "${CACTUS_PREBUILT_PATH}")
    target_compile_definitions(mirage_jni PRIVATE HAVE_CACTUS_PREBUILT=1)
    target_link_libraries(
        mirage_jni
        cactus_static
        ${JNIGRAPHICS_LIB}
        ${ANDROID_LIB}
        ${LOG_LIB}
        m
    )
else()
    message(WARNING "No prebuilt libcactus.a for ABI ${ANDROID_ABI}; building stub JNI library.")
    target_compile_definitions(mirage_jni PRIVATE HAVE_CACTUS_PREBUILT=0)
    target_link_libraries(
        mirage_jni
        ${JNIGRAPHICS_LIB}
        ${ANDROID_LIB}
        ${LOG_LIB}
    )
endif()
