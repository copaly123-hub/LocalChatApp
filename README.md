# LocalChat —— 导入 zip 即可本地聊天的 Android App

一个纯本地运行的手机聊天 App：**把打包好的模型 zip 导入 App，就能离线和本地大模型对话**，
全程不联网、不上云。底层用 [llama.cpp](https://github.com/ggerganov/llama.cpp) 跑 GGUF 量化模型。

---

## ✨ 特性

- 📦 **导入即用**：选一个 `.zip`（内含 GGUF 模型 + 可选 manifest），解压即完成部署
- 🔒 **完全离线**：模型与推理都在本机，隐私不出设备
- 🤖 **多模型管理**：可导入多个模型，顶栏一键切换 / 删除
- 💬 **多轮对话**：自动按 chat template（ChatML / Llama2 / Alpaca）拼接上下文
- 📱 **纯 CPU 推理**：ARM NEON 优化，适配中低端机（也可后续开 GPU/Vulkan）

---

## 📁 工程结构

```
LocalChatApp/
├── app/
│   ├── build.gradle                 # 模块配置（NDK/CMake/依赖）
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/localchat/app/
│       │   ├── ui/MainActivity.java         # 主界面 + 聊天列表适配器
│       │   ├── llm/
│       │   │   ├── LlamaBridge.java         # JNI 接口封装
│       │   │   └── ChatEngine.java          # 推理调度（后台线程）
│       │   ├── model/
│       │   │   ├── ModelMeta.java           # 模型元信息
│       │   │   └── ChatMessage.java
│       │   └── util/
│       │       ├── ModelImporter.java       # zip 导入/解压/校验
│       │       └── PromptBuilder.java      # chat template 渲染
│       ├── jni/
│       │   ├── llama_jni.cpp                # C++ JNI 桥接 llama.cpp
│       │   ├── CMakeLists.txt               # 编译 llama.cpp + JNI
│       │   └── llama.cpp/                   # ← 需自行 clone（见下）
│       └── res/                             # 布局/图标/气泡
├── models_example/                  # 模型 zip 打包示例
│   ├── manifest.json
│   └── README.txt
├── scripts/fetch_llama.sh           # 一键拉取 llama.cpp
├── build.gradle  settings.gradle  gradle.properties
└── README.md
```

---

## 🛠 编译步骤（Android Studio）

### 1. 拉取 llama.cpp 源码（必须）
CMake 需要 llama.cpp 源码来编译推理核心：

```bash
cd LocalChatApp
bash scripts/fetch_llama.sh
# 或手动：git clone --depth 1 https://github.com/ggerganov/llama.cpp.git app/src/main/jni/llama.cpp
```

> 如果你不想把 llama.cpp 编进 APK，也可以自己预编译 `libllama.so / libggml.so`，
> 丢进 `app/src/main/jniLibs/<abi>/`，然后改 `CMakeLists.txt` 为只编 JNI 桩、链接现成 .so。

### 2. 打开工程
用 **Android Studio（Hedgehog 及以上）** 打开 `LocalChatApp` 目录，等待 Gradle 同步。

### 3. 编译运行
- 连接 Android 手机（建议 **arm64-v8a**，Android 7.0+），开启 USB 调试
- 菜单 **Run ▶** 直接装到手机，或 **Build → Build Bundle(s)/APK** 打 APK

> 首次编译 llama.cpp 会比较久（几分钟），属正常。

### 4. NDK 版本
工程用 CMake 3.22.1 + 默认 NDK。若报 NDK 相关错误，在 SDK Manager 装一份 **NDK 25+** 即可。

---

## 📦 模型 zip 约定格式

zip 根目录放一个 GGUF 文件，可选加一个 `manifest.json`：

```
model.zip
├── manifest.json   # 可选
└── model.gguf      # 必需（名字随意，能被识别到 .gguf 即可）
```

`manifest.json` 示例（字段都可省略，省略则用默认值）：

```json
{
  "name": "Qwen2.5-1.5B-Q4",
  "ggufFile": "model.gguf",
  "chatTemplate": "chatml",
  "systemPrompt": "你是一个有用、诚实的AI助手。",
  "contextSize": 2048,
  "temperature": 0.8,
  "topK": 40,
  "topP": 0.9,
  "maxTokens": 512
}
```

**chatTemplate 可选值**：`chatml`（Qwen/很多新模型）、`llama2`、`alpaca`、`none`。
详见 `models_example/`。

---

## 🚀 使用流程

1. 手机上装好 App
2. 准备一个模型 zip（见上）
3. 两种方式导入：
   - App 内点右上角 **＋**，从文件管理器选 zip
   - 或在文件管理器里点 zip，选择“用本地聊天打开”
4. 导入后自动加载，顶栏显示模型名 + “就绪”
5. 底部输入框打字发送，即可本地对话
6. 点顶栏 **⇄** 切换 / 删除已导入的多个模型

---

## ⚠️ 手机端选型建议

| 项目 | 建议 |
|---|---|
| 量化 | **Q4_K_M**（体积/速度/质量平衡），内存紧张用 Q3/Q2 |
| 参数量 | 手机流畅：1B~3B；旗舰机可试 7B-Q4（较慢、吃内存） |
| 上下文 | 1024~2048 够聊天；设太大 OOM |
| 架构 | 优先 arm64-v8a，包体只需留这一个 |

推荐起步模型：Qwen2.5-1.5B-Instruct-Q4、Phi-3-mini-Q4、Gemma-2B-Q4 等。

---

## 🧩 已知限制 & 可扩展点

- 当前 `nativeComplete` 为**同步整体返回**，UI 上一次性显示；可改 JNI 加 **流式 callback**（逐 token 回调）实现打字机效果
- 纯 CPU 推理；想要更快可在 `CMakeLists.txt` 打开 **Vulkan/CLBlast** GPU 后端
- 未做对话持久化（重启清空）；可加 Room/文件保存历史
- `llama_jni.cpp` 按 llama.cpp 常用 API 编写，不同版本头文件可能有出入，编译报错按报错微调函数名即可

---

## 📄 许可
本工程示例代码可自由使用；llama.cpp 遵循其自身 MIT 许可；所用模型遵循各自模型许可。
