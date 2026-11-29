package com.fuck.fanqie.ai;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** 章节摘要按 书+章+正文哈希+模型 缓存到宿主私有目录，正文或模型变化即失效。 */
public final class SummaryCache {
    private static final int VERSION = 1;
    private final File root;

    public SummaryCache(Context context) {
        root = new File(context.getFilesDir(), "fq_ai_cache");
    }

    public String get(String bookId, String chapterId, String text, String model) {
        File file = file(bookId, chapterId, text, model);
        if (!file.isFile()) return null;
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int offset = 0;
            while (offset < data.length) {
                int read = in.read(data, offset, data.length - offset);
                if (read < 0) break;
                offset += read;
            }
            String value = new String(data, 0, offset, StandardCharsets.UTF_8);
            return value.isEmpty() ? null : value;
        } catch (IOException error) {
            return null;
        }
    }

    public void put(String bookId, String chapterId, String text, String model, String summary) throws IOException {
        File file = file(bookId, chapterId, text, model);
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建摘要缓存目录");
        File temp = new File(file.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(summary.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!temp.renameTo(file)) {
            temp.delete();
            throw new IOException("摘要缓存写入失败");
        }
    }

    public int clear(String bookId) {
        File dir = new File(root, safe(bookId));
        File[] files = dir.listFiles();
        int count = 0;
        if (files != null) for (File f : files) if (f.delete()) count++;
        dir.delete();
        return count;
    }

    private File file(String bookId, String chapterId, String text, String model) {
        String key = hash(VERSION + "\n" + model + "\n" + text);
        return new File(new File(root, safe(bookId)), safe(chapterId) + "_" + key + ".txt");
    }

    private static String safe(String value) {
        return value == null ? "_" : value.replaceAll("[^0-9A-Za-z_-]", "_");
    }

    static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < 8; i++) builder.append(String.format("%02x", bytes[i]));
            return builder.toString();
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
