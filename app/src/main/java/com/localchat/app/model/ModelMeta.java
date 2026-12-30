package com.localchat.app.model;

import java.io.Serializable;

/**
 * 描述一个已导入的模型。对应 zip 解压后的 manifest.json。
 */
public class ModelMeta implements Serializable {

    /** 模型显示名 */
    public String name = "未命名模型";

    /** GGUF 文件名（相对模型目录） */
    public String ggufFile = "";

    /** 聊天模板：chatml / llama2 / alpaca / none */
    public String chatTemplate = "chatml";

    /** 系统提示词 */
    public String systemPrompt = "你是一个有用、诚实的AI助手。";

    /** 上下文长度 */
    public int contextSize = 2048;

    /** 采样温度 */
    public float temperature = 0.8f;

    public int topK = 40;
    public float topP = 0.9f;
    public int maxTokens = 512;

    /** 该模型在本地的绝对目录（导入时填充，不写入 manifest） */
    public transient String dirPath = "";

    /** 模型文件字节数 */
    public transient long sizeBytes = 0;

    /** 模型来源 Uri（预留） */
    public transient String sourceUri = "";

    /** GGUF 完整路径 */
    public String ggufPath() {
        if (ggufFile == null || ggufFile.isEmpty()) return "";
        if (ggufFile.startsWith("/")) return ggufFile;
        return dirPath + "/" + ggufFile;
    }
}
