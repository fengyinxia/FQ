package com.fuck.fanqie.ai;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** AI 配置与插件开关、DexKit 目标缓存均独立；API Key 仅存宿主私有目录，不写日志。 */
public final class AiSettings {
    public static final String FILE = "fq_ai_settings";
    public static final int DEFAULT_MAX_CHAPTERS = 30;
    public static final int MIN_CHAPTERS = 1;
    public static final int MAX_CHAPTERS = 300;

    /** 思考等级：off 不发送 reasoning_effort，其余按 OpenAI 兼容取值发送。 */
    public static final String[] EFFORTS = {"off", "low", "medium", "high"};
    public static final String[] EFFORT_LABELS = {"关", "低", "中", "高"};
    public static final String DEFAULT_EFFORT = "off";

    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_BASE_URL = "base_url";
    private static final String KEY_API_KEY = "api_key";
    private static final String KEY_MODEL = "model";
    private static final String KEY_MAX_CHAPTERS = "max_chapters";
    private static final String KEY_EFFORT = "reasoning_effort";
    private static final String KEY_MODELS = "models";

    public final boolean enabled;
    public final String baseUrl;
    public final String apiKey;
    public final String model;
    public final int maxChapters;
    public final String effort;
    /** 最近一次从接口获取的模型列表，供面板内临时切换。 */
    public final List<String> models;

    private AiSettings(boolean enabled, String baseUrl, String apiKey, String model, int maxChapters,
                       String effort, List<String> models) {
        this.enabled = enabled;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.maxChapters = maxChapters;
        this.effort = effort;
        this.models = models;
    }

    public boolean configured() {
        return !baseUrl.isEmpty() && !apiKey.isEmpty() && !model.isEmpty();
    }

    public static String effortLabel(String effort) {
        int index = Arrays.asList(EFFORTS).indexOf(effort);
        return index < 0 ? EFFORT_LABELS[0] : EFFORT_LABELS[index];
    }

    private static SharedPreferences preferences(Context context) {
        Context application = context.getApplicationContext();
        return (application == null ? context : application).getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static AiSettings load(Context context) {
        SharedPreferences p = preferences(context);
        int max = Math.max(MIN_CHAPTERS, Math.min(MAX_CHAPTERS, p.getInt(KEY_MAX_CHAPTERS, DEFAULT_MAX_CHAPTERS)));
        String effort = p.getString(KEY_EFFORT, DEFAULT_EFFORT);
        if (!Arrays.asList(EFFORTS).contains(effort)) effort = DEFAULT_EFFORT;
        List<String> models = new ArrayList<>();
        for (String line : p.getString(KEY_MODELS, "").split("\n")) {
            if (!line.trim().isEmpty()) models.add(line.trim());
        }
        return new AiSettings(p.getBoolean(KEY_ENABLED, false),
                p.getString(KEY_BASE_URL, "").trim(),
                p.getString(KEY_API_KEY, "").trim(),
                p.getString(KEY_MODEL, "").trim(), max, effort, Collections.unmodifiableList(models));
    }

    public static String normalizeUrl(String baseUrl) {
        String url = baseUrl == null ? "" : baseUrl.trim();
        if (!url.isEmpty() && !url.startsWith("https://") && !url.startsWith("http://")) {
            throw new IllegalArgumentException("接口地址需以 http:// 或 https:// 开头");
        }
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (url.endsWith("/chat/completions")) url = url.substring(0, url.length() - "/chat/completions".length());
        return url;
    }

    /** 校验后写入；格式错误直接抛出，由界面提示，不静默修正。 */
    public static void save(Context context, boolean enabled, String baseUrl, String apiKey, String model,
                            int maxChapters, String effort, List<String> models) {
        String url = normalizeUrl(baseUrl);
        if (maxChapters < MIN_CHAPTERS || maxChapters > MAX_CHAPTERS) {
            throw new IllegalArgumentException("单次章节数需在 " + MIN_CHAPTERS + "–" + MAX_CHAPTERS + " 之间");
        }
        if (!Arrays.asList(EFFORTS).contains(effort)) throw new IllegalArgumentException("未知思考等级: " + effort);
        StringBuilder list = new StringBuilder();
        if (models != null) for (String m : models) list.append(m).append('\n');
        boolean ok = preferences(context).edit()
                .putBoolean(KEY_ENABLED, enabled)
                .putString(KEY_BASE_URL, url)
                .putString(KEY_API_KEY, apiKey == null ? "" : apiKey.trim())
                .putString(KEY_MODEL, model == null ? "" : model.trim())
                .putInt(KEY_MAX_CHAPTERS, maxChapters)
                .putString(KEY_EFFORT, effort)
                .putString(KEY_MODELS, list.toString())
                .commit();
        if (!ok) throw new IllegalStateException("AI 配置写入失败");
    }
}
