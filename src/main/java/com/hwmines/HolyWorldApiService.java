package com.hwmines;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class HolyWorldApiService {
    private static final String[] MINE_KEYWORDS = {
            "mine", "шахт", "карьер", "quarry", "руда", "ore", "обсидиан", "незерит", "снежн"
    };

    private final MineConfig config;
    private final HttpClient httpClient;
    private final ScheduledExecutorService executor;

    private volatile List<MineEntry> entries = List.of();
    private volatile String statusMessage = "Загрузка...";
    private volatile long lastUpdateMillis = 0L;

    public HolyWorldApiService(MineConfig config) {
        this.config = config;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
        this.executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "hwmines-api-poller");
            t.setDaemon(true);
            return t;
        });
    }

    public void start() {
        executor.scheduleAtFixedRate(this::fetchSafe, 1, config.pollIntervalSeconds, TimeUnit.SECONDS);
    }

    public void refreshNow() {
        executor.execute(this::fetchSafe);
    }

    public void stop() {
        executor.shutdownNow();
    }

    public List<MineEntry> getEntries() {
        return entries;
    }

    public String getStatusMessage() {
        return statusMessage;
    }

    public long getLastUpdateMillis() {
        return lastUpdateMillis;
    }

    private void fetchSafe() {
        try {
            String url = config.apiUrl;
            if (!"ALL".equalsIgnoreCase(config.serverFilter)) {
                String sep = url.contains("?") ? "&" : "?";
                url = url + sep + "server=" + URLEncoder.encode(config.serverFilter, StandardCharsets.UTF_8);
            }

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json")
                    .header("User-Agent", "HWMinesHUD/1.0.0 (Minecraft 1.21.11 Fabric)")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                statusMessage = "Ошибка API: HTTP " + response.statusCode();
                return;
            }

            long nowMillis = System.currentTimeMillis();
            List<MineEntry> parsed = parseResponse(response.body(), nowMillis);

            // Sort: active mines first, then soonest upcoming
            parsed.sort(Comparator
                    .comparing(MineEntry::active).reversed()
                    .thenComparingLong(e -> {
                        long left = e.getRemainingSeconds(nowMillis);
                        return left < 0 ? Long.MAX_VALUE : left;
                    })
                    .thenComparing(MineEntry::server));

            this.entries = parsed;
            this.lastUpdateMillis = nowMillis;
            this.statusMessage = parsed.isEmpty() ? "Нет подходящих событий" : "";
        } catch (Exception e) {
            this.statusMessage = "Нет связи с API";
        }
    }

    private List<MineEntry> parseResponse(String body, long nowMillis) {
        List<MineEntry> result = new ArrayList<>();
        JsonElement root = JsonParser.parseString(body);

        if (root.isJsonArray()) {
            collectFromArray(root.getAsJsonArray(), null, nowMillis, result);
        } else if (root.isJsonObject()) {
            JsonObject obj = root.getAsJsonObject();
            String[] wrapperKeys = {"events", "data", "items", "result", "servers"};
            boolean foundWrapper = false;
            for (String key : wrapperKeys) {
                if (obj.has(key)) {
                    JsonElement child = obj.get(key);
                    if (child.isJsonArray()) {
                        collectFromArray(child.getAsJsonArray(), null, nowMillis, result);
                        foundWrapper = true;
                        break;
                    } else if (child.isJsonObject()) {
                        collectFromServerMap(child.getAsJsonObject(), nowMillis, result);
                        foundWrapper = true;
                        break;
                    }
                }
            }
            if (!foundWrapper) {
                collectFromServerMap(obj, nowMillis, result);
            }
        }
        return result;
    }

    private void collectFromServerMap(JsonObject map, long nowMillis, List<MineEntry> out) {
        for (Map.Entry<String, JsonElement> entry : map.entrySet()) {
            String serverKey = entry.getKey();
            JsonElement val = entry.getValue();
            if (val.isJsonArray()) {
                collectFromArray(val.getAsJsonArray(), serverKey, nowMillis, out);
            } else if (val.isJsonObject()) {
                MineEntry parsed = parseSingleObject(val.getAsJsonObject(), serverKey, nowMillis);
                if (parsed != null) out.add(parsed);
            }
        }
    }

    private void collectFromArray(JsonArray arr, String defaultServer, long nowMillis, List<MineEntry> out) {
        for (JsonElement el : arr) {
            if (el.isJsonObject()) {
                MineEntry parsed = parseSingleObject(el.getAsJsonObject(), defaultServer, nowMillis);
                if (parsed != null) out.add(parsed);
            }
        }
    }

    private MineEntry parseSingleObject(JsonObject obj, String defaultServer, long nowMillis) {
        String name = firstString(obj, "display_name", "displayName", "title", "name", "event", "type", "id");
        if (name == null || name.isBlank()) {
            return null;
        }

        if (config.onlyMines && !isMine(name, obj)) {
            return null;
        }

        String server = firstString(obj, "server", "server_name", "serverName", "mode", "anarchy");
        if (server == null || server.isBlank()) {
            server = defaultServer != null ? defaultServer : "HW";
        }

        if (!"ALL".equalsIgnoreCase(config.serverFilter) && !server.equalsIgnoreCase(config.serverFilter)) {
            return null;
        }

        String status = firstString(obj, "status", "state", "phase");
        boolean active = readBoolean(obj, "active", "is_active", "isActive", "running", "started");
        if (!active && status != null) {
            String s = status.toLowerCase(Locale.ROOT);
            active = s.contains("active") || s.contains("running") || s.contains("started") || s.contains("актив");
        }

        long targetEpoch = firstEpochSeconds(obj, "ends_at", "endsAt", "end_time", "endTime", "starts_at", "startsAt", "start_time", "startTime", "next_at", "nextAt", "time");
        if (active) {
            long endEpoch = firstEpochSeconds(obj, "ends_at", "endsAt", "end_time", "endTime");
            if (endEpoch > 0) targetEpoch = endEpoch;
        } else {
            long startEpoch = firstEpochSeconds(obj, "starts_at", "startsAt", "start_time", "startTime", "next_at", "nextAt");
            if (startEpoch > 0) targetEpoch = startEpoch;
        }

        long secondsLeft = firstLong(obj, "seconds_left", "secondsLeft", "time_left", "timeLeft", "remaining", "countdown", "seconds");

        return new MineEntry(shortenServer(server), name, active, targetEpoch, secondsLeft, nowMillis);
    }

    private boolean isMine(String name, JsonObject obj) {
        String combined = (name + " " + obj.toString()).toLowerCase(Locale.ROOT);
        for (String kw : MINE_KEYWORDS) {
            if (combined.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private String shortenServer(String server) {
        return server
                .replace("LITE_ANARCHY_", "LA-")
                .replace("lite_anarchy_", "LA-")
                .replace("CLASSIC_ANARCHY_", "CA-")
                .replace("ANARCHY_", "A-");
    }

    private String firstString(JsonObject obj, String... keys) {
        for (String k : keys) {
            if (obj.has(k) && !obj.get(k).isJsonNull() && obj.get(k).isJsonPrimitive()) {
                return obj.get(k).getAsString();
            }
        }
        return null;
    }

    private boolean readBoolean(JsonObject obj, String... keys) {
        for (String k : keys) {
            if (obj.has(k) && obj.get(k).isJsonPrimitive() && obj.get(k).getAsJsonPrimitive().isBoolean()) {
                if (obj.get(k).getAsBoolean()) return true;
            }
        }
        return false;
    }

    private long firstLong(JsonObject obj, String... keys) {
        for (String k : keys) {
            if (obj.has(k) && obj.get(k).isJsonPrimitive() && obj.get(k).getAsJsonPrimitive().isNumber()) {
                long val = obj.get(k).getAsLong();
                if (val >= 0) return val;
            }
        }
        return -1;
    }

    private long firstEpochSeconds(JsonObject obj, String... keys) {
        for (String k : keys) {
            if (!obj.has(k) || obj.get(k).isJsonNull() || !obj.get(k).isJsonPrimitive()) continue;
            var prim = obj.get(k).getAsJsonPrimitive();
            if (prim.isNumber()) {
                long val = prim.getAsLong();
                if (val > 10_000_000_000L) return val / 1000L; // ms -> s
                if (val > 1_000_000_000L) return val;          // unix seconds
            } else if (prim.isString()) {
                String text = prim.getAsString();
                try {
                    return Instant.parse(text).getEpochSecond();
                } catch (Exception ignored) {
                }
            }
        }
        return -1;
    }
}
