package com.test.backend.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.test.backend.entity.Config;
import com.test.backend.repository.ConfigRepository;

class SiteLockServiceTest {

    private static final String UNLOCK = "2027-01-15T00:00:00+05:30";
    /** 15 Jan 2027 00:00 IST is 14 Jan 2027 18:30 UTC. */
    private static final Instant UNLOCK_INSTANT = Instant.parse("2027-01-14T18:30:00Z");

    private final Map<String, String> configs = new HashMap<>();
    private ConfigRepository repo;

    @BeforeEach
    void setUp() {
        repo = mock(ConfigRepository.class);
        when(repo.findFirstByKeyOrderByIdDesc(anyString())).thenAnswer(inv -> {
            String value = configs.get(inv.getArgument(0, String.class));
            if (value == null) return Optional.empty();
            Config config = new Config();
            config.setValue(value);
            return Optional.of(config);
        });
        configs.put(SiteLockService.UNLOCK_AT_KEY, UNLOCK);
    }

    private SiteLockService at(Instant now, String pin) {
        return new SiteLockService(repo, pin, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void openModeIsOpen() {
        configs.put(SiteLockService.MODE_KEY, "OPEN");
        Map<String, Object> status = at(UNLOCK_INSTANT.minusSeconds(3600), "").status();
        assertEquals("OPEN", status.get("state"));
        assertEquals(UNLOCK_INSTANT.toString(), status.get("unlockAt"));
    }

    @Test
    void countdownBeforeUnlockGivesUnlockTimeAndServerTime() {
        configs.put(SiteLockService.MODE_KEY, "countdown");
        Instant now = UNLOCK_INSTANT.minusSeconds(1);
        Map<String, Object> status = at(now, "").status();
        assertEquals("COUNTDOWN", status.get("state"));
        assertEquals(UNLOCK_INSTANT.toString(), status.get("unlockAt"));
        assertEquals(now.toEpochMilli(), status.get("serverTime"));
    }

    @Test
    void countdownOpensExactlyAtMidnightIst() {
        configs.put(SiteLockService.MODE_KEY, "COUNTDOWN");
        assertEquals("OPEN", at(UNLOCK_INSTANT, "").status().get("state"));
    }

    @Test
    void lockedStaysLockedEvenAfterTheDate() {
        configs.put(SiteLockService.MODE_KEY, "LOCKED");
        assertEquals("LOCKED", at(UNLOCK_INSTANT.plusSeconds(86400), "").status().get("state"));
    }

    @Test
    void typosAndBadDatesFailClosed() {
        configs.put(SiteLockService.MODE_KEY, "OPNE");
        assertEquals("LOCKED", at(UNLOCK_INSTANT.plusSeconds(60), "").status().get("state"));

        configs.put(SiteLockService.MODE_KEY, "COUNTDOWN");
        configs.put(SiteLockService.UNLOCK_AT_KEY, "15 Jan 2027");
        assertEquals("LOCKED", at(UNLOCK_INSTANT.plusSeconds(60), "").status().get("state"));

        assertNull(at(UNLOCK_INSTANT, "").status().get("unlockAt"));

        configs.clear();
        assertEquals("LOCKED", at(UNLOCK_INSTANT, "").status().get("state"));
    }

    @Test
    void rightPinPassesWrongPinIs401() {
        SiteLockService service = at(UNLOCK_INSTANT, "2501");
        assertDoesNotThrow(() -> service.checkPin(" 2501 ", "a"));
        ResponseStatusException wrong = assertThrows(ResponseStatusException.class, () -> service.checkPin("1234", "a"));
        assertEquals(HttpStatus.UNAUTHORIZED, wrong.getStatusCode());
    }

    @Test
    void noPinConfiguredIs503() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> at(UNLOCK_INSTANT, "  ").checkPin("", "a"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.getStatusCode());
    }

    @Test
    void fiveWrongTriesBlockThatClientEvenWithTheRightPin() {
        SiteLockService service = at(UNLOCK_INSTANT, "2501");
        for (int i = 0; i < SiteLockService.MAX_FAILS_PER_CLIENT; i++) {
            assertThrows(ResponseStatusException.class, () -> service.checkPin("0000", "a"));
        }
        ResponseStatusException blocked = assertThrows(ResponseStatusException.class, () -> service.checkPin("2501", "a"));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, blocked.getStatusCode());
        assertDoesNotThrow(() -> service.checkPin("2501", "b"));
    }

    @Test
    void adminStatusShowsModeAndWhetherPinIsSet() {
        configs.put(SiteLockService.MODE_KEY, "COUNTDOWN");
        Map<String, Object> status = at(UNLOCK_INSTANT.minusSeconds(10), "2501").adminStatus();
        assertEquals("COUNTDOWN", status.get("mode"));
        assertEquals(true, status.get("pinConfigured"));
        assertEquals(UNLOCK_INSTANT.toString(), status.get("configuredUnlockAt"));
    }
}
