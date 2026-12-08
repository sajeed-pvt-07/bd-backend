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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class R2UploadServiceTest {

    private static R2Properties props(String bucket) {
        R2Properties p = new R2Properties();
        ReflectionTestUtils.setField(p, "accountId", "acct");
        ReflectionTestUtils.setField(p, "accessKeyId", "ak");
        ReflectionTestUtils.setField(p, "secretAccessKey", "sk");
        ReflectionTestUtils.setField(p, "bucket", bucket);
        ReflectionTestUtils.setField(p, "publicUrl", "https://pub-x.r2.dev/");
        return p;
    }

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-07T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void givesAnUploadUrlForANewFileInSongs() {
        R2UploadService service = new R2UploadService(props("music"), clock, key -> false);

        R2UploadService.UploadTicket ticket = service.createSongUpload("Song Two (Lofi).MP3", 1234, "bgm");

        // The file keeps its own name, cleaned like the bucket's other files.
        assertEquals("bgms/song-two-lofi.mp3", ticket.key());
        assertEquals("https://pub-x.r2.dev/bgms/song-two-lofi.mp3", ticket.publicUrl());
        assertTrue(ticket.uploadUrl().startsWith("https://acct.r2.cloudflarestorage.com/music/bgms/song-two-lofi.mp3?"));
        assertTrue(ticket.uploadUrl().contains("X-Amz-SignedHeaders=content-length%3Bhost"));
    }

    @Test
    void refusesNonAudioAndTooBigFiles() {
        R2UploadService service = new R2UploadService(props("music"), clock, key -> false);

        assertThrows(ResponseStatusException.class, () -> service.createSongUpload("photo.jpg", 10, "bgm"));
        assertThrows(ResponseStatusException.class, () -> service.createSongUpload("noextension", 10, "bgm"));
        assertThrows(ResponseStatusException.class, () -> service.createSongUpload("big.mp3", R2UploadService.MAX_SONG_BYTES + 1, "bgm"));
        assertThrows(ResponseStatusException.class, () -> service.createSongUpload("empty.mp3", 0, "bgm"));
    }

    @Test
    void neverOverwritesAnExistingFile() {
        R2UploadService service = new R2UploadService(props("music"), clock, key -> key.equals("bgms/song-five.mp3"));

        ResponseStatusException taken = assertThrows(ResponseStatusException.class, () -> service.createSongUpload("Song Five.mp3", 10, "bgm"));
        assertEquals(409, taken.getStatusCode().value());
        assertTrue(taken.getReason().contains("https://pub-x.r2.dev/bgms/song-five.mp3"), taken.getReason());
        assertEquals("bgms/song-six.mp3", service.createSongUpload("Song Six.mp3", 10, "bgm").key());
    }

    @Test
    void partySongsGoInThePartyFolder() {
        R2UploadService service = new R2UploadService(props("music"), clock, key -> false);

        assertEquals("party/song-four.mp3", service.createSongUpload("Song Four.mp3", 10, "party").key());
        assertEquals("bgms/a.mp3", service.createSongUpload("a.mp3", 10, "cover").key());
    }

    @Test
    void refusesWhenR2CantBeAsked() {
        R2UploadService service = new R2UploadService(props("music"), clock, key -> { throw new java.io.IOException("offline"); });

        assertEquals(502, assertThrows(ResponseStatusException.class, () -> service.createSongUpload("a.mp3", 10, "bgm")).getStatusCode().value());
    }

    @Test
    void staysOffUntilEverySettingIsThere() {
        R2UploadService service = new R2UploadService(props(""), clock, key -> false);

        assertFalse(service.isConfigured());
        assertThrows(ResponseStatusException.class, () -> service.createSongUpload("a.mp3", 10, "bgm"));
    }

    @Test
    void slugKeepsNamesSafe() {
        assertEquals("song", R2UploadService.slug("🎵🎵"));
        assertEquals("some-song-singer", R2UploadService.slug("  Some Song — Singer!! "));
    }

    /** Records copies and deletes instead of calling R2. */
    private static final class FakeMover implements R2UploadService.ObjectMover {
        final List<String> calls = new ArrayList<>();

        public void copy(String fromKey, String toKey) {
            calls.add("copy " + fromKey + " -> " + toKey);
        }

        public void delete(String key) {
            calls.add("delete " + key);
        }
    }

    @Test
    void movesASongIntoItsTypesFolder() {
        FakeMover mover = new FakeMover();
        R2UploadService service = new R2UploadService(props("music"), clock, key -> false, mover);

        assertEquals("https://pub-x.r2.dev/party/song-one.mp3",
                service.placeInFolder("https://pub-x.r2.dev/bgms/song-one.mp3", "party"));
        assertEquals("https://pub-x.r2.dev/bgms/song-two.mp3",
                service.placeInFolder("https://pub-x.r2.dev/party/song-two.mp3", "cover"));
        assertEquals(List.of("copy bgms/song-one.mp3 -> party/song-one.mp3", "copy party/song-two.mp3 -> bgms/song-two.mp3"), mover.calls);
    }

    @Test
    void leavesRightFoldersAndOtherLinksAlone() {
        FakeMover mover = new FakeMover();
        R2UploadService service = new R2UploadService(props("music"), clock, key -> false, mover);

        assertEquals("https://pub-x.r2.dev/party/a.mp3", service.placeInFolder("https://pub-x.r2.dev/party/a.mp3", "party"));
        assertEquals("https://pub-x.r2.dev/bgms/a.mp3", service.placeInFolder("https://pub-x.r2.dev/bgms/a.mp3", "bgm"));
        assertEquals("https://pub-x.r2.dev/covers/a.mp3", service.placeInFolder("https://pub-x.r2.dev/covers/a.mp3", "party"));
        assertEquals("https://elsewhere.com/bgms/a.mp3", service.placeInFolder("https://elsewhere.com/bgms/a.mp3", "party"));
        assertEquals("https://pub-x.r2.dev/a.mp3", service.placeInFolder("https://pub-x.r2.dev/a.mp3", "party"));
        assertEquals(List.of(), mover.calls);
    }

    @Test
    void picksAFreeNameWhenTheTargetIsTaken() {
        FakeMover mover = new FakeMover();
        Set<String> taken = Set.of("party/song.mp3", "party/song-2.mp3");
        R2UploadService service = new R2UploadService(props("music"), clock, taken::contains, mover);

        assertEquals("https://pub-x.r2.dev/party/song-3.mp3", service.placeInFolder("https://pub-x.r2.dev/bgms/song.mp3", "party"));
    }

    @Test
    void readsEncodedNamesAndRefusesWhenR2Fails() {
        FakeMover mover = new FakeMover();
        R2UploadService service = new R2UploadService(props("music"), clock, key -> false, mover);
        service.placeInFolder("https://pub-x.r2.dev/bgms/My%20Song+1.mp3", "party");
        assertEquals("copy bgms/My Song+1.mp3 -> party/My Song+1.mp3", mover.calls.get(0));
        assertEquals("bgms/My%20Song%2B1.mp3", R2UploadService.encodeKey("bgms/My Song+1.mp3"));

        R2UploadService broken = new R2UploadService(props("music"), clock, key -> { throw new IllegalStateException("down"); }, mover);
        assertEquals(502, assertThrows(ResponseStatusException.class,
                () -> broken.placeInFolder("https://pub-x.r2.dev/bgms/a.mp3", "party")).getStatusCode().value());
    }

    @Test
    void doesNothingWhenR2IsntSetUp() {
        R2UploadService service = new R2UploadService(props(""), clock, key -> true, new FakeMover());
        assertEquals("https://pub-x.r2.dev/bgms/a.mp3", service.placeInFolder("https://pub-x.r2.dev/bgms/a.mp3", "party"));
    }

    @Test
    void replaceOverwritesTheSongsOwnFile() {
        // The existence check must not block a replace (the file is supposed to exist).
        R2UploadService service = new R2UploadService(props("music"), clock, key -> true, new FakeMover());

        R2UploadService.UploadTicket ticket = service.createSongReplace("https://pub-x.r2.dev/party/song-three.mp3?v=1", "Song Three (cut).mp3", 500);
        assertEquals("party/song-three.mp3", ticket.key());
        assertEquals("https://pub-x.r2.dev/party/song-three.mp3", ticket.publicUrl());
        assertTrue(ticket.uploadUrl().startsWith("https://acct.r2.cloudflarestorage.com/music/party/song-three.mp3?"));
        assertTrue(ticket.uploadUrl().contains("X-Amz-SignedHeaders=content-length%3Bhost"));
    }

    @Test
    void replaceRefusesOtherFilesAndOtherKinds() {
        R2UploadService service = new R2UploadService(props("music"), clock, key -> true, new FakeMover());

        assertThrows(ResponseStatusException.class, () -> service.createSongReplace("https://pub-x.r2.dev/bgms/a.mp3", "a.m4a", 10));
        assertThrows(ResponseStatusException.class, () -> service.createSongReplace("https://pub-x.r2.dev/covers/a.mp3", "a.mp3", 10));
        assertThrows(ResponseStatusException.class, () -> service.createSongReplace("https://elsewhere.com/bgms/a.mp3", "a.mp3", 10));
        assertThrows(ResponseStatusException.class, () -> service.createSongReplace("https://pub-x.r2.dev/bgms/a.mp3", "a.mp3", R2UploadService.MAX_SONG_BYTES + 1));
        assertThrows(ResponseStatusException.class, () -> service.createSongReplace(null, "a.mp3", 10));
    }
}
