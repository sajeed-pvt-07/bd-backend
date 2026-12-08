package com.test.backend.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.test.backend.entity.Config;
import com.test.backend.repository.ConfigRepository;

/**
 * Decides whether the site is open, counting down, or locked, using the server's clock so a
 * visitor can't open it early by changing their phone's time.
 *
 * The lock is UI-level by design (the content endpoints stay public); this only drives what
 * the frontend shows. The admin PIN lets the owner see the site on any device while it's locked.
 */
@Service
public class SiteLockService {

    public static final String MODE_KEY = "site-lock-mode";
    public static final String UNLOCK_AT_KEY = "site-unlock-at";

    public static final String OPEN = "OPEN";
    public static final String COUNTDOWN = "COUNTDOWN";
    public static final String LOCKED = "LOCKED";

    static final int MAX_FAILS_PER_CLIENT = 5;
    static final Duration CLIENT_WINDOW = Duration.ofMinutes(15);
    static final int MAX_FAILS_TOTAL = 30;
    static final Duration TOTAL_WINDOW = Duration.ofHours(1);

    private final ConfigRepository configRepository;
    private final Clock clock;
    private final String pin;

    private final Map<String, Deque<Instant>> failsByClient = new ConcurrentHashMap<>();
    private final Deque<Instant> allFails = new ArrayDeque<>();

    @Autowired
    public SiteLockService(ConfigRepository configRepository, @Value("${app.site.pin:}") String pin) {
        this(configRepository, pin, Clock.systemUTC());
    }

    SiteLockService(ConfigRepository configRepository, String pin, Clock clock) {
        this.configRepository = configRepository;
        this.pin = pin == null ? "" : pin.trim();
        this.clock = clock;
    }

    /**
     * What visitors should see right now. A COUNTDOWN whose time has passed is OPEN.
     * Anything unexpected (unknown mode, unreadable date) fails closed to LOCKED, so a typo
     * in admin can never open the surprise early.
     */
    public Map<String, Object> status() {
        Instant now = clock.instant();
        String mode = configValue(MODE_KEY).trim().toUpperCase();
        Instant unlockAt = parseInstant(configValue(UNLOCK_AT_KEY));

        String state;
        if (OPEN.equals(mode)) {
            state = OPEN;
        } else if (COUNTDOWN.equals(mode) && unlockAt != null) {
            state = now.isBefore(unlockAt) ? COUNTDOWN : OPEN;
        } else {
            state = LOCKED;
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("state", state);
        // The configured date isn't secret, and the admin's lock-screen preview needs it in any state.
        body.put("unlockAt", unlockAt == null ? null : unlockAt.toString());
        body.put("serverTime", now.toEpochMilli());
        return body;
    }

    /** For the admin page: the raw settings plus whether a PIN exists. */
    public Map<String, Object> adminStatus() {
        Map<String, Object> body = new LinkedHashMap<>(status());
        body.put("mode", configValue(MODE_KEY).trim().toUpperCase());
        Instant unlockAt = parseInstant(configValue(UNLOCK_AT_KEY));
        body.put("configuredUnlockAt", unlockAt == null ? null : unlockAt.toString());
        body.put("pinConfigured", !pin.isEmpty());
        return body;
    }

    /** Throws 503 when no PIN is set, 429 after too many wrong tries, 401 when wrong. */
    public void checkPin(String attempt, String clientKey) {
        if (pin.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "PIN not set up");
        }
        Instant now = clock.instant();
        String client = clientKey == null || clientKey.isBlank() ? "unknown" : clientKey;
        synchronized (this) {
            Deque<Instant> clientFails = failsByClient.computeIfAbsent(client, key -> new ArrayDeque<>());
            prune(clientFails, now.minus(CLIENT_WINDOW));
            prune(allFails, now.minus(TOTAL_WINDOW));
            if (clientFails.size() >= MAX_FAILS_PER_CLIENT || allFails.size() >= MAX_FAILS_TOTAL) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many tries");
            }
            String given = attempt == null ? "" : attempt.trim();
            boolean matches = MessageDigest.isEqual(
                    given.getBytes(StandardCharsets.UTF_8), pin.getBytes(StandardCharsets.UTF_8));
            if (!matches) {
                clientFails.addLast(now);
                allFails.addLast(now);
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong PIN");
            }
            clientFails.clear();
        }
    }

    private static void prune(Deque<Instant> fails, Instant cutoff) {
        while (!fails.isEmpty() && fails.peekFirst().isBefore(cutoff)) {
            fails.pollFirst();
        }
    }

    private String configValue(String key) {
        return configRepository.findFirstByKeyOrderByIdDesc(key).map(Config::getValue).orElse("");
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return OffsetDateTime.parse(value.trim()).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
