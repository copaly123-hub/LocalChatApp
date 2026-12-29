package com.localchat.app.util;

import android.content.Context;
import android.net.Uri;

import com.google.gson.Gson;
import com.localchat.app.model.ModelMeta;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 把用户选择的模型 zip 包导入到 App 私有目录。
 *
 * zip 约定结构（详见 README.md）：
 *   model.zip
 *   ├── manifest.json     # 可选，缺失时用默认值
 *   ├── model.gguf        # 必需，一个 .gguf 文件（名字随意）
 *   └── ...               # 其他可选资源
 *
 * 实现要点：先把整个 zip 读入内存再解析，避免 content:// Uri 流无法二次打开的问题。
 * 若模型包很大（>几百 MB），可改为先复制到缓存文件再流式解压。
 */
public class ModelImporter {

    private static final String MODELS_DIR = "models";
    private static final int BUF = 8 * 1024;

    public interface Callback {
        void onProgress(String stage, int percent);

        void onSuccess(ModelMeta meta);

        void onError(String msg);
    }

    /** 从 content:// Uri 导入 */
    public static void importFromUri(Context ctx, Uri uri, Callback cb) {
        byte[] zipBytes;
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                cb.onError("无法打开所选文件");
                return;
            }
            zipBytes = readAll(in);
        } catch (Exception e) {
            cb.onError("读取文件失败：" + e.getMessage());
            return;
        }

        File outDir = new File(ctx.getFilesDir(), MODELS_DIR);
        if (!outDir.exists() && !outDir.mkdirs()) {
            cb.onError("无法创建模型目录");
            return;
        }
        String id = "m_" + System.currentTimeMillis();
        File target = new File(outDir, id);
        if (!target.mkdirs()) {
            cb.onError("无法创建模型子目录");
            return;
        }

        try {
            unzip(zipBytes, target, cb);
        } catch (Exception e) {
            deleteRecursive(target);
            cb.onError("解压失败：" + e.getMessage());
        }
    }

    private static void unzip(byte[] zipBytes, File target, Callback cb) throws IOException {
        String ggufName = null;
        byte[] buf = new byte[BUF];

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                String name = sanitize(e.getName());
                if (name.isEmpty()) {
                    zis.closeEntry();
                    continue;
                }
                File f = new File(target, name);
                if (e.isDirectory()) {
                    f.mkdirs();
                    zis.closeEntry();
                    continue;
                }
                f.getParentFile().mkdirs();
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    int n;
                    while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                }
                if (name.toLowerCase().endsWith(".gguf")) ggufName = name;
                zis.closeEntry();
            }
        }

        if (ggufName == null) {
            deleteRecursive(target);
            cb.onError("zip 中未找到 .gguf 模型文件");
            return;
        }

        ModelMeta meta = new ModelMeta();
        meta.dirPath = target.getAbsolutePath();
        meta.ggufFile = ggufName;

        File mf = new File(target, "manifest.json");
        if (mf.exists()) {
            try (FileInputStream fis = new FileInputStream(mf)) {
                ModelMeta p = new Gson().fromJson(new String(readAll(fis)), ModelMeta.class);
                if (p != null) {
                    if (p.name != null) meta.name = p.name;
                    if (p.chatTemplate != null) meta.chatTemplate = p.chatTemplate;
                    if (p.systemPrompt != null) meta.systemPrompt = p.systemPrompt;
                    if (p.contextSize > 0) meta.contextSize = p.contextSize;
                    if (p.temperature > 0) meta.temperature = p.temperature;
                    if (p.topK > 0) meta.topK = p.topK;
                    if (p.topP > 0) meta.topP = p.topP;
                    if (p.maxTokens > 0) meta.maxTokens = p.maxTokens;
                    if (p.ggufFile != null && !p.ggufFile.isEmpty()
                            && new File(target, p.ggufFile).exists()) {
                        meta.ggufFile = p.ggufFile;
                    }
                }
            } catch (Exception ignored) {
                // manifest 解析失败不阻断导入
            }
        }

        try (FileOutputStream fos = new FileOutputStream(new File(target, ".meta.json"))) {
            fos.write(new Gson().toJson(meta).getBytes());
        } catch (Exception ignored) {
        }

        cb.onProgress("完成", 100);
        cb.onSuccess(meta);
    }

    /** 防止 zip slip */
    private static String sanitize(String name) {
        String n = name.replace("\\", "/");
        while (n.startsWith("../")) n = n.substring(3);
        n = n.replace("../", "");
        if (n.startsWith("/")) n = n.substring(1);
        return n;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] b = new byte[BUF];
        int n;
        while ((n = in.read(b)) > 0) bos.write(b, 0, n);
        return bos.toByteArray();
    }

    public static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] cs = f.listFiles();
            if (cs != null) for (File c : cs) deleteRecursive(c);
        }
        f.delete();
    }

    /** 列出已导入的模型 */
    public static List<ModelMeta> listModels(Context ctx) {
        List<ModelMeta> list = new java.util.ArrayList<>();
        File root = new File(ctx.getFilesDir(), MODELS_DIR);
        if (!root.exists()) return list;
        File[] dirs = root.listFiles(File::isDirectory);
        if (dirs == null) return list;
        Gson gson = new Gson();
        for (File d : dirs) {
            File mf = new File(d, ".meta.json");
            if (!mf.exists()) continue;
            try (FileInputStream fis = new FileInputStream(mf)) {
                ModelMeta m = gson.fromJson(new String(readAll(fis)), ModelMeta.class);
                if (m != null) {
                    m.dirPath = d.getAbsolutePath();
                    if (new File(m.ggufPath()).exists()) list.add(m);
                }
            } catch (Exception ignored) {
            }
        }
        return list;
    }
}
