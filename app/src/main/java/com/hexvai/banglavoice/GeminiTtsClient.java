package com.hexvai.banglavoice;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Minimal Gemini text-to-speech client (framework classes only).
 *
 * Request shape follows the official speech-generation docs:
 * POST /v1beta/models/{model}:generateContent with the
 * key in the x-goog-api-key header, AUDIO response modality and
 * speechConfig.voiceConfig.voice. A unary request returns a complete
 * WAV file (24 kHz, mono, 16-bit PCM) as base64 in
 * candidates[0].content.parts[].inlineData.data.
 *
 * Call {@link #generateWav} off the main thread. The API key is sent
 * only in the header and is never logged or stored here.
 */
final class GeminiTtsClient {

    private static final String BASE_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 120_000;

    /** Error with a message that is safe and clear to show the user. */
    static final class TtsException extends Exception {
        /** True when other requests would fail the same way. */
        final boolean fatal;
        /** Seconds the server asked us to wait, or 0. */
        final int retryAfterSeconds;
        /** True when another API key might succeed. */
        boolean keyProblem;

        TtsException(String userMessage) {
            this(userMessage, false, 0);
        }

        TtsException(String userMessage, boolean fatal, int retryAfterSeconds) {
            super(userMessage);
            this.fatal = fatal;
            this.retryAfterSeconds = retryAfterSeconds;
        }
    }

    /** Lets the caller cancel a retry wait and show its countdown. */
    interface RetryJob {
        boolean cancelled();

        void waiting(int secondsLeft);
    }

    private static volatile int keyIndex;

    private GeminiTtsClient() {
    }

    /**
     * apiKeys holds one key per line (Settings can save several).
     * A key that is out of quota or rejected is skipped and the
     * next one is tried, starting from the last key that worked.
     */
    static byte[] generateWav(String apiKeys, String text, String model,
            String voice, String style,
            AtomicReference<HttpURLConnection> active) throws TtsException {
        String[] keys = apiKeys.split("\n");
        int start = keyIndex;
        TtsException best = null;
        for (int i = 0; i < keys.length; i++) {
            int index = (start + i) % keys.length;
            try {
                byte[] wav = requestWav(keys[index].trim(), text, model, voice,
                        style, active);
                keyIndex = index;
                return wav;
            } catch (TtsException e) {
                if (!e.keyProblem) {
                    throw e;
                }
                if (best == null || (e.retryAfterSeconds > 0
                        && (best.retryAfterSeconds == 0
                        || e.retryAfterSeconds < best.retryAfterSeconds))) {
                    best = e;
                }
            }
        }
        throw best;
    }

    /**
     * Like {@link #generateWav}, but a short per-minute quota limit is
     * waited out (as the server asks, up to 90 s) and retried, up to
     * three attempts in total. Home and Story share this logic.
     */
    static byte[] generateWavRetrying(String apiKey, String text, String model,
            String voice, String style,
            AtomicReference<HttpURLConnection> active, RetryJob job)
            throws TtsException {
        for (int attempt = 0; ; attempt++) {
            try {
                return generateWav(apiKey, text, model, voice, style, active);
            } catch (TtsException e) {
                if (attempt >= 2 || e.retryAfterSeconds <= 0
                        || e.retryAfterSeconds > 90 || job.cancelled()) {
                    throw e;
                }
                for (int left = e.retryAfterSeconds; left > 0; left--) {
                    if (job.cancelled()) {
                        throw e;
                    }
                    job.waiting(left);
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
        }
    }

    /** Returns WAV bytes for the given Bangla text. Blocking: background thread only. */
    private static byte[] requestWav(String apiKey, String text, String model,
            String voice, String style,
            AtomicReference<HttpURLConnection> active) throws TtsException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(BASE_URL + model + ":generateContent").openConnection();
            active.set(connection); // Lets Cancel abort the request.
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("x-goog-api-key", apiKey);

            byte[] body = buildRequestBody(text, voice, style).getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body);
            }

            int code = connection.getResponseCode();
            String response = readFully(code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream());
            if (code < 200 || code >= 300) {
                throw mapHttpError(code, response);
            }
            return extractWav(response);
        } catch (UnknownHostException e) {
            throw new TtsException("No internet connection. "
                    + "Check your connection and try again.", true, 0);
        } catch (SocketTimeoutException e) {
            throw new TtsException("The request timed out. "
                    + "Check your connection and try again.");
        } catch (IOException e) {
            throw new TtsException("No internet connection, or the network "
                    + "failed. Check your connection and try again.");
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Receives raw PCM chunks (24 kHz, mono, 16-bit) as they arrive. */
    interface ChunkSink {
        void onChunk(byte[] pcm);
    }

    /**
     * Streaming generation: streamGenerateContent with alt=sse returns
     * headerless PCM chunks in inlineData as the model synthesizes, so
     * playback can start before the whole clip exists. Returns total
     * PCM bytes received. A quota error before any audio is waited out
     * and retried like the unary path; a failure mid-stream is thrown
     * (retrying would repeat audio already heard).
     */
    static long streamPcmRetrying(String apiKeys, String text, String model,
            String voice, String style,
            AtomicReference<HttpURLConnection> active, RetryJob job,
            ChunkSink sink) throws TtsException {
        String[] keys = apiKeys.split("\n");
        for (int attempt = 0; ; attempt++) {
            long[] received = {0};
            try {
                return streamWithKeys(keys, text, model, voice, style, active, pcm -> {
                    received[0] += pcm.length;
                    sink.onChunk(pcm);
                });
            } catch (TtsException e) {
                if (received[0] > 0 || attempt >= 2 || e.retryAfterSeconds <= 0
                        || e.retryAfterSeconds > 90 || job.cancelled()) {
                    throw e;
                }
                for (int left = e.retryAfterSeconds; left > 0; left--) {
                    if (job.cancelled()) {
                        throw e;
                    }
                    job.waiting(left);
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
        }
    }

    private static long streamWithKeys(String[] keys, String text, String model,
            String voice, String style,
            AtomicReference<HttpURLConnection> active,
            ChunkSink sink) throws TtsException {
        int start = keyIndex;
        TtsException best = null;
        for (int i = 0; i < keys.length; i++) {
            int index = (start + i) % keys.length;
            long[] received = {0};
            try {
                long total = streamPcm(keys[index].trim(), text, model, voice,
                        style, active, pcm -> {
                            received[0] += pcm.length;
                            sink.onChunk(pcm);
                        });
                keyIndex = index;
                return total;
            } catch (TtsException e) {
                if (!e.keyProblem || received[0] > 0) {
                    throw e;
                }
                if (best == null || (e.retryAfterSeconds > 0
                        && (best.retryAfterSeconds == 0
                        || e.retryAfterSeconds < best.retryAfterSeconds))) {
                    best = e;
                }
            }
        }
        throw best;
    }

    private static long streamPcm(String apiKey, String text, String model,
            String voice, String style,
            AtomicReference<HttpURLConnection> active,
            ChunkSink sink) throws TtsException {
        HttpURLConnection connection = null;
        long total = 0;
        try {
            connection = (HttpURLConnection) new URL(BASE_URL + model
                    + ":streamGenerateContent?alt=sse").openConnection();
            active.set(connection);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("x-goog-api-key", apiKey);
            byte[] body = buildRequestBody(text, voice, style)
                    .getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body);
            }
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw mapHttpError(code, readFully(connection.getErrorStream()));
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String json = line.substring(5).trim();
                    if (json.isEmpty() || json.equals("[DONE]")) {
                        continue;
                    }
                    for (byte[] pcm : extractPcmChunks(json)) {
                        total += pcm.length;
                        sink.onChunk(pcm);
                    }
                }
            }
            if (total == 0) {
                throw new TtsException("No voice was returned. "
                        + "Try a shorter text, or try again.");
            }
            return total;
        } catch (UnknownHostException e) {
            throw new TtsException("No internet connection. "
                    + "Check your connection and try again.", true, 0);
        } catch (SocketTimeoutException e) {
            throw new TtsException("The request timed out. "
                    + "Check your connection and try again.");
        } catch (IOException e) {
            throw new TtsException("No internet connection, or the network "
                    + "failed. Check your connection and try again.");
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static java.util.List<byte[]> extractPcmChunks(String response) {
        java.util.List<byte[]> chunks = new java.util.ArrayList<>();
        try {
            JSONArray candidates = new JSONObject(response).optJSONArray("candidates");
            if (candidates != null) {
                for (int i = 0; i < candidates.length(); i++) {
                    JSONObject candidate = candidates.optJSONObject(i);
                    JSONObject content = candidate == null
                            ? null : candidate.optJSONObject("content");
                    JSONArray parts = content == null
                            ? null : content.optJSONArray("parts");
                    if (parts == null) {
                        continue;
                    }
                    for (int j = 0; j < parts.length(); j++) {
                        JSONObject part = parts.optJSONObject(j);
                        JSONObject inlineData = part == null
                                ? null : part.optJSONObject("inlineData");
                        String data = inlineData == null
                                ? null : inlineData.optString("data", null);
                        if (data != null && !data.isEmpty()) {
                            chunks.add(Base64.decode(data, Base64.DEFAULT));
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // A keep-alive or partial event carries no audio.
        }
        return chunks;
    }

    private static String buildRequestBody(String text, String voice,
            String style) throws TtsException {
        try {
            JSONObject part = new JSONObject();
            part.put("text", text);
            // Delivery goes in metadata so it is never read aloud.
            if (!style.isEmpty()) {
                part.put("speech_metadata", new JSONObject().put("style", style));
            }

            JSONObject content = new JSONObject();
            content.put("role", "user");
            content.put("parts", new JSONArray().put(part));

            JSONObject voiceConfig = new JSONObject();
            voiceConfig.put("voice", voice);
            JSONObject speechConfig = new JSONObject();
            speechConfig.put("voiceConfig", voiceConfig);

            JSONObject generationConfig = new JSONObject();
            generationConfig.put("responseModalities",
                    new JSONArray().put("AUDIO"));
            generationConfig.put("speechConfig", speechConfig);

            JSONObject root = new JSONObject();
            root.put("contents", new JSONArray().put(content));
            root.put("generationConfig", generationConfig);
            return root.toString();
        } catch (Exception e) {
            throw new TtsException("Could not prepare the request. Please try again.");
        }
    }

    private static byte[] extractWav(String response) throws TtsException {
        try {
            JSONArray candidates = new JSONObject(response)
                    .optJSONArray("candidates");
            if (candidates != null) {
                for (int i = 0; i < candidates.length(); i++) {
                    JSONObject content = candidates.optJSONObject(i) == null
                            ? null
                            : candidates.optJSONObject(i).optJSONObject("content");
                    JSONArray parts = content == null
                            ? null
                            : content.optJSONArray("parts");
                    if (parts == null) {
                        continue;
                    }
                    for (int j = 0; j < parts.length(); j++) {
                        JSONObject part = parts.optJSONObject(j);
                        JSONObject inlineData = part == null
                                ? null
                                : part.optJSONObject("inlineData");
                        String data = inlineData == null
                                ? null
                                : inlineData.optString("data", null);
                        if (data != null && !data.isEmpty()) {
                            return Base64.decode(data, Base64.DEFAULT);
                        }
                    }
                }
            }
        } catch (IllegalArgumentException e) {
            throw new TtsException("The voice data was damaged. Please try again.");
        } catch (Exception e) {
            // Fall through to the clear message below.
        }
        throw new TtsException("No voice was returned. "
                + "Try a shorter text, or try again.");
    }

    private static TtsException mapHttpError(int code, String response) {
        String status = "";
        String message = "";
        try {
            JSONObject error = new JSONObject(response).optJSONObject("error");
            if (error != null) {
                status = error.optString("status", "");
                message = error.optString("message", "");
            }
        } catch (Exception ignored) {
            // Keep the code-based messages below.
        }
        String lower = message.toLowerCase();
        if (code == 429 || "RESOURCE_EXHAUSTED".equals(status)) {
            int wait = 0;
            java.util.regex.Matcher delay = java.util.regex.Pattern
                    .compile("\"retryDelay\"\\s*:\\s*\"(\\d+)").matcher(response);
            if (delay.find() && !response.contains("PerDay")) {
                wait = Integer.parseInt(delay.group(1)) + 1;
            }
            return keyError("Quota finished for your API keys. "
                    + "Wait a while, or add another key in Settings.", wait);
        }
        if (code == 401 || code == 403
                || lower.contains("api key") || lower.contains("api_key")) {
            return keyError("Wrong API key. "
                    + "Delete the keys in Settings and save them again.", 0);
        }
        if (code == 400) {
            return new TtsException("The request was rejected. "
                    + "Try a shorter text." + detail(message));
        }
        if (code >= 500) {
            return new TtsException("Gemini server is busy right now. "
                    + "Please try again in a moment.");
        }
        return new TtsException("Voice generation failed (error " + code + ")."
                + detail(message));
    }

    private static TtsException keyError(String message, int wait) {
        TtsException error = new TtsException(message, true, wait);
        error.keyProblem = true;
        return error;
    }

    private static String detail(String message) {
        return message == null || message.isEmpty() ? "" : " " + message;
    }

    private static String readFully(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        try (InputStream stream = in;
             ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = stream.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toString(StandardCharsets.UTF_8.name());
        }
    }
}
