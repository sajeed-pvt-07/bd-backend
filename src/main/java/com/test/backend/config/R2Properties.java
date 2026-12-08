package com.test.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cloudflare R2, for uploading songs from admin (app.r2.* in application.yaml, filled from
 * backend/.env locally and Render env vars in production). Missing values switch uploads off.
 */
@Component
public class R2Properties {

    @Value("${app.r2.account-id:}")
    private String accountId;

    @Value("${app.r2.access-key-id:}")
    private String accessKeyId;

    @Value("${app.r2.secret-access-key:}")
    private String secretAccessKey;

    @Value("${app.r2.bucket:}")
    private String bucket;

    /** Where uploaded files are publicly served, e.g. https://pub-….r2.dev (no trailing slash needed). */
    @Value("${app.r2.public-url:}")
    private String publicUrl;

    public boolean isConfigured() {
        return !accountId.isBlank() && !accessKeyId.isBlank() && !secretAccessKey.isBlank()
                && !bucket.isBlank() && !publicUrl.isBlank();
    }

    public String host() {
        return accountId.trim() + ".r2.cloudflarestorage.com";
    }

    public String accessKeyId() {
        return accessKeyId.trim();
    }

    public String secretAccessKey() {
        return secretAccessKey.trim();
    }

    public String bucket() {
        return bucket.trim();
    }

    public String publicUrl() {
        return publicUrl.trim().replaceAll("/+$", "");
    }
}
