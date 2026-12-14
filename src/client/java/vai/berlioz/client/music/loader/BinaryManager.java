package vai.berlioz.client.music.loader;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Manages the yt-dlp, ffmpeg and Deno binaries in {@code <config>/berlioz/bin}: downloads them on demand, verifies
 * every download against a SHA-256 checksum, and refreshes yt-dlp daily. Deno is the JavaScript runtime yt-dlp
 * uses to solve YouTube's challenges; it is optional (yt-dlp runs without it, with fewer YouTube formats).
 * <p>
 * Security-critical class: parts of it were reviewed and improved with AI assistance (then double-checked).
 * The macOS code paths were generated and have not been tested on a real macOS machine.
 * <p>
 * All members are static; the resolved binary paths are process-wide.
 */
public class BinaryManager {

    /** Directory holding the downloaded binaries and the update stamp. */
    private static final Path BIN_DIR = FabricLoader.getInstance()
        .getConfigDir().resolve("berlioz").resolve("bin");

    /** Minimum delay between two yt-dlp refreshes, in milliseconds (1 day). */
    private static final long UPDATE_INTERVAL_MS = 86400000L;
    /** File storing the epoch-millisecond timestamp of the last successful yt-dlp refresh. */
    private static final Path UPDATE_STAMP = BIN_DIR.resolve("yt-dlp-last-update.txt");

    /** Name of the yt-dlp release asset installed, so a change of asset (Linux zip build to standalone) re-downloads. */
    private static final Path YTDLP_ASSET_FILE = BIN_DIR.resolve("yt-dlp-asset.txt");

    /** Pinned Deno version; bump it together with {@link #DENO_SHA256}. */
    private static final String DENO_VERSION = "2.9.9";
    private static final String DENO_BASE = "https://github.com/denoland/deno/releases/download/v" + DENO_VERSION + "/";
    /** SHA-256 of {@code deno-<target>.zip} for each supported target of {@link #DENO_VERSION}. */
    private static final Map<String, String> DENO_SHA256 = Map.of(
            "x86_64-pc-windows-msvc", "efdeb5d780faba02b4af2dddaaae6b360c188f97f0e43774df56e0240b7aeade",
            "x86_64-unknown-linux-gnu", "96d071a7efe3104f3aab665ea4cfd7be8268a9b0e1ecdb4648b0108da91dd909",
            "aarch64-unknown-linux-gnu", "038787cef2029b4c8260abfea17bbfd7b7af2d62e023d4d629d0006848c36df1",
            "x86_64-apple-darwin", "a9b39ef1fb1839eb3a5c37573f3967ce43be4ea0cc0592cacec7a924b2f9e6cb",
            "aarch64-apple-darwin", "09a92f9c78ae8f6215631156dd5585f038aa81f9e20d185d6f8a7dcfe925e17f");
    /** Version of the Deno installed, so a bump of {@link #DENO_VERSION} re-downloads. */
    private static final Path DENO_VERSION_FILE = BIN_DIR.resolve("deno-version.txt");

    /** Base URL of the latest yt-dlp release assets (binaries and SHA2-256SUMS). */
    private static final String YTDLP_BASE = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/";

    private static final String FFMPEG_WIN_URL =
            "https://github.com/GyanD/codexffmpeg/releases/download/8.1.1/ffmpeg-8.1.1-essentials_build.zip";
    private static final String FFMPEG_WIN_SHA256 =
            "6f58ce889f59c311410f7d2b18895b33c03456463486f3b1ebc93d97a0f54541";
    /** Pinned Linux ffmpeg archive (BtbN autobuild). */
    // BtbN only keeps month-end autobuilds (~2 years); mid-month daily builds are deleted within days.
    // Always pin a month-end tag, release branch build (n8.1.x) rather than master (N-xxxxx).
    private static final String FFMPEG_LIN_URL =
            "https://github.com/BtbN/FFmpeg-Builds/releases/download/autobuild-2026-09-30-13-08/ffmpeg-n8.1.3-9-g29e619e767-linux64-gpl-8.1.tar.xz";
    private static final String FFMPEG_LIN_SHA256 =
            "97ce978979194b5cf7e06a5e68020dbdaa7a4f3294c5452b6a1bc347100dbb79";
    /**
     * GitHub API listing of BtbN releases, used for the fallback when a pinned Windows/Linux URL is dead.
     * The fallback picks the newest build at least {@link #FALLBACK_MIN_AGE} old, so a malicious release
     * has had time to be caught and pulled.
     */
    private static final String BTBN_RELEASES_API =
            "https://api.github.com/repos/BtbN/FFmpeg-Builds/releases?per_page=100";
    /** Minimum age of a BtbN release for it to be eligible as fallback. */
    private static final Duration FALLBACK_MIN_AGE = Duration.ofDays(7);
    /** Required asset-name prefix of a fallback build (pins the ffmpeg release branch). */
    private static final String FALLBACK_PREFIX = "ffmpeg-n8.1";
    /** Required asset-name suffix of a Windows fallback build. */
    private static final String FALLBACK_WIN_SUFFIX = "-win64-gpl-8.1.zip";
    /** Required asset-name suffix of a Linux fallback build. */
    private static final String FALLBACK_LIN_SUFFIX = "-linux64-gpl-8.1.tar.xz";
    /** Pinned macOS ffmpeg archive. There is no fallback for macOS. */
    private static final String FFMPEG_MAC_URL =
            "https://evermeet.cx/ffmpeg/ffmpeg-8.1.2.zip";
    private static final String FFMPEG_MAC_SHA256 =
            "e91df72a1ee7c26606f90dd2dd4dcccc6a75140ff9ea6fdd50faae828b82ba69";


    /** Resolved yt-dlp executable, or null until {@link #ensureReady()} has run. */
    private static volatile Path ytdlpPath;
    /** Resolved ffmpeg executable, or null until {@link #ensureReady()} has run. */
    private static volatile Path ffmpegPath;
    /** Resolved Deno executable, or null when unavailable (not installed yet, unsupported platform or failed). */
    private static volatile Path denoPath;
    /** True after a failed Deno install in this session: not retried until {@link #forceReload()}. */
    private static volatile boolean denoFailed = false;

    /** Normalized OS name: {@code "windows"}, {@code "macos"} or {@code "linux"}. */
    private static final String OS = BinaryManager.getOs();
    /** Normalized CPU architecture: {@code "x86_64"}, {@code "aarch64"}, or the raw {@code os.arch} otherwise. */
    private static final String ARCH = BinaryManager.getArch();

    /**
     * Ensures yt-dlp and ffmpeg are present, downloading any missing one, then triggers the daily yt-dlp refresh.
     * Blocking (network and disk I/O): call from a worker thread. Synchronized, so concurrent callers wait for
     * the first download to finish.
     *
     * @throws Exception if a download, checksum verification or extraction fails
     */
    public static synchronized void ensureReady() throws Exception {
        Files.createDirectories(BIN_DIR);
        if (!BinaryManager.isValid(ytdlpPath)) ytdlpPath = BinaryManager.fetchYtdlp();
        if (!BinaryManager.isValid(ffmpegPath)) ffmpegPath = BinaryManager.fetchFfmpeg();
        if (!BinaryManager.isValid(denoPath) && !denoFailed) {
            try {
                denoPath = BinaryManager.fetchDeno();
            } catch (Exception e) {
                denoFailed = true;
                System.getLogger("Berlioz/Binary").log(System.Logger.Level.WARNING,
                    "Deno unavailable (" + e + "): yt-dlp runs without a JavaScript runtime.");
            }
        }
        BinaryManager.scheduleYtdlpUpdate(ytdlpPath);
    }

    /** Returns the Deno executable, or null when unavailable. */
    public static Path getDeno() { return denoPath; }

    /**
     * Returns the yt-dlp arguments selecting the mod's Deno as JavaScript runtime (so a Deno on the PATH is never
     * used), or an empty list when Deno is unavailable. To insert right after the yt-dlp executable.
     */
    public static List<String> ytdlpRuntimeArgs() {
        Path deno = denoPath;
        return deno == null ? List.of() : List.of("--js-runtimes", "deno:" + deno);
    }

    /** Returns the yt-dlp executable, or null if {@link #ensureReady()} has not completed yet. */
    public static Path getYtdlp()  { return ytdlpPath; }
    /** Returns the ffmpeg executable, or null if {@link #ensureReady()} has not completed yet. */
    public static Path getFfmpeg() { return ffmpegPath; }

    /**
     * Deletes both binaries and the update stamp, then downloads them again via {@link #ensureReady()}.
     * Blocking; call from a worker thread.
     */
    public static synchronized void forceReload() throws Exception {
        Files.deleteIfExists(BIN_DIR.resolve(OS.equals("windows") ? "yt-dlp.exe" : "yt-dlp"));
        Files.deleteIfExists(BIN_DIR.resolve(OS.equals("windows") ? "ffmpeg.exe" : "ffmpeg"));
        Files.deleteIfExists(BIN_DIR.resolve(OS.equals("windows") ? "deno.exe" : "deno"));
        Files.deleteIfExists(UPDATE_STAMP);
        Files.deleteIfExists(YTDLP_ASSET_FILE);
        Files.deleteIfExists(DENO_VERSION_FILE);
        ytdlpPath = null;
        ffmpegPath = null;
        denoPath = null;
        denoFailed = false;
        ensureReady();
    }

    /** Returns the yt-dlp binary, downloading and verifying it first if it is missing or empty. */
    private static Path fetchYtdlp() throws Exception {
        Path dest = BIN_DIR.resolve(OS.equals("windows") ? "yt-dlp.exe" : "yt-dlp");
        if (BinaryManager.isValid(dest) && BinaryManager.ytdlpAssetName().equals(BinaryManager.installedYtdlpAsset())) return dest;
        BinaryManager.downloadVerifiedYtdlp(dest);
        BinaryManager.makeExecutable(dest);
        if (OS.equals("macos"))
            BinaryManager.removeQuarantine(dest);
        return dest;
    }

    /** The yt-dlp asset name for this OS, as it appears in the release's SHA2-256SUMS list. */
    private static String ytdlpAssetName() {
        return switch (OS) {
            case "windows" -> "yt-dlp.exe";
            case "macos" -> "yt-dlp_macos";
            default -> switch (ARCH) {
                // Standalone builds bundle Python and yt-dlp-ejs (JS challenge scripts run by Deno)
                case "x86_64" -> "yt-dlp_linux";
                case "aarch64" -> "yt-dlp_linux_aarch64";
                default -> "yt-dlp";
            };
        };
    }

    /**
     * Returns the yt-dlp asset recorded as installed. Installs older than the record had the asset the mod used
     * then: the same as now except on Linux, where it was the zipimport build {@code yt-dlp}.
     */
    private static String installedYtdlpAsset() {
        try {
            if (Files.exists(YTDLP_ASSET_FILE)) return Files.readString(YTDLP_ASSET_FILE).trim();
        } catch (IOException ignored) { }
        return OS.equals("linux") ? "yt-dlp" : BinaryManager.ytdlpAssetName();
    }

    /**
     * Downloads the latest yt-dlp to a temp file, verifies it against the SHA-256 published in the
     * release's SHA2-256SUMS, then moves it into dest. The temp file is always cleaned up.
     *
     * @throws SecurityException if the checksum is missing or does not match
     */
    private static void downloadVerifiedYtdlp(Path dest) throws Exception {
        String filename = ytdlpAssetName();
        Path tmp = BIN_DIR.resolve(dest.getFileName() + ".tmp");
        Files.deleteIfExists(tmp);
        try {
            BinaryManager.download(YTDLP_BASE + filename, tmp);
            String expected = BinaryManager.fetchExpectedHash(YTDLP_BASE + "SHA2-256SUMS", filename);
            BinaryManager.verifySha256(tmp, expected);
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(YTDLP_ASSET_FILE, filename);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Returns the Deno executable, downloading the pinned {@link #DENO_VERSION} first if it is missing or another
     * version: the zip is verified against {@link #DENO_SHA256} before extraction.
     *
     * @return null on a platform without a Deno build
     * @throws SecurityException if the checksum does not match
     */
    private static Path fetchDeno() throws Exception {
        String target = BinaryManager.denoTarget();
        if (target == null) return null;
        Path dest = BIN_DIR.resolve(OS.equals("windows") ? "deno.exe" : "deno");
        if (BinaryManager.isValid(dest) && DENO_VERSION.equals(BinaryManager.installedDenoVersion())) return dest;

        Path tmp = BIN_DIR.resolve("deno-dl.tmp");
        Files.deleteIfExists(tmp);
        try {
            BinaryManager.download(DENO_BASE + "deno-" + target + ".zip", tmp);
            BinaryManager.verifySha256(tmp, DENO_SHA256.get(target));
            BinaryManager.extractZipEntry(tmp, OS.equals("windows") ? "deno.exe" : "deno", dest);
        } finally {
            Files.deleteIfExists(tmp);
        }
        BinaryManager.makeExecutable(dest);
        if (OS.equals("macos")) BinaryManager.removeQuarantine(dest);
        Files.writeString(DENO_VERSION_FILE, DENO_VERSION);
        return dest;
    }

    /** Returns the Deno release target of this platform, or null if Deno publishes no build for it. */
    private static String denoTarget() {
        return switch (OS + "/" + ARCH) {
            case "windows/x86_64" -> "x86_64-pc-windows-msvc";
            case "linux/x86_64" -> "x86_64-unknown-linux-gnu";
            case "linux/aarch64" -> "aarch64-unknown-linux-gnu";
            case "macos/x86_64" -> "x86_64-apple-darwin";
            case "macos/aarch64" -> "aarch64-apple-darwin";
            default -> null;
        };
    }

    /** Returns the installed Deno version from its record, or an empty string when unknown. */
    private static String installedDenoVersion() {
        try {
            return Files.exists(DENO_VERSION_FILE) ? Files.readString(DENO_VERSION_FILE).trim() : "";
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * Returns the ffmpeg binary, downloading it first if it is missing or empty: downloads the OS-specific
     * archive, verifies its hash, then extracts only the ffmpeg executable.
     */
    private static Path fetchFfmpeg() throws Exception {
        Path dest = BIN_DIR.resolve(OS.equals("windows") ? "ffmpeg.exe" : "ffmpeg");
        if (BinaryManager.isValid(dest)) return dest;

        Path tmp = BIN_DIR.resolve("ffmpeg-dl.tmp");
        Files.deleteIfExists(tmp); // remove leftovers of a failed download
        switch (OS) {
            // Each archive is verified against its hash before extraction
            case "windows" -> {
                BinaryManager.downloadPinnedOrFallback(FFMPEG_WIN_URL, FFMPEG_WIN_SHA256, FALLBACK_WIN_SUFFIX, tmp);
                BinaryManager.extractZipEntry(tmp, "bin/ffmpeg.exe", dest);
            }
            case "macos" -> {
                BinaryManager.download(FFMPEG_MAC_URL, tmp);
                BinaryManager.verifyArchive(tmp, FFMPEG_MAC_SHA256);
                BinaryManager.extractZipEntry(tmp, "ffmpeg", dest);
            }
            default -> {
                BinaryManager.downloadPinnedOrFallback(FFMPEG_LIN_URL, FFMPEG_LIN_SHA256, FALLBACK_LIN_SUFFIX, tmp);
                BinaryManager.extractTarXz(tmp, dest);
            }
        }

        Files.deleteIfExists(tmp);
        BinaryManager.makeExecutable(dest);
        if (OS.equals("macos")) BinaryManager.removeQuarantine(dest);
        return dest;
    }

    /**
     * Downloads the pinned archive and verifies it against its pinned hash. Only when the pinned link
     * is dead (I/O error, typically a 404) does it fall back to a recent BtbN build. A hash mismatch on
     * the pinned file is never a reason to fall back: it may mean tampering, so it propagates.
     */
    private static void downloadPinnedOrFallback(String url, String sha256, String assetSuffix, Path dest)
            throws Exception {
        try {
            BinaryManager.download(url, dest);
        } catch (IOException pinnedError) {
            System.getLogger("Berlioz/Binary").log(System.Logger.Level.WARNING,
                "Pinned ffmpeg URL unavailable (" + pinnedError + "), falling back to a BtbN build at least "
                    + FALLBACK_MIN_AGE.toDays() + " days old. Please update the pinned URL.");
            try {
                BinaryManager.downloadFallback(assetSuffix, dest);
            } catch (Exception fallbackError) {
                fallbackError.addSuppressed(pinnedError);
                throw fallbackError;
            }
            return;
        }
        BinaryManager.verifyArchive(dest, sha256);
    }

    /**
     * Picks the newest BtbN release published at least {@link #FALLBACK_MIN_AGE} ago (ignoring the rolling
     * "latest" tag) that has a matching asset and a checksums.sha256, downloads it to dest and verifies it
     * against that checksum.
     *
     * @param assetSuffix required suffix of the asset name (OS-specific)
     * @throws IOException if no eligible release exists
     * @throws SecurityException if the checksum is missing or does not match
     */
    private static void downloadFallback(String assetSuffix, Path dest) throws Exception {
        JsonArray releases = JsonParser.parseString(BinaryManager.downloadString(BTBN_RELEASES_API))
                .getAsJsonArray();
        Instant cutoff = Instant.now().minus(FALLBACK_MIN_AGE);
        Instant bestDate = null;
        String assetUrl = null;
        String assetName = null;
        String sumsUrl = null;
        for (JsonElement releaseElement : releases) {
            JsonObject release = releaseElement.getAsJsonObject();
            // "latest" is rebuilt in place every day, so its date says nothing about its content's age
            if ("latest".equals(release.get("tag_name").getAsString())) continue;
            if (!release.has("published_at") || release.get("published_at").isJsonNull()) continue;
            Instant published = Instant.parse(release.get("published_at").getAsString());
            if (published.isAfter(cutoff)) continue;
            if (bestDate != null && !published.isAfter(bestDate)) continue;

            String foundUrl = null;
            String foundName = null;
            String foundSums = null;
            for (JsonElement assetElement : release.getAsJsonArray("assets")) {
                JsonObject asset = assetElement.getAsJsonObject();
                String name = asset.get("name").getAsString();
                String url = asset.get("browser_download_url").getAsString();
                if (name.equals("checksums.sha256")) {
                    foundSums = url;
                } else if (name.startsWith(FALLBACK_PREFIX) && name.endsWith(assetSuffix)) {
                    foundUrl = url;
                    foundName = name;
                }
            }
            if (foundUrl != null && foundSums != null) {
                bestDate = published;
                assetUrl = foundUrl;
                assetName = foundName;
                sumsUrl = foundSums;
            }
        }
        if (assetUrl == null) {
            throw new IOException("No BtbN fallback build matching *" + assetSuffix + " older than "
                + FALLBACK_MIN_AGE.toDays() + " days");
        }
        String expected = BinaryManager.fetchExpectedHash(sumsUrl, assetName);
        BinaryManager.download(assetUrl, dest);
        BinaryManager.verifySha256(dest, expected);
        System.getLogger("Berlioz/Binary").log(System.Logger.Level.INFO,
            "ffmpeg installed from fallback " + assetName + " (published " + bestDate + ")");
    }

    /**
     * Extracts the first non-directory zip entry whose name equals suffix or ends with "/" + suffix into dest,
     * overwriting it.
     *
     * @throws Exception if no such entry exists
     */
    private static void extractZipEntry(Path zip, String suffix, Path dest) throws Exception {
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zip))) {
            for (ZipEntry e; (e = zis.getNextEntry()) != null; ) {
                String name = e.getName();
                if (!e.isDirectory() && (name.equals(suffix) || name.endsWith("/" + suffix))) {
                    Files.copy(zis, dest, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
            }
        }
        throw new Exception("Entry not found : " + suffix);
    }

    /**
     * Extracts bin/ffmpeg from a .tar.xz archive into dest by streaming the output of the system tar
     * (GNU tar on Linux), since Java has no built-in XZ support.
     *
     * @throws Exception if tar exits non-zero or the result is empty
     */
    private static void extractTarXz(Path tarXz, Path dest) throws Exception {
        Process proc = new ProcessBuilder(
            "tar", "-xJOf", tarXz.toString(), "--wildcards", "--no-anchored", "*/bin/ffmpeg"
        ).redirectErrorStream(true).start();
        try (InputStream in = proc.getInputStream()) {
            Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
        }
        int exit = proc.waitFor();
        if (exit != 0 || !BinaryManager.isValid(dest))
            throw new Exception("tar extraction of ffmpeg failed (exit " + exit + ")");
    }

    /** Downloads url to dest (overwriting), following redirects. Timeouts: 15 s connect, 60 s read. */
    private static void download(String url, Path dest) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        try (InputStream in = conn.getInputStream()) {
            Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            conn.disconnect();
        }
    }

    /** Downloads url as a UTF-8 string, following redirects. Timeouts: 15 s connect, 30 s read. */
    private static String downloadString(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        try (InputStream in = conn.getInputStream()) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    /**
     * Checks the file's SHA-256 against expectedHex (case-insensitive). On mismatch, deletes the file.
     *
     * @throws SecurityException on mismatch
     */
    private static void verifySha256(Path file, String expectedHex) throws Exception {
        String actual = BinaryManager.sha256Hex(file);
        if (!actual.equalsIgnoreCase(expectedHex)) {
            Files.deleteIfExists(file);
            throw new SecurityException("Checksum mismatch for " + file.getFileName()
                + " (expected " + expectedHex + ", got " + actual + ")");
        }
    }

    private static String sha256Hex(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) != -1) md.update(buf, 0, r);
        }
        return HexFormat.of().formatHex(md.digest());
    }

    /**
     * Downloads a SHA2-256SUMS-format list ("hash  filename" per line) and returns filename's SHA-256.
     *
     * @throws SecurityException if filename is not listed
     */
    private static String fetchExpectedHash(String sumsUrl, String filename) throws Exception {
        String sums = BinaryManager.downloadString(sumsUrl);
        for (String line : sums.split("\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 2 && parts[1].equals(filename)) {
                return parts[0];
            }
        }
        throw new SecurityException("No checksum for " + filename + " in " + sumsUrl);
    }

    /**
     * Verifies the downloaded ffmpeg archive against its pinned SHA-256. When the pinned hash is
     * blank (no hash filled in for this OS yet), logs a security warning and continues unverified
     * rather than blocking the installation.
     */
    private static void verifyArchive(Path archive, String expectedHash) throws Exception {
        if (expectedHash.isBlank()) {
            System.getLogger("Berlioz/Binary").log(System.Logger.Level.WARNING,
                "ffmpeg installed WITHOUT checksum verification on this OS (no pinned hash set).");
            return;
        }
        BinaryManager.verifySha256(archive, expectedHash);
    }

    /**
     * Starts a verified re-download of yt-dlp on a daemon thread ("yt-dlp-update") if the last refresh is older
     * than {@link #UPDATE_INTERVAL_MS} or unknown, then rewrites the stamp. Returns immediately; failures
     * in the background thread are silently ignored (the stamp is then not updated, so it retries next time).
     * The running binary is replaced in place while it may be in use.
     */
    private static void scheduleYtdlpUpdate(Path ytdlp) {
        try {
            long lastUpdate = Files.exists(UPDATE_STAMP) ? Long.parseLong(Files.readString(UPDATE_STAMP).trim()) : 0L;
            if (System.currentTimeMillis() - lastUpdate < UPDATE_INTERVAL_MS) return;
        } catch (Exception ignored) {}

        Thread t = new Thread(() -> {
            try {
                BinaryManager.downloadVerifiedYtdlp(ytdlp);
                BinaryManager.makeExecutable(ytdlp);
                if (OS.equals("macos")) BinaryManager.removeQuarantine(ytdlp);
                Files.writeString(UPDATE_STAMP, String.valueOf(System.currentTimeMillis()));
            } catch (Exception ignored) { }
        }, "yt-dlp-update");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Marks file as executable. No-op on Windows; on POSIX adds the execute bit
     * (owner/group/others), falling back to File.setExecutable.
     */
    private static void makeExecutable(Path file) throws IOException {
        if (OS.equals("windows")) return;
        try {
            Set<PosixFilePermission> perms = new HashSet<>(Files.getPosixFilePermissions(file));
            perms.add(PosixFilePermission.OWNER_EXECUTE);
            perms.add(PosixFilePermission.GROUP_EXECUTE);
            perms.add(PosixFilePermission.OTHERS_EXECUTE);
            Files.setPosixFilePermissions(file, perms);
        } catch (UnsupportedOperationException e) {
            if (!file.toFile().setExecutable(true, false)) {
                throw new IOException("Failed to make executable: " + file);
            }
        }
    }

    /** Best-effort removal of the macOS quarantine attribute (missing attr is fine). */
    private static void removeQuarantine(Path file) {
        try {
            new ProcessBuilder("xattr", "-d", "com.apple.quarantine", file.toString())
                .redirectErrorStream(true).start().waitFor();
        } catch (Exception ignored) {}
    }

    /** Returns true if p is non-null, exists and is not empty. */
    private static boolean isValid(Path p) {
        try { return p != null && Files.exists(p) && Files.size(p) > 0; }
        catch (IOException e) { return false; }
    }

    private static String getArch() {
        String a = System.getProperty("os.arch").toLowerCase();
        if (a.equals("amd64") || a.equals("x86_64")) return "x86_64";
        if (a.equals("aarch64") || a.equals("arm64")) return "aarch64";
        return a;
    }

    private static String getOs() {
        String n = System.getProperty("os.name").toLowerCase();
        if (n.contains("win")) return "windows";
        if (n.contains("mac")) return "macos";
        return "linux";
    }
}
