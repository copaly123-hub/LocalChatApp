package com.localchat.app.util;

import android.content.Context;
import android.net.Uri;

import com.google.gson.Gson;
import com.localchat.app.model.ModelMeta;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class ModelImporter {
    private static final String MODELS_DIR = "models";
    private static final int BUF = 64 * 1024;

    public interface Callback {
        void onProgress(String stage, int percent);
        void onSuccess(ModelMeta meta);
        void onError(String msg);
    }

    public static void importFromUri(Context ctx, Uri uri, Callback cb) {
        String name = queryName(ctx, uri);
        boolean isZip = name != null && name.toLowerCase().endsWith(".zip");
        File outDir = new File(ctx.getFilesDir(), MODELS_DIR);
        if (!outDir.exists() && !outDir.mkdirs()) { cb.onError("无法创建模型目录"); return; }
        String id = "m_" + System.currentTimeMillis();
        File target = new File(outDir, id);
        if (!target.mkdirs()) { cb.onError("无法创建模型子目录"); return; }
        if (isZip) importZip(ctx, uri, target, cb);
        else importGguf(ctx, uri, target, name, cb);
    }

    private static void importGguf(Context ctx, Uri uri, File target, String displayName, Callback cb) {
        String ggufName = (displayName == null || !displayName.toLowerCase().endsWith(".gguf"))
                ? "model.gguf" : displayName;
        File dst = new File(target, ggufName);
        long total = sizeOf(ctx, uri), done = 0;
        byte[] b = new byte[BUF];
        int n;
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(dst)) {
            if (in == null) { cb.onError("无法打开所选文件"); return; }
            while ((n = in.read(b)) > 0) { fos.write(b, 0, n); done += n;
                if (total > 0) cb.onProgress("复制模型", Math.min((int)(done * 90 / total), 90)); }
        } catch (Exception e) { deleteRecursive(target); cb.onError("复制失败：" + e.getMessage()); return; }
        ModelMeta meta = new ModelMeta();
        if (displayName != null) { String nm = displayName; int d = nm.lastIndexOf('.');
            if (d > 0) nm = nm.substring(0, d); meta.name = nm; }
        meta.dirPath = target.getAbsolutePath();
        meta.ggufFile = ggufName;
        meta.sizeBytes = dst.length();
        writeMeta(target, meta);
        cb.onProgress("完成", 100);
        cb.onSuccess(meta);
    }

    private static void importZip(Context ctx, Uri uri, File target, Callback cb) {
        File tmp = new File(target, ".tmp.zip");
        long total = sizeOf(ctx, uri), done = 0;
        byte[] b = new byte[BUF];
        int n;
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(tmp)) {
            if (in == null) { cb.onError("无法打开所选文件"); return; }
            while ((n = in.read(b)) > 0) { fos.write(b, 0, n); done += n;
                if (total > 0) cb.onProgress("读取压缩包", (int)(done * 30 / total)); }
        } catch (Exception e) { deleteRecursive(target); cb.onError("读取压缩包失败：" + e.getMessage()); return; }

        String ggufName = null;
        byte[] buf = new byte[BUF];
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(tmp))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                String en = sanitize(e.getName());
                if (en.isEmpty()) { zis.closeEntry(); continue; }
                File f = new File(target, en);
                if (e.isDirectory()) { f.mkdirs(); zis.closeEntry(); continue; }
                if (f.getParentFile() != null) f.getParentFile().mkdirs();
                try (FileOutputStream fos = new FileOutputStream(f)) { int m;
                    while ((m = zis.read(buf)) > 0) fos.write(buf, 0, m); }
                if (en.toLowerCase().endsWith(".gguf")) ggufName = en;
                if (total > 0) cb.onProgress("解压 " + en, Math.min(30 + (int)(done * 60 / total), 95));
                zis.closeEntry();
            }
            if (ggufName == null) { deleteRecursive(target); cb.onError("zip 中未找到 .gguf 模型文件"); return; }
        } catch (Exception e) { deleteRecursive(target); cb.onError("解压失败：" + e.getMessage()); return; }
        finally { tmp.delete(); }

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
                }
            } catch (Exception ignored) { }
        }
        meta.sizeBytes = new File(target, ggufName).length();
        writeMeta(target, meta);
        cb.onProgress("完成", 100);
        cb.onSuccess(meta);
    }

    private static void writeMeta(File target, ModelMeta meta) {
        try (FileOutputStream fos = new FileOutputStream(new File(target, ".meta.json"))) {
            fos.write(new Gson().toJson(meta).getBytes());
        } catch (Exception ignored) { }
    }

    private static String queryName(Context ctx, Uri uri) {
        try (android.database.Cursor c = ctx.getContentResolver().query(
                uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        return uri.getLastPathSegment();
    }

    private static long sizeOf(Context ctx, Uri uri) {
        try (android.database.Cursor c = ctx.getContentResolver().query(
                uri, new String[]{android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getLong(0);
        } catch (Exception ignored) { }
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in != null) return (long) in.available();
        } catch (Exception ignored) { }
        return -1;
    }

    private static String sanitize(String name) {
        String n = name.replace("\\", "/");
        while (n.startsWith("../")) n = n.substring(3);
        n = n.replace("../", "");
        if (n.startsWith("/")) n = n.substring(1);
        return n;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[BUF];
        int n;
        while ((n = in.read(b)) > 0) bos.write(b, 0, n);
        return bos.toByteArray();
    }

    public static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] cs = f.listFiles();
            if (cs != null) for (File c : cs) deleteRecursive(c); }
        f.delete();
    }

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
                if (m != null) { m.dirPath = d.getAbsolutePath();
                    if (new File(m.ggufPath()).exists()) list.add(m); }
            } catch (Exception ignored) { }
        }
        return list;
    }
}
