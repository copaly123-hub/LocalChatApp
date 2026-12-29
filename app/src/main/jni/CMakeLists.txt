cmake_minimum_required(VERSION 3.22)
project(localchat_llama_jni LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_C_STANDARD 11)

# ========= llama.cpp 源码 =========
# 方式一（推荐）：把 llama.cpp 源码放到 app/src/main/jni/llama.cpp/
#   可在该目录执行: git clone https://github.com/ggerganov/llama.cpp.git llama.cpp
# 方式二：若你只想用自己的预编译 .so，可跳过本 CMake，把 .so 放进 jniLibs/
set(LLAMA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp)

if (EXISTS ${LLAMA_DIR}/CMakeLists.txt)
    # 关闭 llama.cpp 自带的示例、测试、服务端，只编核心库
    set(LLAMA_BUILD_EXAMPLES   OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TESTS      OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER     OFF CACHE BOOL "" FORCE)
    set(LLAMA_CURL             OFF CACHE BOOL "" FORCE)
    # Android 上先用纯 CPU，GPU/ Vulkan 可后续再开
    set(GGML_VULKAN            OFF CACHE BOOL "" FORCE)
    set(GGML_METAL             OFF CACHE BOOL "" FORCE)
    set(GGML_BLAS              OFF CACHE BOOL "" FORCE)
    add_subdirectory(${LLAMA_DIR} llama_build)
    set(LLAMA_INCLUDE ${LLAMA_DIR}/include ${LLAMA_DIR}/ggml/include ${LLAMA_DIR})
else()
    message(WARNING "未找到 llama.cpp 源码，仅编译 JNI 桩。请 git clone llama.cpp 到 jni/llama.cpp")
endif()

# ========= JNI 桥接库 =========
add_library(localchat_llama SHARED llama_jni.cpp)

target_include_directories(localchat_llama PRIVATE
        ${LLAMA_INCLUDE}
        ${CMAKE_CURRENT_SOURCE_DIR})

if (EXISTS ${LLAMA_DIR}/CMakeLists.txt)
    target_link_libraries(localchat_llama PRIVATE llama ggml android log)
else()
    target_link_libraries(localchat_llama PRIVATE android log)
endif()

# 打开 NEON / 优化（ARM 手机收益明显）
if (ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_options(localchat_llama PRIVATE -march=armv8-a+fp16+simd)
endif()
