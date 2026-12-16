package com.test.backend.service;

import com.test.backend.entity.Config;
import com.test.backend.entity.LuckyDraw;
import com.test.backend.repository.ConfigRepository;
import com.test.backend.repository.LuckyDrawRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * The lucky draw. The server picks the gift (weighted, SecureRandom), so the result can't be
 * steered from the browser. The first real spin is saved and final: spinning again returns it.
 * Spins from the admin's own browser are practice: a random gift, not saved, no alert.
 */
@Service
public class LuckyDrawService {

    public static final String GIFTS_CONFIG_KEY = "lucky-draw-gifts";

    /**
     * One line of the gifts config: "emoji | gift | weight | image URL | why | choices" (all but the
     * gift optional; "why" and "choices" are only used by the page).
     */
    public record Gift(String emoji, String name, double weight, String imageUrl) {
    }

    public record SpinResult(int giftIndex, String emoji, String gift, String imageUrl, java.time.Instant spunAt, boolean practice, String choice) {
        static SpinResult of(LuckyDraw draw) {
            return new SpinResult(draw.getGiftIndex(), draw.getEmoji(), draw.getGift(), draw.getImageUrl(), draw.getSpunAt(), false, draw.getChoice());
        }
    }

    static final int MAX_CHOICE_LENGTH = 60;
    static final int MAX_CHOICE_CHANGES = 10;

    private final LuckyDrawRepository repository;
    private final ConfigRepository configRepository;
    private final NotificationService notificationService;
    private final RandomGenerator random;
    private final Clock clock;

    @Autowired
    public LuckyDrawService(LuckyDrawRepository repository, ConfigRepository configRepository, NotificationService notificationService) {
        this(repository, configRepository, notificationService, new SecureRandom(), Clock.systemUTC());
    }

    LuckyDrawService(LuckyDrawRepository repository, ConfigRepository configRepository, NotificationService notificationService,
                     RandomGenerator random, Clock clock) {
        this.repository = repository;
        this.configRepository = configRepository;
        this.notificationService = notificationService;
        this.random = random;
        this.clock = clock;
    }

    public Optional<SpinResult> current() {
        return repository.findById(LuckyDraw.SINGLE_ID).map(SpinResult::of);
    }

    public synchronized SpinResult spin(String visitorId, boolean fromAdminDevice) {
        Optional<SpinResult> saved = current();
        if (saved.isPresent()) return saved.get();

        List<Gift> gifts = gifts();
        int index = pick(gifts);
        Gift gift = gifts.get(index);
        LuckyDraw draw = new LuckyDraw();
        draw.setGiftIndex(index);
        draw.setEmoji(gift.emoji());
        draw.setGift(gift.name());
        draw.setImageUrl(gift.imageUrl());
        draw.setSpunAt(clock.instant());
        draw.setVisitorId(visitorId);
        if (fromAdminDevice) {
            SpinResult practice = SpinResult.of(draw);
            return new SpinResult(practice.giftIndex(), practice.emoji(), practice.gift(), practice.imageUrl(), practice.spunAt(), true, null);
        }
        try {
            repository.insert(draw);
        } catch (DuplicateKeyException e) {
            // Another spin was saved a moment earlier (another server instance): that one counts.
            return current().orElseThrow();
        }
        notificationService.luckyDrawWon(draw);
        return SpinResult.of(draw);
    }

    /**
     * Saves her pick for a gift with choices (e.g. "Myntra" for the gift card). She can change it;
     * each change alerts. Admin-browser picks are practice: nothing saved, no alert.
     */
    public synchronized SpinResult choose(String choice, boolean fromAdminDevice) {
        String clean = choice == null ? "" : choice.strip().replaceAll("\\s+", " ");
        if (clean.isEmpty() || clean.length() > MAX_CHOICE_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type a choice (up to " + MAX_CHOICE_LENGTH + " characters).");
        }
        if (fromAdminDevice) {
            SpinResult saved = current().orElse(null);
            return saved == null ? null : new SpinResult(saved.giftIndex(), saved.emoji(), saved.gift(), saved.imageUrl(), saved.spunAt(), true, clean);
        }
        LuckyDraw draw = repository.findById(LuckyDraw.SINGLE_ID)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Spin the wheel first."));
        if (clean.equals(draw.getChoice())) return SpinResult.of(draw);
        if (draw.getChoiceChanges() >= MAX_CHOICE_CHANGES) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "That's enough changes for now.");
        }
        draw.setChoiceChanges(draw.getChoiceChanges() + 1);
        draw.setChoice(clean);
        draw.setChoiceAt(clock.instant());
        repository.save(draw);
        notificationService.luckyDrawChoice(draw);
        return SpinResult.of(draw);
    }

    public void reset() {
        repository.deleteById(LuckyDraw.SINGLE_ID);
    }

    List<Gift> gifts() {
        String value = configRepository.findFirstByKeyOrderByIdDesc(GIFTS_CONFIG_KEY).map(Config::getValue).orElse("");
        List<Gift> gifts = parseGifts(value);
        if (gifts.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The lucky draw has no gifts yet.");
        }
        return gifts;
    }

    static List<Gift> parseGifts(String value) {
        List<Gift> gifts = new ArrayList<>();
        for (String line : (value == null ? "" : value).split("\\r?\\n")) {
            if (line.isBlank()) continue;
            String[] parts = line.split("\\|", -1);
            String emoji = part(parts, 0);
            String name = part(parts, 1);
            if (name.isEmpty()) continue;
            double weight;
            try {
                weight = part(parts, 2).isEmpty() ? 1 : Double.parseDouble(part(parts, 2));
            } catch (NumberFormatException e) {
                weight = 1;
            }
            if (!(weight > 0) || Double.isInfinite(weight)) continue;
            String image = part(parts, 3);
            gifts.add(new Gift(emoji, name, weight, image.isEmpty() ? null : image));
        }
        return gifts;
    }

    int pick(List<Gift> gifts) {
        double total = gifts.stream().mapToDouble(Gift::weight).sum();
        double roll = random.nextDouble() * total;
        for (int i = 0; i < gifts.size(); i++) {
            roll -= gifts.get(i).weight();
            if (roll < 0) return i;
        }
        return gifts.size() - 1;
    }

    private static String part(String[] parts, int i) {
        return i < parts.length ? parts[i].trim() : "";
    }
}
