package ru.chillmine.ai;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Cloudflare Workers AI client with per-owner persistent conversation history. */
final class AiClient {
    private static final int MAX_TURNS = 16;
    private final ChillMineAI plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Map<UUID, List<Turn>> history = new ConcurrentHashMap<>();
    private final File historyFile;

    AiClient(ChillMineAI plugin) {
        this.plugin = plugin;
        this.historyFile = new File(plugin.getDataFolder(), "conversations.yml");
        loadHistory();
    }

    void ask(UUID playerId, String playerName, String message, Consumer<String> callback) {
        if (!plugin.getConfig().getBoolean("ai.enabled", true)) {
            callback.accept("Мяу! ИИ пока выключен.");
            return;
        }
        String account = plugin.getConfig().getString("ai.account-id", "");
        String token = plugin.getConfig().getString("ai.api-token", "");
        if (account == null || token == null || account.isBlank() || token.isBlank()
                || account.startsWith("ВСТАВЬ") || token.startsWith("ВСТАВЬ")) {
            callback.accept("Мяу! Хозяин ещё не настроил мой Cloudflare API.");
            return;
        }

        List<Turn> turns = history.computeIfAbsent(playerId, ignored -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (turns) {
            turns.add(new Turn("user", "Игрок " + playerName + ": " + message));
            trim(turns);
        }

        String model = plugin.getConfig().getString("ai.model", "@cf/google/gemma-4-26b-a4b-it");
        String endpointTemplate = plugin.getConfig().getString("ai.endpoint", "https://api.cloudflare.com/client/v4/accounts/{account_id}/ai/run/{model}");
        String endpoint = endpointTemplate.replace("{account_id}", account).replace("{model}", model);
        StringBuilder messages = new StringBuilder("[{").append("\"role\":\"system\",\"content\":\"")
                .append(escape(plugin.getConfig().getString("ai.system-prompt", "Ты Мурзик, дружелюбный кот-компаньон. Отвечай по-русски.")))
                .append("\"}");
        synchronized (turns) {
            for (Turn turn : turns) {
                messages.append(",{\"role\":\"").append(turn.role).append("\",\"content\":\"")
                        .append(escape(turn.content)).append("\"}");
            }
        }
        messages.append("]");
        String body = "{\"messages\":" + messages + ",\"max_tokens\":180,\"temperature\":0.85}";
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(Math.max(5, plugin.getConfig().getInt("ai.timeout-seconds", 25))))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
        } catch (IllegalArgumentException ex) {
            callback.accept("Мяу... В настройках API указан неправильный адрес.");
            return;
        }

        http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) -> {
            String answer;
            if (error != null) {
                answer = "Мяу... Не получилось связаться с ИИ. Попробуй позже.";
                plugin.getLogger().warning("Ошибка запроса Cloudflare AI: " + error.getClass().getSimpleName());
            } else if (response.statusCode() < 200 || response.statusCode() >= 300) {
                plugin.getLogger().warning("Cloudflare AI вернул HTTP " + response.statusCode());
                answer = "Мяу... У меня сейчас проблемы с облаком.";
            } else {
                answer = extractResponse(response.body());
            }
            if (answer == null || answer.isBlank()) answer = "Мур! Я задумался и потерял мысль.";
            String finalAnswer = answer.length() > 240 ? answer.substring(0, 240) : answer;
            Bukkit.getScheduler().runTask(plugin, () -> {
                synchronized (turns) {
                    turns.add(new Turn("assistant", finalAnswer));
                    trim(turns);
                }
                saveHistory();
                callback.accept(finalAnswer);
            });
        });
    }

    void forget(UUID playerId) {
        history.remove(playerId);
        saveHistory();
    }

    private void trim(List<Turn> turns) {
        while (turns.size() > MAX_TURNS) turns.remove(0);
    }

    private void loadHistory() {
        if (!historyFile.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(historyFile);
        for (String key : yaml.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                List<Turn> turns = Collections.synchronizedList(new ArrayList<>());
                for (Map<?, ?> row : yaml.getMapList(key)) {
                    Object role = row.get("role");
                    Object content = row.get("content");
                    if (role instanceof String && content instanceof String
                            && (role.equals("user") || role.equals("assistant"))) {
                        turns.add(new Turn((String) role, (String) content));
                    }
                }
                trim(turns);
                if (!turns.isEmpty()) history.put(uuid, turns);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private synchronized void saveHistory() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, List<Turn>> entry : history.entrySet()) {
            List<Map<String, String>> rows = new ArrayList<>();
            List<Turn> turns = entry.getValue();
            synchronized (turns) {
                for (Turn turn : turns) {
                    Map<String, String> row = new LinkedHashMap<>();
                    row.put("role", turn.role);
                    row.put("content", turn.content);
                    rows.add(row);
                }
            }
            yaml.set(entry.getKey().toString(), rows);
        }
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(historyFile);
        } catch (IOException ex) {
            plugin.getLogger().severe("Не удалось сохранить память Мурзика: " + ex.getMessage());
        }
    }

    private String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    // Extracts the JSON string at result.response, including escaped quotes and unicode escapes.
    private String extractResponse(String json) {
        int resultIndex = json.indexOf("\"result\"");
        int markerIndex = json.indexOf("\"response\"", resultIndex >= 0 ? resultIndex : 0);
        if (markerIndex < 0) return null;
        int colon = json.indexOf(':', markerIndex + 10);
        if (colon < 0) return null;
        int start = json.indexOf('"', colon + 1);
        if (start < 0) return null;
        StringBuilder out = new StringBuilder();
        for (int i = start + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"') return out.toString();
            if (c != '\\') { out.append(c); continue; }
            if (++i >= json.length()) return null;
            char escaped = json.charAt(i);
            switch (escaped) {
                case '"', '\\', '/' -> out.append(escaped);
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'u' -> {
                    if (i + 4 >= json.length()) return null;
                    try { out.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16)); }
                    catch (NumberFormatException ex) { return null; }
                    i += 4;
                }
                default -> out.append(escaped);
            }
        }
        return null;
    }

    private static final class Turn {
        private final String role;
        private final String content;
        private Turn(String role, String content) { this.role = role; this.content = content; }
    }
}
