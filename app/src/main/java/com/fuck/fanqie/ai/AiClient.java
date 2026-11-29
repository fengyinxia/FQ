package com.fuck.fanqie.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * OpenAI 兼容客户端，使用系统 HttpURLConnection，不经过宿主网络库与拦截器。
 * 流式解析 SSE，区分回答与思考内容；调用方在后台线程使用，可通过 cancel() 中止。
 */
public final class AiClient {
    public static final class Message {
        public final String role;
        public final String content;
        public Message(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }

    public interface Listener {
        void onDelta(String text);
        void onReasoning(String text);
    }

    public static final class AiException extends IOException {
        public AiException(String message) { super(message); }
    }

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 180000;

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final String effort;
    private volatile HttpURLConnection active;
    private volatile boolean cancelled;

    /** model / effort 为本次对话使用的值，可与设置中的默认值不同。 */
    public AiClient(AiSettings settings, String model, String effort) {
        this.baseUrl = settings.baseUrl;
        this.apiKey = settings.apiKey;
        this.model = model;
        this.effort = effort;
    }

    public String model() {
        return model;
    }

    public void cancel() {
        cancelled = true;
        HttpURLConnection connection = active;
        if (connection != null) connection.disconnect();
    }

    public boolean cancelled() {
        return cancelled;
    }

    /**
     * 返回完整回答文本；listener 非空时流式回调。
     * withEffort=false 时不发送思考等级（用于逐章摘要等中间步骤，节省费用）。
     */
    public String chat(List<Message> messages, Listener listener, boolean withEffort) throws IOException {
        if (baseUrl.isEmpty() || apiKey.isEmpty() || model.isEmpty()) {
            throw new AiException("请先在插件设置中填写 AI 接口地址、Key 并选择模型");
        }
        if (cancelled) throw new AiException("已取消");
        JSONObject body = new JSONObject();
        boolean sendEffort = withEffort && !"off".equals(effort);
        try {
            body.put("model", model);
            body.put("stream", listener != null);
            if (sendEffort) body.put("reasoning_effort", effort);
            JSONArray array = new JSONArray();
            for (Message message : messages) {
                array.put(new JSONObject().put("role", message.role).put("content", message.content));
            }
            body.put("messages", array);
        } catch (org.json.JSONException error) {
            throw new AiException("请求构建失败: " + error.getMessage());
        }
        HttpURLConnection connection = open(baseUrl + "/chat/completions");
        try {
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", listener != null ? "text/event-stream" : "application/json");
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                String detail = errorText(connection);
                String hint = sendEffort && code == 400 && detail.toLowerCase().contains("reasoning")
                        ? "（该模型可能不支持思考等级，可在对话中改为“关”）" : "";
                throw new AiException("接口返回 HTTP " + code + "：" + detail + hint);
            }
            try (InputStream in = connection.getInputStream()) {
                return listener != null ? readStream(in, listener) : readPlain(in);
            }
        } catch (IOException error) {
            if (cancelled) throw new AiException("已取消");
            throw error;
        } finally {
            active = null;
            connection.disconnect();
        }
    }

    /** GET {baseUrl}/models，返回按名称排序的模型 ID。 */
    public static List<String> listModels(String baseUrl, String apiKey) throws IOException {
        String url = AiSettings.normalizeUrl(baseUrl);
        if (url.isEmpty() || apiKey == null || apiKey.trim().isEmpty()) {
            throw new AiException("请先填写接口地址和 API Key");
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(url + "/models").openConnection();
        try {
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new AiException("获取模型失败 HTTP " + code + "：" + errorText(connection));
            String text;
            try (InputStream in = connection.getInputStream()) { text = readAll(in); }
            JSONArray data;
            try {
                Object root = new org.json.JSONTokener(text).nextValue();
                if (root instanceof JSONArray) data = (JSONArray) root;
                else if (root instanceof JSONObject && ((JSONObject) root).optJSONArray("data") != null) {
                    data = ((JSONObject) root).getJSONArray("data");
                } else if (root instanceof JSONObject && ((JSONObject) root).optJSONArray("models") != null) {
                    data = ((JSONObject) root).getJSONArray("models");
                } else throw new AiException("接口返回的模型列表格式无法识别");
                List<String> ids = new ArrayList<>();
                for (int i = 0; i < data.length(); i++) {
                    Object item = data.get(i);
                    String id = item instanceof JSONObject
                            ? ((JSONObject) item).optString("id", ((JSONObject) item).optString("name", ""))
                            : String.valueOf(item);
                    if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
                }
                if (ids.isEmpty()) throw new AiException("接口没有返回可用模型");
                Collections.sort(ids);
                return ids;
            } catch (org.json.JSONException error) {
                throw new AiException("模型列表解析失败: " + error.getMessage());
            }
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection open(String target) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(target).openConnection();
        active = connection;
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestProperty("Authorization", "Bearer " + apiKey);
        return connection;
    }

    private String readStream(InputStream in, Listener listener) throws IOException {
        StringBuilder all = new StringBuilder();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            if (cancelled) throw new AiException("已取消");
            if (!line.startsWith("data:")) continue;
            String data = line.substring(5).trim();
            if (data.isEmpty()) continue;
            if ("[DONE]".equals(data)) break;
            try {
                JSONObject json = new JSONObject(data);
                JSONObject error = json.optJSONObject("error");
                if (error != null) throw new AiException("接口错误：" + error.optString("message", data));
                JSONArray choices = json.optJSONArray("choices");
                if (choices == null || choices.length() == 0) continue;
                JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
                if (delta == null) continue;
                // 思考内容字段各家不同：reasoning_content（DeepSeek/通义等）或 reasoning（OpenRouter 等）。
                String thinking = text(delta, "reasoning_content");
                if (thinking.isEmpty()) thinking = text(delta, "reasoning");
                if (!thinking.isEmpty()) listener.onReasoning(thinking);
                String content = text(delta, "content");
                if (!content.isEmpty()) {
                    all.append(content);
                    listener.onDelta(content);
                }
            } catch (org.json.JSONException error) {
                throw new AiException("流式数据解析失败: " + error.getMessage());
            }
        }
        if (all.length() == 0) throw new AiException("模型没有返回内容");
        return all.toString();
    }

    private static String text(JSONObject object, String key) {
        if (!object.has(key) || object.isNull(key)) return "";
        Object value = object.opt(key);
        return value instanceof String ? (String) value : "";
    }

    private static String readPlain(InputStream in) throws IOException {
        String text = readAll(in);
        try {
            JSONObject json = new JSONObject(text);
            JSONArray choices = json.optJSONArray("choices");
            if (choices == null || choices.length() == 0) throw new AiException("模型没有返回内容");
            String content = text(choices.getJSONObject(0).getJSONObject("message"), "content");
            if (content.isEmpty()) throw new AiException("模型没有返回内容");
            return content;
        } catch (org.json.JSONException error) {
            throw new AiException("响应解析失败: " + error.getMessage());
        }
    }

    private static String errorText(HttpURLConnection connection) {
        try (InputStream in = connection.getErrorStream()) {
            if (in == null) return "无错误详情";
            String text = readAll(in);
            try {
                JSONObject error = new JSONObject(text).optJSONObject("error");
                if (error != null) return error.optString("message", text);
            } catch (org.json.JSONException ignored) {
                // 非 JSON 错误体，原样截断返回。
            }
            return text.length() > 300 ? text.substring(0, 300) : text;
        } catch (IOException error) {
            return "无法读取错误详情";
        }
    }

    private static String readAll(InputStream in) throws IOException {
        StringBuilder builder = new StringBuilder();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        char[] buffer = new char[4096];
        int read;
        while ((read = reader.read(buffer)) != -1) builder.append(buffer, 0, read);
        return builder.toString();
    }
}
