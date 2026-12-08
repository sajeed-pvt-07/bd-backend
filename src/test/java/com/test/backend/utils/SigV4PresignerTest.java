package com.test.backend.utils;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SigV4PresignerTest {

    /** The worked example from AWS's "Authenticating Requests: Using Query Parameters" docs. */
    @Test
    void matchesAwsPublishedExample() {
        String url = SigV4Presigner.presign("GET", "examplebucket.s3.amazonaws.com", "/test.txt", Map.of(),
                "us-east-1", "s3", "AKIAIOSFODNN7EXAMPLE", "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
                Instant.parse("2013-05-24T00:00:00Z"), Duration.ofSeconds(86400));

        assertEquals("https://examplebucket.s3.amazonaws.com/test.txt"
                + "?X-Amz-Algorithm=AWS4-HMAC-SHA256"
                + "&X-Amz-Credential=AKIAIOSFODNN7EXAMPLE%2F20130524%2Fus-east-1%2Fs3%2Faws4_request"
                + "&X-Amz-Date=20130524T000000Z&X-Amz-Expires=86400&X-Amz-SignedHeaders=host"
                + "&X-Amz-Signature=aeeed9bbccd4d02ee5c0109b86d86835f995330da4c265957d157751f604d404", url);
    }

    @Test
    void signsExtraHeadersAndEncodesThePath() {
        String url = SigV4Presigner.presign("PUT", "acct.r2.cloudflarestorage.com", "/bucket/songs/a b.mp3",
                Map.of("content-length", "42"), "auto", "s3", "ak", "sk",
                Instant.parse("2026-12-07T10:00:00Z"), Duration.ofMinutes(10));

        assertTrue(url.startsWith("https://acct.r2.cloudflarestorage.com/bucket/songs/a%20b.mp3?"), url);
        assertTrue(url.contains("X-Amz-SignedHeaders=content-length%3Bhost"), url);
        assertTrue(url.contains("X-Amz-Expires=600"), url);
    }
}
