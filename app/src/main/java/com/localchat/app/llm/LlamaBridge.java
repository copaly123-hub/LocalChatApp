package com.localchat.app.llm;

/**
 * llama.cpp JNI 桥接。所有 native 方法都在 llama_jni.cpp 中实现。
 * 注意：调用 loadModel / complete 请勿放在主线程。
 */
public class LlamaBridge {

    static {
        // 顺序有讲究：先加载 llama.cpp 相关的共享库，再加载 JNI 桥
        try {
            System.loadLibrary("llama");
        } catch (Throwable ignored) {
            // 若你直接用预编译的单 .so，可忽略
        }
        try {
            System.loadLibrary("ggml");
        } catch (Throwable ignored) {
        }
        System.loadLibrary("localchat_llama");
    }

    /** 加载 GGUF 模型，成功返回 true。nGpuLayers 手机端传 0 即可。 */
    public static native boolean nativeLoadModel(String modelPath, int nCtx, int nThreads, int nGpuLayers);

    /** 设置采样参数 */
    public static native void nativeSetParams(float temperature, int topK, float topP, int maxTokens);

    /** 同步补全，返回完整回答文本（阻塞，需在子线程调用） */
    public static native String nativeComplete(String prompt);

    /** 卸载模型，释放内存 */
    public static native void nativeUnload();

    /** 获取 llama.cpp 编译信息 */
    public static native String nativeVersion();

    // ---- 便捷封装 ----
    private static boolean loaded = false;

    public static synchronized boolean load(String path, int nCtx, int threads) {
        loaded = nativeLoadModel(path, nCtx, threads, 0);
        return loaded;
    }

    public static synchronized void unload() {
        nativeUnload();
        loaded = false;
    }

    public static boolean isLoaded() {
        return loaded;
    }
}
