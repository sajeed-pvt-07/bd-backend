package com.test.backend.service;

import com.test.backend.config.R2Properties;
import com.test.backend.utils.SigV4Presigner;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Admin image uploads (letter photos, DP eras, gift pictures) straight from the browser to the
 * images bucket, the same way songs go to theirs. Only the greetings/, dp-eras/ and gifts/
 * folders are ever written or deleted: the profile pictures in profile-dps/ (and anything else
 * in the bucket) are never touched by the site.
 */
@Service
public class ImageUploadService {

    public static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;
    static final Set<String> FOLDERS = Set.of("greetings", "dp-eras", "gifts");
    static final Set<String> EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");
    static final Duration TIMEOUT = Duration.ofSeconds(10);

    interface ObjectStore {
        boolean exists(String key) throws Exception;

        void delete(String key) throws Exception;
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ImageUploadService.class);

    private final R2Properties r2;
    private final Clock clock;
    private final ObjectStore store;

    @Autowired
    public ImageUploadService(R2Properties r2) {
        this.r2 = r2;
        this.clock = Clock.systemUTC();
        this.store = new ObjectStore() {
            public boolean exists(String key) throws Exception {
                int status = send("HEAD", key);
                if (status == 200) return true;
                if (status == 404) return false;
                throw new IllegalStateException("R2 answered " + status);
            }

            public void delete(String key) throws Exception {
                int status = send("DELETE", key);
                if (status != 204 && status != 200) throw new IllegalStateException("R2 delete answered " + status);
            }
        };
    }

    ImageUploadService(R2Properties r2, Clock clock, ObjectStore store) {
        this.r2 = r2;
        this.clock = clock;
        this.store = store;
    }

    public boolean isConfigured() {
        return r2.isImagesConfigured();
    }

    /** A one-time upload URL for a new image in one of the image folders; never overwrites. */
    public R2UploadService.UploadTicket createImageUpload(String fileName, long size, String folder) {
        if (!r2.isImagesConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Image uploads aren't set up: R2_IMAGES_BUCKET / R2_IMAGES_PUBLIC_URL are missing.");
        }
        String dir = folder == null ? "" : folder.trim().toLowerCase(Locale.ROOT);
        if (!FOLDERS.contains(dir)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Images can only go in " + String.join(", ", FOLDERS.stream().sorted().toList()) + ".");
        }
        String name = fileName == null ? "" : fileName.trim();
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!EXTENSIONS.contains(extension)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pick an image (jpg, png or webp).");
        }
        if (size <= 0 || size > MAX_IMAGE_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Images can be up to 10 MB.");
        }
        String base = R2UploadService.slug(name.substring(0, dot), "image");
        String key = dir + "/" + base + "." + extension;
        try {
            for (int n = 2; store.exists(key); n++) {
                if (n > 200) throw new IllegalStateException("no free name");
                key = dir + "/" + base + "-" + n + "." + extension;
            }
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Couldn't check R2 for a free name. Try again.");
        }
        String uploadUrl = SigV4Presigner.presign("PUT", r2.host(), "/" + r2.imagesBucket() + "/" + key,
                Map.of("content-length", Long.toString(size)),
                "auto", "s3", r2.accessKeyId(), r2.secretAccessKey(), clock.instant(), R2UploadService.UPLOAD_WINDOW);
        return new R2UploadService.UploadTicket(uploadUrl, r2.imagesPublicUrl() + "/" + key, key);
    }

    /** Deletes an image by its public URL, only if it's in one of the image folders. Failures are logged. */
    public void deleteQuietly(String url) {
        String key = keyOf(url);
        if (key == null) return;
        try {
            store.delete(key);
        } catch (Exception e) {
            log.warn("Couldn't delete {} from R2: {}", key, e.getMessage());
        }
    }

    /** The key of an image in greetings/, dp-eras/ or gifts/ of the images bucket; null otherwise. */
    String keyOf(String url) {
        if (!r2.isImagesConfigured() || url == null) return null;
        String prefix = r2.imagesPublicUrl() + "/";
        String trimmed = url.trim();
        if (!trimmed.startsWith(prefix)) return null;
        String key = trimmed.substring(prefix.length()).replaceAll("[?#].*$", "");
        int slash = key.indexOf('/');
        if (slash <= 0 || slash == key.length() - 1 || key.indexOf('/', slash + 1) >= 0) return null;
        if (key.contains("%") || key.contains("..")) return null;
        return FOLDERS.contains(key.substring(0, slash)) ? key : null;
    }

    private int send(String method, String key) throws Exception {
        String url = SigV4Presigner.presign(method, r2.host(), "/" + r2.imagesBucket() + "/" + key, Map.of(),
                "auto", "s3", r2.accessKeyId(), r2.secretAccessKey(), clock.instant(), Duration.ofMinutes(1));
        return HttpClient.newBuilder().connectTimeout(TIMEOUT).build().send(
                HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).method(method, HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
