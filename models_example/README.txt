模型 zip 打包说明
==================

1. 准备一个 GGUF 格式的量化模型（推荐 Q4_K_M，手机够用又快）
   例如：qwen2.5-1.5b-instruct-q4_k_m.gguf

2. 把 GGUF 文件重命名为 model.gguf（或保持原名，在 manifest.json 里写对）

3. 准备 manifest.json（本目录已给示例），按需修改字段：
   - name:          模型显示名
   - ggufFile:      GGUF 文件名
   - chatTemplate:  chatml / llama2 / alpaca / none
   - systemPrompt:  系统提示词
   - contextSize:   上下文（手机建议 1024~4096，太大吃内存）
   - temperature/topK/topP/maxTokens: 采样参数

4. 选中 GGUF + manifest.json，压缩成一个 zip（不要套外层文件夹）：
     model.zip
     ├── manifest.json
     └── model.gguf

5. 把 model.zip 传到手机，用本 App 打开（或 App 内点 + 选择）即可导入聊天。

提示：manifest.json 可以省略，App 会自动识别 zip 里的 .gguf 并用默认参数。
