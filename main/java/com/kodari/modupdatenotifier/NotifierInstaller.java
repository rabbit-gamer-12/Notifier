package com.kodari.modupdatenotifier;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

public final class NotifierInstaller {
    private static final String REPOSITORY = "https://github.com/rabbit-gamer-12/Notifier/releases/download/";
    private static final long MAX_SIZE = 64L * 1024 * 1024;
    private static final Pattern VERSION_IN_NAME = Pattern.compile("(?<![0-9])1\\.21\\.1(?![0-9])");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    private NotifierInstaller() {}

    public static String schedule(Path installed, String version, Path modsDir, Path configDir) throws Exception {
        if (installed == null || !Files.isRegularFile(installed) || Files.isSymbolicLink(installed)) throw new IOException("Installed JAR not found");
        Path target = installed.toRealPath();
        if (!target.getParent().equals(modsDir.toRealPath()) || !target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IOException("Notifier must be a JAR directly in the mods folder");
        }
        validateJar(target, version);
        String originalHash = hash(target);
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.github.com/repos/rabbit-gamer-12/Notifier/releases?per_page=100"))
                .timeout(Duration.ofSeconds(20)).header("User-Agent", "ModUpdateNotifier/1.0")
                .header("Accept", "application/vnd.github+json").GET().build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("GitHub HTTP " + response.statusCode());
        JsonArray releases = JsonParser.parseString(response.body()).getAsJsonArray();
        JsonObject current = null;
        for (var element : releases) {
            JsonObject release = element.getAsJsonObject();
            if (sameVersion(text(release, "tag_name"), version)) { current = release; break; }
        }
        if (current == null) throw new IOException("Installed version has no matching GitHub release tag");
        Instant installedDate = Instant.parse(text(current, "published_at"));
        JsonObject latest = null;
        Instant latestDate = installedDate;
        for (var element : releases) {
            JsonObject release = element.getAsJsonObject();
            if (bool(release, "draft") || bool(release, "prerelease")) continue;
            String published = text(release, "published_at");
            if (published.isEmpty()) continue;
            Instant date = Instant.parse(published);
            if (date.isAfter(latestDate) && asset(release) != null) { latest = release; latestDate = date; }
        }
        if (latest == null) throw new IOException("No newer compatible stable release found");
        JsonObject selected = asset(latest);
        String url = text(selected, "browser_download_url");
        if (!url.startsWith(REPOSITORY)) throw new IOException("Invalid release download URL");
        long size = selected.has("size") ? selected.get("size").getAsLong() : -1;
        if (size <= 0 || size > MAX_SIZE) throw new IOException("Invalid release asset size");
        Path work = configDir.resolve("notifier-update").toAbsolutePath().normalize();
        Files.createDirectories(work);
        Path staged = Files.createTempFile(work, "download-", ".tmp");
        Path helper = null;
        try {
            HttpRequest download = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(2))
                    .header("User-Agent", "ModUpdateNotifier/1.0").GET().build();
            HttpResponse<java.io.InputStream> result = HTTP.send(download, HttpResponse.BodyHandlers.ofInputStream());
            try (var input = result.body(); var output = Files.newOutputStream(staged)) {
                if (result.statusCode() != 200) throw new IOException("Download HTTP " + result.statusCode());
                byte[] buffer = new byte[8192];
                long total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > size || total > MAX_SIZE) throw new IOException("Download exceeds expected size");
                    output.write(buffer, 0, count);
                }
                if (total != size) throw new IOException("Incomplete download");
            }
            String tag = text(latest, "tag_name");
            String releaseVersion = tag.startsWith("v") ? tag.substring(1) : tag;
            validateJar(staged, releaseVersion);
            helper = Files.createTempFile(work, "helper-", ".bin");
            Files.copy(target, helper, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            String executable = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win") ? "java.exe" : "java";
            Path java = Path.of(System.getProperty("java.home"), "bin", executable);
            new ProcessBuilder(java.toString(), "-cp", helper.toString(), "com.kodari.modupdatenotifier.UpdateReplacement",
                    Long.toString(ProcessHandle.current().pid()), target.toString(), staged.toString(), work.toString(), originalHash)
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(work.resolve("update.log").toFile())).start();
            return "Downloaded " + tag + "; close Minecraft to install.";
        } catch (Exception e) {
            Files.deleteIfExists(staged);
            if (helper != null) Files.deleteIfExists(helper);
            throw e;
        }
    }

    private static void validateJar(Path jar, String version) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var entry = zip.getEntry("META-INF/neoforge.mods.toml");
            if (entry == null || entry.getSize() > 1024 * 1024) throw new IOException("Missing or oversized mod metadata");
            String metadata;
            try (var in = zip.getInputStream(entry)) {
                byte[] data = in.readNBytes(1024 * 1024 + 1);
                if (data.length > 1024 * 1024) throw new IOException("Oversized mod metadata");
                metadata = new String(data, StandardCharsets.UTF_8);
            }
            var mods = Pattern.compile("(?m)^\\s*\\[\\[mods]]\\s*(?:#.*)?$").matcher(metadata);
            if (!mods.find() || mods.find()) throw new IOException("JAR must contain only Notifier");
            if (!Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"']modupdatenotifier[\"']\\s*(?:#.*)?$").matcher(metadata).find()
                    || !Pattern.compile("(?m)^\\s*version\\s*=\\s*[\"']" + Pattern.quote(version) + "[\"']\\s*(?:#.*)?$").matcher(metadata).find()) {
                throw new IOException("JAR mod ID or version does not match release");
            }
        }
    }

    private static JsonObject asset(JsonObject release) throws IOException {
        if (!release.has("assets") || !release.get("assets").isJsonArray()) return null;
        JsonObject match = null;
        for (var element : release.getAsJsonArray("assets")) {
            JsonObject asset = element.getAsJsonObject();
            String name = text(asset, "name").toLowerCase(Locale.ROOT);
            if (name.endsWith(".jar") && name.contains("neoforge") && VERSION_IN_NAME.matcher(name).find()) {
                if (match != null) throw new IOException("Release has multiple compatible JAR assets");
                match = asset;
            }
        }
        return match;
    }

    private static boolean sameVersion(String tag, String version) { return tag.equals(version) || tag.equals("v" + version); }
    private static boolean bool(JsonObject obj, String key) { return obj.has(key) && !obj.get(key).isJsonNull() && obj.get(key).getAsBoolean(); }
    private static String text(JsonObject obj, String key) { return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : ""; }
    private static String hash(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}