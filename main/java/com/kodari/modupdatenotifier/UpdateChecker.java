package com.kodari.modupdatenotifier;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

public final class UpdateChecker {
    public record Installed(String name, String version, Path file) {}
    public record Update(String name, String installed, String available, String source) {}
    public record Result(List<Update> updates, int errors, int unidentified, boolean curseEnabled) {}

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private static final String AGENT = "KodariModUpdateNotifier/1.0.0 (Minecraft NeoForge 1.21.1)";
    private static final Pattern GITHUB_URL = Pattern.compile("(?im)^\\s*displayURL\\s*=\\s*[\"']https://github\\.com/([a-zA-Z0-9_.-]+)/([a-zA-Z0-9_.-]+)(?:[/?#][^\"']*)?[\"']");

    public static Result check(List<Installed> mods, String key) {
        List<Update> updates = new ArrayList<>();
        Map<String, JsonArray> githubReleases = new HashMap<>();
        int errors = 0, unidentified = 0;
        for (Installed mod : mods) {
            if (!Files.isRegularFile(mod.file()) || !mod.file().toString().toLowerCase().endsWith(".jar")) continue;
            boolean found = false;
            try {
                byte[] bytes = Files.readAllBytes(mod.file());
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
                try {
                    JsonObject current = request("https://api.modrinth.com/v2/version_file/" + hash + "?algorithm=sha1", null, null);
                    if (current != null) {
                        found = true;
                        JsonObject latest = request("https://api.modrinth.com/v2/version_file/" + hash + "/update?algorithm=sha1", "{\"loaders\":[\"neoforge\"],\"game_versions\":[\"1.21.1\"]}", null);
                        if (latest != null && !text(current, "id").equals(text(latest, "id")) && newer(text(latest, "date_published"), text(current, "date_published"))) {
                            updates.add(new Update(mod.name(), mod.version(), text(latest, "version_number"), "Modrinth"));
                        }
                    }
                } catch (Exception e) { errors++; }
                if (!key.isBlank()) {
                    try {
                        long fingerprint = fingerprint(bytes);
                        JsonObject response = request("https://api.curseforge.com/v1/fingerprints/432", "{\"fingerprints\":[" + fingerprint + "]}", key);
                        if (response != null && response.has("data")) {
                            JsonArray matches = response.getAsJsonObject("data").getAsJsonArray("exactMatches");
                            if (matches != null && !matches.isEmpty()) {
                                found = true;
                                JsonObject current = matches.get(0).getAsJsonObject().getAsJsonObject("file");
                                int project = current.get("modId").getAsInt();
                                JsonObject files = request("https://api.curseforge.com/v1/mods/" + project + "/files?gameVersion=1.21.1&modLoaderType=6&pageSize=50", null, key);
                                JsonObject latest = null;
                                if (files != null && files.has("data")) {
                                    for (var element : files.getAsJsonArray("data")) {
                                        JsonObject file = element.getAsJsonObject();
                                        if (newer(text(file, "fileDate"), text(current, "fileDate")) && (latest == null || newer(text(file, "fileDate"), text(latest, "fileDate")))) latest = file;
                                    }
                                }
                                if (latest != null) updates.add(new Update(mod.name(), mod.version(), text(latest, "fileName"), "CurseForge"));
                            }
                        }
                    } catch (Exception e) { errors++; }
                }
                try {
                    String repository = githubRepository(mod.file());
                    if (repository != null) {
                        JsonArray releases;
                        if (githubReleases.containsKey(repository)) {
                            releases = githubReleases.get(repository);
                        } else {
                            releases = githubReleases(repository);
                            githubReleases.put(repository, releases);
                        }
                        if (releases != null) {
                            JsonObject current = null;
                            for (var element : releases) {
                                JsonObject release = element.getAsJsonObject();
                                if (sameVersion(text(release, "tag_name"), mod.version())) {
                                    current = release;
                                    break;
                                }
                            }
                            if (current != null) {
                                found = true;
                                JsonObject latest = null;
                                for (var element : releases) {
                                    JsonObject release = element.getAsJsonObject();
                                    if (release.has("draft") && release.get("draft").getAsBoolean()) continue;
                                    if (release.has("prerelease") && release.get("prerelease").getAsBoolean()) continue;
                                    if (compatibleAsset(release) && newer(text(release, "published_at"), text(current, "published_at"))
                                            && (latest == null || newer(text(release, "published_at"), text(latest, "published_at")))) latest = release;
                                }
                                if (latest != null) updates.add(new Update(mod.name(), mod.version(), text(latest, "tag_name"), "GitHub"));
                            }
                        }
                    }
                } catch (Exception e) { errors++; }
                if (!found) unidentified++;
            } catch (Exception e) { errors++; }
        }
        return new Result(List.copyOf(updates), errors, unidentified, !key.isBlank());
    }

    private static String githubRepository(Path jar) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var entry = zip.getEntry("META-INF/neoforge.mods.toml");
            if (entry == null || entry.getSize() > 1024 * 1024) return null;
            String metadata;
            try (var input = zip.getInputStream(entry)) {
                metadata = new String(input.readNBytes(1024 * 1024), java.nio.charset.StandardCharsets.UTF_8);
            }
            Matcher matcher = GITHUB_URL.matcher(metadata);
            if (!matcher.find()) return null;
            String owner = matcher.group(1), repo = matcher.group(2);
            if (repo.endsWith(".git")) repo = repo.substring(0, repo.length() - 4);
            if (owner.equals(".") || owner.equals("..") || repo.equals(".") || repo.equals("..") || repo.isEmpty()) return null;
            return owner + "/" + repo;
        }
    }

    private static JsonArray githubReleases(String repository) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + repository + "/releases?per_page=100"))
                .timeout(Duration.ofSeconds(15)).header("User-Agent", AGENT)
                .header("Accept", "application/vnd.github+json").GET().build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404) return null;
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw new IOException("GitHub HTTP " + response.statusCode());
        return JsonParser.parseString(response.body()).getAsJsonArray();
    }

    private static boolean sameVersion(String tag, String installed) {
        return tag.equals(installed) || (tag.startsWith("v") && tag.substring(1).equals(installed));
    }

    private static boolean compatibleAsset(JsonObject release) {
        if (!release.has("assets") || !release.get("assets").isJsonArray()) return false;
        for (var element : release.getAsJsonArray("assets")) {
            String name = text(element.getAsJsonObject(), "name").toLowerCase(Locale.ROOT);
            if (name.endsWith(".jar") && Pattern.compile("(?<![0-9])1\\.21\\.1(?![0-9])").matcher(name).find() && name.contains("neoforge")) return true;
        }
        return false;
    }

    private static JsonObject request(String url, String body, String key) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).header("User-Agent", AGENT).header("Accept", "application/json");
        if (key != null) builder.header("x-api-key", key);
        if (body == null) builder.GET();
        else builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        HttpResponse<String> response = HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404) return null;
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw new IOException("HTTP " + response.statusCode());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static String text(JsonObject object, String field) {
        return object.has(field) && !object.get(field).isJsonNull() ? object.get(field).getAsString() : "";
    }

    private static boolean newer(String a, String b) {
        try { return Instant.parse(a).isAfter(Instant.parse(b)); }
        catch (RuntimeException e) { return false; }
    }

    private static long fingerprint(byte[] input) {
        ByteArrayOutputStream filtered = new ByteArrayOutputStream(input.length);
        for (byte b : input) if (b != 9 && b != 10 && b != 13 && b != 32) filtered.write(b);
        byte[] data = filtered.toByteArray();
        int h = 1 ^ data.length, i = 0;
        while (i + 4 <= data.length) {
            int k = (data[i] & 255) | ((data[i + 1] & 255) << 8) | ((data[i + 2] & 255) << 16) | ((data[i + 3] & 255) << 24);
            k *= 0x5bd1e995;
            k ^= k >>> 24;
            k *= 0x5bd1e995;
            h = (h * 0x5bd1e995) ^ k;
            i += 4;
        }
        int remaining = data.length - i;
        if (remaining >= 3) h ^= (data[i + 2] & 255) << 16;
        if (remaining >= 2) h ^= (data[i + 1] & 255) << 8;
        if (remaining >= 1) { h ^= data[i] & 255; h *= 0x5bd1e995; }
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return Integer.toUnsignedLong(h);
    }
}