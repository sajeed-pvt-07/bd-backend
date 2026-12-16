package com.test.backend.service;

import com.test.backend.config.R2Properties;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ImageUploadServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC);
    private final List<String> deleted = new ArrayList<>();

    private static R2Properties props(boolean images) {
        R2Properties p = new R2Properties();
        ReflectionTestUtils.setField(p, "accountId", "acct");
        ReflectionTestUtils.setField(p, "accessKeyId", "ak");
        ReflectionTestUtils.setField(p, "secretAccessKey", "sk");
        ReflectionTestUtils.setField(p, "bucket", "music");
        ReflectionTestUtils.setField(p, "publicUrl", "https://pub-music.r2.dev");
        ReflectionTestUtils.setField(p, "imagesBucket", images ? "pics" : "");
        ReflectionTestUtils.setField(p, "imagesPublicUrl", images ? "https://pub-pics.r2.dev/" : "");
        return p;
    }

    private ImageUploadService service(Set<String> existing) {
        return new ImageUploadService(props(true), clock, new ImageUploadService.ObjectStore() {
            public boolean exists(String key) {
                return existing.contains(key);
            }

            public void delete(String key) {
                deleted.add(key);
            }
        });
    }

    @Test
    void uploadsGoToTheImagesBucketFolder() {
        R2UploadService.UploadTicket ticket = service(Set.of()).createImageUpload("Cat Era (1).JPG", 5000, "dp-eras");
        assertEquals("dp-eras/cat-era-1.jpg", ticket.key());
        assertEquals("https://pub-pics.r2.dev/dp-eras/cat-era-1.jpg", ticket.publicUrl());
        assertTrue(ticket.uploadUrl().startsWith("https://acct.r2.cloudflarestorage.com/pics/dp-eras/cat-era-1.jpg?"));
        assertTrue(ticket.uploadUrl().contains("X-Amz-SignedHeaders=content-length%3Bhost"));
    }

    @Test
    void neverOverwritesPicksAFreeName() {
        ImageUploadService service = service(Set.of("gifts/earphones.jpg", "gifts/earphones-2.jpg"));
        assertEquals("gifts/earphones-3.jpg", service.createImageUpload("earphones.jpg", 10, "gifts").key());
        assertEquals("greetings/image.png", service.createImageUpload("😊.png", 10, "greetings").key());
    }

    @Test
    void onlyTheImageFoldersTypesAndSizes() {
        ImageUploadService service = service(Set.of());
        assertThrows(ResponseStatusException.class, () -> service.createImageUpload("a.jpg", 10, "profile-dps"));
        assertThrows(ResponseStatusException.class, () -> service.createImageUpload("a.jpg", 10, ""));
        assertThrows(ResponseStatusException.class, () -> service.createImageUpload("a.jpg", 10, "../x"));
        assertThrows(ResponseStatusException.class, () -> service.createImageUpload("a.gif", 10, "gifts"));
        assertThrows(ResponseStatusException.class, () -> service.createImageUpload("a.mp3", 10, "gifts"));
        assertThrows(ResponseStatusException.class, () -> service.createImageUpload("a.jpg", 0, "gifts"));
        assertThrows(ResponseStatusException.class, () -> service.createImageUpload("a.jpg", ImageUploadService.MAX_IMAGE_BYTES + 1, "gifts"));
    }

    @Test
    void clearErrorWhenNotConfigured() {
        ImageUploadService service = new ImageUploadService(props(false), clock, null);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.createImageUpload("a.jpg", 10, "gifts"));
        assertEquals(503, e.getStatusCode().value());
        assertFalse(service.isConfigured());
    }

    @Test
    void deletesOnlyInTheImageFolders() {
        ImageUploadService service = service(Set.of());
        service.deleteQuietly("https://pub-pics.r2.dev/greetings/letter-1.jpg?v=2");
        service.deleteQuietly("https://pub-pics.r2.dev/profile-dps/abc.jpg");
        service.deleteQuietly("https://pub-pics.r2.dev/abc.jpg");
        service.deleteQuietly("https://pub-pics.r2.dev/gifts/../profile-dps/abc.jpg");
        service.deleteQuietly("https://pub-music.r2.dev/bgms/song.mp3");
        service.deleteQuietly(null);
        assertEquals(List.of("greetings/letter-1.jpg"), deleted);
    }
}
