package com.fuck.fanqie.ai;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 对话式分析：总结、前情、人物三种快捷指令和自由提问共用同一段对话历史。
 * 首轮把所选章节资料作为背景注入；长内容先逐章摘要（带缓存）再作为背景，避免超出上下文。
 */
public final class NovelAnalyzer {
    public interface Progress extends AiClient.Listener {
        void onStatus(String text);
    }

    public static final String PROMPT_SUMMARY = "请总结所选章节：按时间顺序概括主要情节，列出关键事件与转折，以及重要人物在其中的作用。";
    public static final String PROMPT_RECAP = "我准备接着读，请写一份前情提要：先用三五句话说清目前的故事局面，再分条列出最近的关键事件（越靠后越详细），最后列出尚未解决的悬念与伏笔。不要推测未提供的后续剧情。";
    public static final String PROMPT_CHARACTERS = "请梳理人物：1. 主要人物表（姓名含别名/称号、身份、性格、目前状态）；2. 人物关系，用“A —关系→ B”逐条列出并注明变化；3. 阵营或势力划分（如有）。只使用文中出现过的信息。";

    static final int CHAPTER_CHAR_LIMIT = 12000;
    static final int DIRECT_CHAR_LIMIT = 24000;
    static final int QA_SOURCE_CHAPTERS = 3;
    private static final String SUMMARY_HEADER = "【逐章摘要】";

    private static final String SYSTEM = "你是一名细致的小说阅读助手。只根据提供的小说内容回答，"
            + "内容中没有的信息要明确说不知道，不要编造后续剧情。使用简体中文，结构清晰，可使用列表。";

    private final AiClient client;
    private final ChapterSource source;
    private final SummaryCache cache;
    private final String bookId;
    private final String bookName;

    public NovelAnalyzer(AiClient client, ChapterSource source, SummaryCache cache, String bookId, String bookName) {
        this.client = client;
        this.source = source;
        this.cache = cache;
        this.bookId = bookId;
        this.bookName = bookName == null || bookName.isEmpty() ? "本书" : bookName;
    }

    public static final class Loaded {
        public final ChapterSource.Chapter chapter;
        public final String text;
        Loaded(ChapterSource.Chapter chapter, String text) {
            this.chapter = chapter;
            this.text = text;
        }
    }

    /** 读取范围内已缓存章节；跳过未缓存章节，返回实际可用部分。 */
    public List<Loaded> load(List<ChapterSource.Chapter> range, Progress progress) throws IOException {
        List<Loaded> loaded = new ArrayList<>();
        for (int i = 0; i < range.size(); i++) {
            checkCancel();
            ChapterSource.Chapter chapter = range.get(i);
            progress.onStatus("读取章节 " + (i + 1) + "/" + range.size());
            String text = source.text(bookId, chapter);
            if (text != null && !text.trim().isEmpty()) loaded.add(new Loaded(chapter, text.trim()));
        }
        if (loaded.isEmpty()) throw new AiClient.AiException("所选范围内没有已缓存的章节，请先阅读或下载这些章节");
        return loaded;
    }

    /**
     * 发送一条消息（快捷指令或自由提问）。history 由调用方维护（不含 system），
     * 首轮会注入背景；本轮问答成功后追加进 history。
     */
    public String send(List<Loaded> chapters, List<AiClient.Message> history, String message, Progress progress)
            throws IOException {
        if (history.isEmpty()) {
            String background = material(chapters, progress);
            StringBuilder context = new StringBuilder();
            context.append("以下是《").append(bookName).append("》已读内容（").append(range(chapters)).append("）的资料。\n\n")
                    .append(background);
            if (background.startsWith(SUMMARY_HEADER)) {
                List<Loaded> related = related(chapters, message);
                if (!related.isEmpty()) {
                    context.append("\n\n与首个问题可能相关的原文：\n");
                    for (Loaded loaded : related) context.append(original(loaded));
                }
            }
            history.add(new AiClient.Message("user", context.toString()));
            history.add(new AiClient.Message("assistant", "好的，我已阅读这些内容，请提问。"));
        }
        List<AiClient.Message> messages = new ArrayList<>();
        messages.add(new AiClient.Message("system", SYSTEM));
        messages.addAll(history);
        messages.add(new AiClient.Message("user", message));
        progress.onStatus("正在回答…");
        String answer = client.chat(messages, progress, true);
        history.add(new AiClient.Message("user", message));
        history.add(new AiClient.Message("assistant", answer));
        return answer;
    }

    /** 内容不长时直接用原文；否则逐章摘要（命中缓存则不请求）。 */
    private String material(List<Loaded> chapters, Progress progress) throws IOException {
        int total = 0;
        for (Loaded loaded : chapters) total += Math.min(loaded.text.length(), CHAPTER_CHAR_LIMIT);
        StringBuilder builder = new StringBuilder();
        if (total <= DIRECT_CHAR_LIMIT) {
            builder.append("【原文】\n");
            for (Loaded loaded : chapters) builder.append(original(loaded));
            return builder.toString();
        }
        builder.append(SUMMARY_HEADER).append("\n");
        for (int i = 0; i < chapters.size(); i++) {
            checkCancel();
            Loaded loaded = chapters.get(i);
            String summary = cache.get(bookId, loaded.chapter.id, loaded.text, client.model());
            if (summary == null) {
                progress.onStatus("整理资料：第 " + (i + 1) + "/" + chapters.size() + " 章摘要");
                summary = chapterSummary(loaded);
                cache.put(bookId, loaded.chapter.id, loaded.text, client.model(), summary);
            }
            builder.append("### ").append(loaded.chapter.label()).append("\n").append(summary.trim()).append("\n\n");
        }
        return builder.toString();
    }

    private String chapterSummary(Loaded loaded) throws IOException {
        List<AiClient.Message> messages = new ArrayList<>();
        messages.add(new AiClient.Message("system", SYSTEM));
        messages.add(new AiClient.Message("user", "请用 200 字以内概括下面这一章的情节，"
                + "并在末尾用“人物：”列出本章出场人物（含身份/与他人关系的新信息）。\n\n" + original(loaded)));
        return client.chat(messages, null, false);
    }

    private static String original(Loaded loaded) {
        String text = loaded.text;
        boolean cut = text.length() > CHAPTER_CHAR_LIMIT;
        if (cut) text = text.substring(0, CHAPTER_CHAR_LIMIT);
        return "### " + loaded.chapter.label() + "\n" + text + (cut ? "\n（本章过长，后文已截断）" : "") + "\n\n";
    }

    /** 简单相关度：问题中长度≥2 的片段在正文中的出现次数。 */
    static List<Loaded> related(List<Loaded> chapters, String question) {
        List<String> terms = terms(question);
        if (terms.isEmpty()) return Collections.emptyList();
        List<Object[]> scored = new ArrayList<>();
        for (Loaded loaded : chapters) {
            int score = 0;
            for (String term : terms) {
                int from = 0;
                while ((from = loaded.text.indexOf(term, from)) >= 0) {
                    score++;
                    from += term.length();
                }
            }
            if (score > 0) scored.add(new Object[]{score, loaded});
        }
        Collections.sort(scored, (a, b) -> (Integer) b[0] - (Integer) a[0]);
        List<Loaded> result = new ArrayList<>();
        for (int i = 0; i < Math.min(QA_SOURCE_CHAPTERS, scored.size()); i++) result.add((Loaded) scored.get(i)[1]);
        return result;
    }

    static List<String> terms(String question) {
        List<String> terms = new ArrayList<>();
        String cleaned = question.replaceAll("[\\p{Punct}\\s，。？！、；：“”‘’（）《》【】…]+", " ");
        String[] stop = {"什么", "怎么", "为什么", "是谁", "哪里", "哪个", "这个", "那个", "他们", "我们", "你们",
                "一下", "现在", "目前", "后来", "以前", "关系", "请", "总结", "梳理", "人物", "前情", "提要", "章节"};
        for (String part : cleaned.split(" ")) {
            if (part.length() < 2) continue;
            for (String word : stop) part = part.replace(word, " ");
            for (String piece : part.split(" ")) {
                piece = piece.trim();
                if (piece.length() < 2) continue;
                if (piece.length() <= 4) terms.add(piece);
                else for (int i = 0; i + 2 <= piece.length(); i++) terms.add(piece.substring(i, i + 2));
            }
        }
        return terms;
    }

    private static String range(List<Loaded> chapters) {
        ChapterSource.Chapter first = chapters.get(0).chapter;
        ChapterSource.Chapter last = chapters.get(chapters.size() - 1).chapter;
        return first == last ? first.label() : "第" + (first.index + 1) + "—" + (last.index + 1) + "章，共 " + chapters.size() + " 章";
    }

    private void checkCancel() throws IOException {
        if (client.cancelled()) throw new AiClient.AiException("已取消");
    }
}
