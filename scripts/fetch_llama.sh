#!/usr/bin/env bash
# 把 llama.cpp 源码拉到 jni/llama.cpp，供 CMake 编译。
# 用法：cd LocalChatApp && bash scripts/fetch_llama.sh
set -e
DEST="app/src/main/jni/llama.cpp"
if [ -d "$DEST" ] && [ -f "$DEST/CMakeLists.txt" ]; then
  echo "llama.cpp 已存在，跳过。如需更新请手动删除 $DEST"
  exit 0
fi
echo "正在克隆 llama.cpp（较大，请耐心）..."
git clone --depth 1 https://github.com/ggerganov/llama.cpp.git "$DEST"
echo "完成。现在可用 Android Studio 打开工程编译。"
