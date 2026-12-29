package com.localchat.app.llm;

import android.os.Handler;
import android.os.Looper;

import com.localchat.app.model.ChatMessage;
import com.localchat.app.model.ModelMeta;
import com.localchat.app.util.PromptBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 聊天引擎：管理模型加载与推理，回调切回主线程。
 * 注意：当前 JNI 的 complete 为同步阻塞，这里用单线程执行器保证串行。
 */
public class ChatEngine {

    public interface LoadCallback {
        void onLoaded(boolean ok, String info);
    }

    public interface ReplyCallback {
        void onToken(String piece);   // 预留：流式输出（当前实现为整体返回）

        void onDone(String full);

        void onError(String msg);
    }

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private ModelMeta meta;
    private final List<ChatMessage> history = new ArrayList<>();
    private volatile boolean busy = false;

    public synchronized void load(ModelMeta m, LoadCallback cb) {
        this.meta = m;
        exec.execute(() -> {
            try {
                int threads = Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
                boolean ok = LlamaBridge.load(m.ggufPath(), m.contextSize, threads);
                if (ok) {
                    LlamaBridge.nativeSetParams(m.temperature, m.topK, m.topP, m.maxTokens);
                }
                String info = ok ? LlamaBridge.nativeVersion() : "加载失败";
                main.post(() -> cb.onLoaded(ok, info));
            } catch (Throwable t) {
                main.post(() -> cb.onLoaded(false, t.getMessage()));
            }
        });
    }

    public synchronized void unload() {
        LlamaBridge.unload();
        history.clear();
    }

    public boolean isBusy() {
        return busy;
    }

    public List<ChatMessage> getHistory() {
        return history;
    }

    public void setSystemPrompt(String s) {
        if (meta != null) meta.systemPrompt = s;
    }

    /** 发送一条用户消息并获取回复 */
    public void send(String userText, ReplyCallback cb) {
        if (meta == null) {
            main.post(() -> cb.onError("未选择模型"));
            return;
        }
        if (busy) {
            main.post(() -> cb.onError("正在生成中…"));
            return;
        }
        busy = true;
        history.add(new ChatMessage(ChatMessage.ROLE_USER, userText));

        // 构造带历史的完整 prompt
        List<ChatMessage> snap = new ArrayList<>(history);
        String prompt = PromptBuilder.build(meta.chatTemplate, meta.systemPrompt, snap);

        exec.execute(() -> {
            try {
                String out = LlamaBridge.nativeComplete(prompt);
                if (out == null) out = "";
                // 清理模板残留
                out = clean(out);
                ChatMessage assistant = new ChatMessage(ChatMessage.ROLE_ASSISTANT, out);
                history.add(assistant);
                main.post(() -> {
                    cb.onToken(out);
                    cb.onDone(out);
                });
            } catch (Throwable t) {
                main.post(() -> cb.onError("推理异常：" + t.getMessage()));
            } finally {
                busy = false;
            }
        });
    }

    /** 去掉常见的模板尾巴 */
    private static String clean(String s) {
        if (s == null) return "";
        String r = s;
        for (String tag : new String[]{"<|im_end|>", "<|im_start|>", "</s>", "[INST]", "[/INST]"}) {
            r = r.replace(tag, "");
        }
        return r.trim();
    }

    public void clearHistory() {
        history.clear();
    }

    public ModelMeta getMeta() {
        return meta;
    }
}
