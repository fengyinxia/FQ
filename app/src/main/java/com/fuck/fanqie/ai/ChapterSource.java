package com.fuck.fanqie.ai;

import com.fuck.fanqie.hooks.download.DownloadContentProcessor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 仅读取本地已缓存章节；不调用宿主网络拉取，不绕过付费解锁。 */
public final class ChapterSource {
    public static final class Chapter {
        public final String id;
        public final int index;
        public final String title;
        Chapter(String id, int index, String title) {
            this.id = id;
            this.index = index;
            this.title = title;
        }
        public String label() {
            return "第" + (index + 1) + "章" + (title == null || title.isEmpty() ? "" : " " + title);
        }
    }

    public static final class Catalog {
        public final String bookName;
        public final List<Chapter> chapters;
        Catalog(String bookName, List<Chapter> chapters) {
            this.bookName = bookName;
            this.chapters = Collections.unmodifiableList(chapters);
        }
    }

    private final DownloadContentProcessor processor;

    public ChapterSource(DownloadContentProcessor processor) {
        this.processor = processor;
    }

    /** 阻塞调用，需在后台线程。目录不可用时返回 null。 */
    public Catalog catalog(String bookId) {
        DownloadContentProcessor.DirectorySnapshot snapshot = processor.loadDirectorySnapshot(bookId);
        if (snapshot == null) return null;
        List<Chapter> chapters = new ArrayList<>();
        for (String id : snapshot.chapterIds) {
            Integer order = snapshot.chapterOrder.get(id);
            chapters.add(new Chapter(id, order == null ? chapters.size() : order, snapshot.chapterTitles.get(id)));
        }
        return new Catalog(snapshot.bookName, chapters);
    }

    /** 阻塞调用；未缓存返回 null。 */
    public String text(String bookId, Chapter chapter) {
        return processor.readCachedChapterText(bookId, chapter.id);
    }
}
