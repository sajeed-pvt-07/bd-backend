package com.test.backend.utils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Presigned URLs (AWS Signature Version 4, query-string form) for S3-compatible storage such as
 * Cloudflare R2. Whoever holds the URL may make exactly that request until it expires, and the
 * secret key never leaves the server.
 */
public final class SigV4Presigner {

    private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private SigV4Presigner() {
    }

    /**
     * @param path    the object's path, e.g. "/bucket/songs/a.mp3" (encoded here, "/" kept)
     * @param headers headers the request must send with exactly these values (lower-case names);
     *                "host" is always added
     */
    public static String presign(String method, String host, String path, Map<String, String> headers,
                                 String region, String service, String accessKey, String secretKey,
                                 Instant now, Duration expires) {
        String amzDate = AMZ_DATE.format(now);
        String date = DATE.format(now);
        String scope = date + "/" + region + "/" + service + "/aws4_request";

        TreeMap<String, String> signedHeaders = new TreeMap<>();
        headers.forEach((name, value) -> signedHeaders.put(name.toLowerCase(), value.trim()));
        signedHeaders.put("host", host);
        String signedHeaderNames = String.join(";", signedHeaders.keySet());

        TreeMap<String, String> query = new TreeMap<>();
        query.put("X-Amz-Algorithm", "AWS4-HMAC-SHA256");
        query.put("X-Amz-Credential", accessKey + "/" + scope);
        query.put("X-Amz-Date", amzDate);
        query.put("X-Amz-Expires", Long.toString(expires.toSeconds()));
        query.put("X-Amz-SignedHeaders", signedHeaderNames);
        String canonicalQuery = query.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));

        String canonicalPath = encodePath(path);
        String canonicalHeaders = signedHeaders.entrySet().stream()
                .map(e -> e.getKey() + ":" + e.getValue() + "\n")
                .collect(Collectors.joining());
        String canonicalRequest = method + "\n" + canonicalPath + "\n" + canonicalQuery + "\n"
                + canonicalHeaders + "\n" + signedHeaderNames + "\nUNSIGNED-PAYLOAD";

        String stringToSign = "AWS4-HMAC-SHA256\n" + amzDate + "\n" + scope + "\n" + sha256Hex(canonicalRequest);
        byte[] key = hmac(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), date);
        key = hmac(key, region);
        key = hmac(key, service);
        key = hmac(key, "aws4_request");
        String signature = HexFormat.of().formatHex(hmac(key, stringToSign));

        return "https://" + host + canonicalPath + "?" + canonicalQuery + "&X-Amz-Signature=" + signature;
    }

    /** RFC 3986 encoding, as SigV4 wants it (space as %20, "~" left alone). */
    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20")
                .replace("*", "%2A")
                .replace("%7E", "~");
    }

    /** Each path segment encoded, the "/" between them kept. */
    private static String encodePath(String path) {
        return java.util.Arrays.stream(path.split("/", -1))
                .map(SigV4Presigner::encode)
                .collect(Collectors.joining("/"));
    }

    private static String sha256Hex(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
