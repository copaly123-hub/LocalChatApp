// llama_jni.cpp —— Java <-> llama.cpp 桥接
// 说明：这里按 llama.cpp 常用 API 编写。不同版本的 llama.cpp 头文件可能略有差异，
//       若编译报错，多半是 llama.h 版本不匹配，按报错调整函数名即可（详见 README）。

#include <jni.h>
#include <string>
#include <vector>
#include <mutex>
#include <cstring>
#include <android/log.h>

// llama.cpp 主头文件（由 CMake 从 third_party/llama.cpp 引入）
#include "llama.h"

#define LOG_TAG "LocalChatJNI"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static llama_model *g_model = nullptr;
static llama_context *g_ctx = nullptr;
static std::mutex g_mutex;

// 生成用的采样参数（可在 Java 侧通过 setParams 调整）
static float g_temperature = 0.8f;
static int   g_top_k       = 40;
static float g_top_p       = 0.9f;
static int   g_max_tokens  = 512;

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_localchat_app_llm_LlamaBridge_nativeLoadModel(
        JNIEnv *env, jobject /*thiz*/,
        jstring jModelPath, jint nCtx, jint nThreads, jint nGpuLayers) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_model != nullptr) {
        LOGD("模型已加载，先释放旧实例");
        llama_free(g_ctx);
        llama_free_model(g_model);
        g_model = nullptr;
        g_ctx = nullptr;
    }

    const char *path = env->GetStringUTFChars(jModelPath, nullptr);
    LOGD("开始加载模型: %s (nCtx=%d, threads=%d)", path, nCtx, nThreads);

    llama_backend_init();
    llama_numa_init(GGML_NUMA_STRATEGY_DISABLED);

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = nGpuLayers;   // 手机端通常传 0（纯 CPU）
    mparams.use_mmap     = true;
    mparams.use_mlock    = false;

    g_model = llama_load_model_from_file(path, mparams);
    env->ReleaseStringUTFChars(jModelPath, path);

    if (g_model == nullptr) {
        LOGE("模型加载失败");
        return JNI_FALSE;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx      = (uint32_t) nCtx;
    cparams.n_threads  = nThreads;
    cparams.n_threads_batch = nThreads;

    g_ctx = llama_new_context_with_model(g_model, cparams);
    if (g_ctx == nullptr) {
        LOGE("上下文创建失败");
        llama_free_model(g_model);
        g_model = nullptr;
        return JNI_FALSE;
    }

    LOGD("模型加载成功");
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_localchat_app_llm_LlamaBridge_nativeSetParams(
        JNIEnv * /*env*/, jobject /*thiz*/,
        jfloat temperature, jint topK, jfloat topP, jint maxTokens) {
    g_temperature = temperature;
    g_top_k       = topK;
    g_top_p       = topP;
    g_max_tokens  = maxTokens;
}

// 一次性补全：输入完整 prompt，返回完整回答
JNIEXPORT jstring JNICALL
Java_com_localchat_app_llm_LlamaBridge_nativeComplete(
        JNIEnv *env, jobject /*thiz*/, jstring jPrompt) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_model == nullptr || g_ctx == nullptr) {
        return env->NewStringUTF("[错误] 模型未加载");
    }

    const char *prompt = env->GetStringUTFChars(jPrompt, nullptr);
    LOGD("补全输入: %.80s...", prompt);

    // ---- tokenize ----
    std::vector<llama_token> tokens;
    tokens.resize(4096);
    int nTok = llama_tokenize(g_model, prompt, (int) strlen(prompt),
                              tokens.data(), (int) tokens.size(), true, true);
    if (nTok < 0) {
        tokens.resize(-nTok);
        nTok = llama_tokenize(g_model, prompt, (int) strlen(prompt),
                              tokens.data(), (int) tokens.size(), true, true);
    }
    tokens.resize(nTok);
    env->ReleaseStringUTFChars(jPrompt, prompt);

    // ---- 先喂入 prompt ----
    llama_batch batch = llama_batch_init(512, 0, 1);
    for (size_t i = 0; i < tokens.size(); i++) {
        llama_batch_add(batch, tokens[i], (int) i, {0}, i + 1 == tokens.size());
    }
    if (llama_decode(g_ctx, batch) != 0) {
        llama_batch_free(batch);
        return env->NewStringUTF("[错误] decode 失败");
    }
    llama_batch_free(batch);

    // ---- 采样循环 ----
    std::string out;
    int nCur = (int) tokens.size();

    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(g_top_k));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(g_top_p, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(g_temperature));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(1234));

    for (int i = 0; i < g_max_tokens; i++) {
        llama_token id = llama_sampler_sample(smpl, g_ctx, -1);
        llama_sampler_accept(smpl, id);

        if (llama_token_is_eog(g_model, id)) break;

        char buf[256];
        int n = llama_token_to_piece(g_model, id, buf, sizeof(buf), 0, true);
        if (n > 0) out.append(buf, n);

        llama_batch b2 = llama_batch_init(1, 0, 1);
        llama_batch_add(b2, id, nCur, {0}, true);
        int ret = llama_decode(g_ctx, b2);
        llama_batch_free(b2);
        if (ret != 0) break;
        nCur++;
    }

    llama_sampler_free(smpl);
    LOGD("补全完成，输出 %d 字符", (int) out.size());
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT void JNICALL
Java_com_localchat_app_llm_LlamaBridge_nativeUnload(JNIEnv * /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_ctx)   { llama_free(g_ctx);      g_ctx = nullptr; }
    if (g_model) { llama_free_model(g_model); g_model = nullptr; }
    llama_backend_free();
    LOGD("模型已卸载");
}

JNIEXPORT jstring JNICALL
Java_com_localchat_app_llm_LlamaBridge_nativeVersion(JNIEnv *env, jobject /*thiz*/) {
    return env->NewStringUTF(llama_print_system_info());
}

} // extern "C"
