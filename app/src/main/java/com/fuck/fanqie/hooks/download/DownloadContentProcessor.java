package com.fuck.fanqie.hooks.download;

import android.text.Html;

import com.fuck.fanqie.HookTargets;
import com.fuck.fanqie.cache.CachedTargets;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedHelpers;

public final class DownloadContentProcessor {
    private static final Pattern ARTICLE_FRAGMENT_START = Pattern.compile("^<(?:header|article)(?=[\\s/>])");

    private final CachedTargets cachedTargets;
    private final ClassLoader hostClassLoader;

    public DownloadContentProcessor(CachedTargets cachedTargets, ClassLoader hostClassLoader) {
        this.cachedTargets = cachedTargets;
        this.hostClassLoader = hostClassLoader;
    }

    public DirectorySnapshot loadDirectorySnapshot(String bookId) {
        if (bookId == null || bookId.length() == 0) {
            return null;
        }
        try {
            Class<?> serviceClass = cachedTargets.type(HookTargets.KEY_READER_DIRECTORY_PRELOAD_CLASS);
            if (serviceClass == null) {
                return null;
            }
            Object service = XposedHelpers.callStaticMethod(serviceClass, "d");
            if (service == null) {
                return null;
            }
            Object single = XposedHelpers.callMethod(service, "c", bookId);
            if (single == null) {
                return null;
            }
            Object data = XposedHelpers.callMethod(single, "blockingGet");
            if (data == null) {
                return null;
            }

            DirectorySnapshot snapshot = new DirectorySnapshot();
            snapshot.bookName = getStringFieldSafely(getObjectFieldSafely(data, "bookInfo"), "bookName");

            List<?> itemDataList = getListFieldSafely(data, "itemDataList");
            Map<String, String> titleMap = new HashMap<String, String>();
            if (itemDataList != null) {
                for (Object itemData : itemDataList) {
                    String chapterId = getStringFieldSafely(itemData, "itemId");
                    if (chapterId == null || chapterId.length() == 0) {
                        continue;
                    }
                    String title = getStringFieldSafely(itemData, "title");
                    if (title != null && title.length() != 0) {
                        titleMap.put(chapterId, title);
                    }
                }
            }

            List<?> itemList = getListFieldSafely(data, "itemList");
            if (itemList != null && !itemList.isEmpty()) {
                int index = 0;
                for (Object chapterIdObj : itemList) {
                    if (chapterIdObj != null) {
                        addDirectoryChapter(snapshot, String.valueOf(chapterIdObj), titleMap.get(String.valueOf(chapterIdObj)), index++);
                    }
                }
            } else if (itemDataList != null) {
                int index = 0;
                for (Object itemData : itemDataList) {
                    addDirectoryChapter(snapshot, getStringFieldSafely(itemData, "itemId"), getStringFieldSafely(itemData, "title"), index++);
                }
            }
            return snapshot.chapterIds.isEmpty() ? null : snapshot;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public int backfillCachedChapters(
            String bookId,
            DownloadCaptureState.BookSnapshot snapshot,
            DirectorySnapshot directorySnapshot,
            DownloadCaptureState captureState
    ) {
        if (bookId == null || snapshot == null || directorySnapshot == null || directorySnapshot.chapterIds.isEmpty()) {
            return 0;
        }
        int restoredCount = 0;
        for (String chapterId : directorySnapshot.chapterIds) {
            try {
                Object chapterInfo = loadCachedChapterInfo(bookId, chapterId);
                if (chapterInfo == null) {
                    continue;
                }
                String encryptedContent = getStringFieldSafely(chapterInfo, "content");
                Object decryptedChapterInfo = decryptChapterInfo(chapterInfo);
                if (decryptedChapterInfo == null) {
                    continue;
                }
                String content = getStringFieldSafely(decryptedChapterInfo, "content");
                // 不把仍未解密的原始正文当作 TXT 导出。
                int keyVersion = XposedHelpers.getIntField(chapterInfo, "keyVersion");
                if (content == null || content.length() == 0
                        || (keyVersion != Integer.MIN_VALUE && content.equals(encryptedContent))) {
                    continue;
                }
                content = extractPlainTextContent(decryptedChapterInfo, content);
                if (content == null || content.length() == 0) {
                    continue;
                }
                String title = pickNonEmpty(getStringFieldSafely(decryptedChapterInfo, "name"), directorySnapshot.chapterTitles.get(chapterId));
                String bookName = pickNonEmpty(snapshot.bookName, getStringFieldSafely(decryptedChapterInfo, "bookName"));
                if ((bookName == null || bookName.length() == 0) && directorySnapshot.bookName != null) {
                    bookName = directorySnapshot.bookName;
                }
                Integer orderIndex = directorySnapshot.chapterOrder.get(chapterId);
                String order = orderIndex == null ? null : String.valueOf(orderIndex.intValue());
                boolean hadChapter = snapshot.chapters.containsKey(chapterId);
                captureState.saveChapter(snapshot, bookName, chapterId, order, title, content);
                if (!hadChapter) {
                    restoredCount++;
                }
            } catch (Throwable ignored) {
            }
        }
        if ((snapshot.bookName == null || snapshot.bookName.length() == 0) && directorySnapshot.bookName != null) {
            snapshot.bookName = directorySnapshot.bookName;
        }
        return restoredCount;
    }

    /** 读取单章本地缓存并解密为纯文本；未缓存或仍为密文时返回 null，不触发网络拉取。 */
    public String readCachedChapterText(String bookId, String chapterId) {
        Object chapterInfo = loadCachedChapterInfo(bookId, chapterId);
        if (chapterInfo == null) return null;
        String encryptedContent = getStringFieldSafely(chapterInfo, "content");
        Object decrypted = decryptChapterInfo(chapterInfo);
        if (decrypted == null) return null;
        String content = getStringFieldSafely(decrypted, "content");
        int keyVersion;
        try {
            keyVersion = XposedHelpers.getIntField(chapterInfo, "keyVersion");
        } catch (Throwable error) {
            return null;
        }
        if (content == null || content.length() == 0
                || (keyVersion != Integer.MIN_VALUE && content.equals(encryptedContent))) {
            return null;
        }
        return extractPlainTextContent(decrypted, content);
    }

    public String extractPlainTextContent(Object chapterInfo, String decryptedContent) {
        // 解码后的正文可能是完整 XHTML，也可能是以 header 或 article 开头的片段。
        if (decryptedContent == null || decryptedContent.length() == 0) {
            return null;
        }
        String lower = decryptedContent.toLowerCase(Locale.ROOT);
        String trimmed = lower.trim();
        if (!trimmed.startsWith("<?xml") && !trimmed.startsWith("<!doctype")
                && !trimmed.startsWith("<html") && !trimmed.startsWith("<body")
                && !trimmed.startsWith("<blk") && !trimmed.startsWith("<p")
                && !ARTICLE_FRAGMENT_START.matcher(trimmed).find()) {
            return decryptedContent;
        }
        int bodyStart = lower.indexOf("<body");
        int start = bodyStart < 0 ? 0 : decryptedContent.indexOf('>', bodyStart) + 1;
        int end = bodyStart < 0 ? decryptedContent.length() : lower.indexOf("</body>", start);
        if (start < 0 || (bodyStart >= 0 && (start <= bodyStart || end < start))) {
            return null;
        }
        String body = decryptedContent.substring(start, end);
        body = body.replaceAll("(?is)<script\\b[^>]*>.*?</script\\s*>", "")
                .replaceAll("(?is)<style\\b[^>]*>.*?</style\\s*>", "");
        String text = Html.fromHtml(body, Html.FROM_HTML_MODE_COMPACT).toString();
        String lineBreak = System.lineSeparator();
        text = text.replace('\u00a0', ' ').replaceAll("[ \\t]+\\n", lineBreak)
                .replaceAll("\\n{3,}", lineBreak + lineBreak).trim();
        return text.length() == 0 ? null : text;
    }

    private Object loadCachedChapterInfo(String bookId, String chapterId) {
        try {
            Class<?> helperClass = XposedHelpers.findClass("com.dragon.read.reader.utils.ChapterOriginalContentHelper", hostClassLoader);
            return XposedHelpers.callStaticMethod(helperClass, "i", bookId, chapterId);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Object decryptChapterInfo(Object chapterInfo) {
        if (chapterInfo == null) {
            return null;
        }
        try {
            Class<?> helperClass = XposedHelpers.findClass("com.dragon.read.reader.utils.ChapterOriginalContentHelper", hostClassLoader);
            Object helper = XposedHelpers.newInstance(helperClass);
            Object single = XposedHelpers.callMethod(helper, "c", chapterInfo);
            return single == null ? null : XposedHelpers.callMethod(single, "blockingGet");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void addDirectoryChapter(DirectorySnapshot snapshot, String chapterId, String title, int index) {
        if (snapshot == null || chapterId == null || chapterId.length() == 0) {
            return;
        }
        if (!snapshot.chapterOrder.containsKey(chapterId)) {
            snapshot.chapterIds.add(chapterId);
        }
        snapshot.chapterOrder.put(chapterId, Integer.valueOf(index));
        if (title != null && title.length() != 0) {
            snapshot.chapterTitles.put(chapterId, title);
        }
    }

    private Object getObjectFieldSafely(Object target, String fieldName) {
        if (target == null) {
            return null;
        }
        try {
            return XposedHelpers.getObjectField(target, fieldName);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private List<?> getListFieldSafely(Object target, String fieldName) {
        Object value = getObjectFieldSafely(target, fieldName);
        return value instanceof List ? (List<?>) value : null;
    }

    private String getStringFieldSafely(Object target, String fieldName) {
        Object value = getObjectFieldSafely(target, fieldName);
        return value instanceof String ? (String) value : null;
    }

    private static String pickNonEmpty(String preferred, String fallback) {
        return preferred != null && preferred.length() != 0 ? preferred : fallback;
    }

    public static final class DirectorySnapshot {
        public String bookName;
        public final List<String> chapterIds = new ArrayList<String>();
        public final Map<String, Integer> chapterOrder = new HashMap<String, Integer>();
        public final Map<String, String> chapterTitles = new HashMap<String, String>();
    }
}
