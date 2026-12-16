package com.test.backend.service;

import com.test.backend.config.R2Properties;
import com.test.backend.utils.SigV4Presigner;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Lets admin upload a song straight from the browser to Cloudflare R2: the server checks the
 * file and hands out a short-lived upload URL for one new file in the bucket: party songs go in
 * party/, every other song in bgms/. The file itself never passes through this server.
 * The file keeps its own name (cleaned the way the bucket's files are named: "Aashiqui 2.mp3"
 * becomes bgms/aashiqui-2.mp3). An existing file is never overwritten: that name is refused.
 * The song's name on the site is separate (admin's Name field) and never reaches R2.
 */
@Service
public class R2UploadService {

    public static final long MAX_SONG_BYTES = 50L * 1024 * 1024;
    static final Duration UPLOAD_WINDOW = Duration.ofMinutes(10);
    static final Set<String> SONG_EXTENSIONS = Set.of("mp3", "m4a", "aac", "wav", "ogg", "oga", "opus", "flac");
    /** Party songs go in party/; bgm and cover songs in bgms/. */
    static String folderFor(String type) {
        return "party".equalsIgnoreCase(type == null ? "" : type.trim()) ? "party" : "bgms";
    }
    static final Duration CHECK_TIMEOUT = Duration.ofSeconds(10);

    public record UploadTicket(String uploadUrl, String publicUrl, String key) {
    }

    /** Answers "does R2 already have this key?": true, false, or throws when R2 can't be asked. */
    interface ObjectChecker {
        boolean exists(String key) throws Exception;
    }

    /** Copies and deletes objects in the bucket (to move a song into its type's folder). */
    interface ObjectMover {
        void copy(String fromKey, String toKey) throws Exception;

        void delete(String key) throws Exception;
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(R2UploadService.class);
    /** The folders this app sorts songs into; files anywhere else are left where they are. */
    static final Set<String> SONG_FOLDERS = Set.of("bgms", "party");

    private final R2Properties r2;
    private final Clock clock;
    private final ObjectChecker checker;
    private final ObjectMover mover;

    @org.springframework.beans.factory.annotation.Autowired
    public R2UploadService(R2Properties r2) {
        this.r2 = r2;
        this.clock = Clock.systemUTC();
        this.checker = this::existsInR2;
        this.mover = new ObjectMover() {
            public void copy(String fromKey, String toKey) throws Exception {
                copyInR2(fromKey, toKey);
            }

            public void delete(String key) throws Exception {
                deleteInR2(key);
            }
        };
    }

    R2UploadService(R2Properties r2, Clock clock, ObjectChecker checker) {
        this(r2, clock, checker, null);
    }

    R2UploadService(R2Properties r2, Clock clock, ObjectChecker checker, ObjectMover mover) {
        this.r2 = r2;
        this.clock = clock;
        this.checker = checker;
        this.mover = mover;
    }

    /**
     * Makes sure a song's file sits in its type's folder (party/ for party songs, bgms/ for the
     * rest), e.g. when it was uploaded as bgm and then saved as party. If not, the file is copied
     * there (renamed -2, -3… if that name is taken) and the new public URL is returned; the old
     * file is left for {@link #deleteQuietly} once nothing uses it. Links that aren't to this
     * bucket's bgms/ or party/ folders come back unchanged.
     */
    public String placeInFolder(String url, String type) {
        String key = keyOf(url);
        if (key == null) return url;
        int slash = key.indexOf('/');
        String folder = key.substring(0, slash);
        String want = folderFor(type);
        if (!SONG_FOLDERS.contains(folder) || folder.equals(want)) return url;

        String fileName = key.substring(slash + 1);
        int dot = fileName.lastIndexOf('.');
        String base = dot < 0 ? fileName : fileName.substring(0, dot);
        String extension = dot < 0 ? "" : fileName.substring(dot);
        try {
            String target = want + "/" + fileName;
            for (int n = 2; checker.exists(target); n++) {
                if (n > 50) throw new IllegalStateException("no free name for " + fileName);
                target = want + "/" + base + "-" + n + extension;
            }
            mover.copy(key, target);
            return r2.publicUrl() + "/" + target;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Couldn't move " + key + " into " + want + "/ in R2, so nothing was saved. Try again.");
        }
    }

    /** Deletes a file of this bucket by its public URL; a failure is only logged. */
    public void deleteQuietly(String url) {
        String key = keyOf(url);
        if (key == null) return;
        try {
            mover.delete(key);
        } catch (Exception e) {
            log.warn("Couldn't delete {} from R2: {}", key, e.getMessage());
        }
    }

    /** "https://pub….r2.dev/bgms/a%20b.mp3" → "bgms/a b.mp3"; null if not a file in a folder of this bucket. */
    String keyOf(String url) {
        if (!r2.isConfigured() || url == null) return null;
        String prefix = r2.publicUrl() + "/";
        String trimmed = url.trim();
        if (!trimmed.startsWith(prefix)) return null;
        String raw = trimmed.substring(prefix.length()).replaceAll("[?#].*$", "");
        String key;
        try {
            // Undo %20 and the like ("+" stays a plus, as in the bucket's own names).
            key = java.net.URLDecoder.decode(raw.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            key = raw;
        }
        int slash = key.indexOf('/');
        return slash > 0 && slash < key.length() - 1 ? key : null;
    }

    public boolean isConfigured() {
        return r2.isConfigured();
    }

    public UploadTicket createSongUpload(String fileName, long size, String type) {
        if (!r2.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Uploads aren't set up: the R2_* settings are missing.");
        }
        String name = fileName == null ? "" : fileName.trim();
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!SONG_EXTENSIONS.contains(extension)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pick an audio file (" + String.join(", ", SONG_EXTENSIONS.stream().sorted().toList()) + ").");
        }
        if (size <= 0 || size > MAX_SONG_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Songs can be up to 50 MB.");
        }

        String key = folderFor(type) + "/" + slug(name.substring(0, dot)) + "." + extension;
        boolean taken;
        try {
            taken = checker.exists(key);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Couldn't check R2 for an existing " + key + ". Try again.");
        }
        if (taken) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    key + " already exists in R2, so it wasn't replaced. Rename the file and upload again, or use the existing link: "
                            + r2.publicUrl() + "/" + key);
        }

        Instant now = clock.instant();
        String uploadUrl = SigV4Presigner.presign(
                "PUT", r2.host(), "/" + r2.bucket() + "/" + key,
                // Signed, so the upload must be exactly this many bytes.
                Map.of("content-length", Long.toString(size)),
                "auto", "s3", r2.accessKeyId(), r2.secretAccessKey(), now, UPLOAD_WINDOW);
        return new UploadTicket(uploadUrl, r2.publicUrl() + "/" + key, key);
    }

    /**
     * Replacing a saved song's audio: an upload URL that overwrites that song's own file (same
     * name, same folder, same link). Only files in this bucket's bgms/ or party/ folders, and
     * only with the same extension, so the link keeps working as the same kind of file.
     */
    public UploadTicket createSongReplace(String existingUrl, String fileName, long size) {
        if (!r2.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Uploads aren't set up: the R2_* settings are missing.");
        }
        String key = keyOf(existingUrl);
        if (key == null || !SONG_FOLDERS.contains(key.substring(0, key.indexOf('/')))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "This song's file isn't in the bucket's bgms/ or party/ folder, so it can't be replaced here. Upload a new file instead.");
        }
        String name = fileName == null ? "" : fileName.trim();
        String newExtension = name.lastIndexOf('.') < 0 ? "" : name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String oldExtension = key.lastIndexOf('.') < 0 ? "" : key.substring(key.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!newExtension.equals(oldExtension)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "The current file is ." + oldExtension + ", so the replacement must be ." + oldExtension
                            + " too (a cut is always .mp3). Or upload it as a new file.");
        }
        if (size <= 0 || size > MAX_SONG_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Songs can be up to 50 MB.");
        }
        String uploadUrl = SigV4Presigner.presign(
                "PUT", r2.host(), "/" + r2.bucket() + "/" + key,
                Map.of("content-length", Long.toString(size)),
                "auto", "s3", r2.accessKeyId(), r2.secretAccessKey(), clock.instant(), UPLOAD_WINDOW);
        return new UploadTicket(uploadUrl, r2.publicUrl() + "/" + encodeKey(key), key);
    }

    /** A signed HEAD request: 200 means the key exists, 404 means it's free. */
    private boolean existsInR2(String key) throws Exception {
        String url = SigV4Presigner.presign("HEAD", r2.host(), "/" + r2.bucket() + "/" + key, Map.of(),
                "auto", "s3", r2.accessKeyId(), r2.secretAccessKey(), clock.instant(), Duration.ofMinutes(1));
        HttpResponse<Void> response = HttpClient.newBuilder().connectTimeout(CHECK_TIMEOUT).build().send(
                HttpRequest.newBuilder(URI.create(url)).timeout(CHECK_TIMEOUT).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() == 200) return true;
        if (response.statusCode() == 404) return false;
        throw new IllegalStateException("R2 answered " + response.statusCode());
    }

    /** Server-side copy (no download): a signed PUT with x-amz-copy-source. */
    private void copyInR2(String fromKey, String toKey) throws Exception {
        String source = "/" + r2.bucket() + "/" + encodeKey(fromKey);
        String url = SigV4Presigner.presign("PUT", r2.host(), "/" + r2.bucket() + "/" + toKey,
                Map.of("x-amz-copy-source", source),
                "auto", "s3", r2.accessKeyId(), r2.secretAccessKey(), clock.instant(), Duration.ofMinutes(1));
        HttpResponse<String> response = HttpClient.newBuilder().connectTimeout(CHECK_TIMEOUT).build().send(
                HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
                        .header("x-amz-copy-source", source)
                        .PUT(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("R2 copy answered " + response.statusCode());
        }
    }

    private void deleteInR2(String key) throws Exception {
        String url = SigV4Presigner.presign("DELETE", r2.host(), "/" + r2.bucket() + "/" + key, Map.of(),
                "auto", "s3", r2.accessKeyId(), r2.secretAccessKey(), clock.instant(), Duration.ofMinutes(1));
        HttpResponse<Void> response = HttpClient.newBuilder().connectTimeout(CHECK_TIMEOUT).build().send(
                HttpRequest.newBuilder(URI.create(url)).timeout(CHECK_TIMEOUT).DELETE().build(),
                HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() != 204 && response.statusCode() != 200) {
            throw new IllegalStateException("R2 delete answered " + response.statusCode());
        }
    }

    /** Each path segment percent-encoded, "/" kept (for x-amz-copy-source). */
    static String encodeKey(String key) {
        return java.util.Arrays.stream(key.split("/", -1))
                .map(part -> java.net.URLEncoder.encode(part, java.nio.charset.StandardCharsets.UTF_8)
                        .replace("+", "%20").replace("*", "%2A").replace("%7E", "~"))
                .collect(java.util.stream.Collectors.joining("/"));
    }

    static String slug(String text) {
        return slug(text, "song");
    }

    /** "My Song (1)" → "my-song-1"; the fallback when nothing usable is left. */
    static String slug(String text, String fallback) {
        String slug = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (slug.length() > 60) slug = slug.substring(0, 60).replaceAll("-+$", "");
        return slug.isEmpty() ? fallback : slug;
    }
}
