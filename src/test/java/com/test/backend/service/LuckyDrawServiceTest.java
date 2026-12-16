package com.test.backend.service;

import com.test.backend.entity.Config;
import com.test.backend.entity.LuckyDraw;
import com.test.backend.repository.ConfigRepository;
import com.test.backend.repository.LuckyDrawRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LuckyDrawServiceTest {

    private final LuckyDrawRepository repository = mock(LuckyDrawRepository.class);
    private final ConfigRepository configRepository = mock(ConfigRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final AtomicReference<LuckyDraw> stored = new AtomicReference<>();
    private final Clock clock = Clock.fixed(Instant.parse("2027-01-15T10:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void fakeDb() {
        when(repository.findById(LuckyDraw.SINGLE_ID)).thenAnswer(c -> Optional.ofNullable(stored.get()));
        when(repository.insert(any(LuckyDraw.class))).thenAnswer(c -> {
            stored.set(c.getArgument(0));
            return c.getArgument(0);
        });
        when(repository.save(any(LuckyDraw.class))).thenAnswer(c -> {
            stored.set(c.getArgument(0));
            return c.getArgument(0);
        });
        doAnswer(c -> {
            stored.set(null);
            return null;
        }).when(repository).deleteById(LuckyDraw.SINGLE_ID);
        gifts("🎧 | Earphones | | https://img.example/gifts/earphones.jpg\n📚 | Books\n\n🍫 | Chocolates | 2");
    }

    private void gifts(String value) {
        Config config = new Config();
        config.setKey(LuckyDrawService.GIFTS_CONFIG_KEY);
        config.setValue(value);
        when(configRepository.findFirstByKeyOrderByIdDesc(LuckyDrawService.GIFTS_CONFIG_KEY)).thenReturn(Optional.of(config));
    }

    private LuckyDrawService service(long seed) {
        return new LuckyDrawService(repository, configRepository, notifications, new Random(seed), clock);
    }

    @Test
    void readsGiftsWithOptionalWeightAndImage() {
        List<LuckyDrawService.Gift> gifts = LuckyDrawService.parseGifts(
                "🎧 | Earphones | | https://img.example/gifts/earphones.jpg\n📚 | Books\n | \n🍫 | Chocolates | 2\n🎈 | Bad | -1\n🧸 | Teddy | abc");
        assertEquals(4, gifts.size());
        assertEquals("https://img.example/gifts/earphones.jpg", gifts.get(0).imageUrl());
        assertEquals(1, gifts.get(0).weight());
        assertNull(gifts.get(1).imageUrl());
        assertEquals(2, gifts.get(2).weight());
        assertEquals("Teddy", gifts.get(3).name());
        assertEquals(1, gifts.get(3).weight());
    }

    @Test
    void picksByWeight() {
        LuckyDrawService service = service(7);
        List<LuckyDrawService.Gift> gifts = LuckyDrawService.parseGifts("a | A\nb | B | 3");
        int[] counts = new int[2];
        for (int i = 0; i < 40_000; i++) counts[service.pick(gifts)]++;
        double share = counts[1] / 40_000.0;
        assertTrue(share > 0.73 && share < 0.77, "B should win about 75%, got " + share);
    }

    @Test
    void firstSpinIsSavedAndFinal() {
        LuckyDrawService service = service(1);
        LuckyDrawService.SpinResult first = service.spin("visitor-1", false);
        assertFalse(first.practice());
        assertNotNull(stored.get());
        verify(notifications).luckyDrawWon(stored.get());

        for (int i = 0; i < 20; i++) {
            LuckyDrawService.SpinResult again = service.spin("visitor-1", false);
            assertEquals(first.giftIndex(), again.giftIndex());
            assertEquals(first.gift(), again.gift());
        }
        verify(repository, times(1)).insert(any(LuckyDraw.class));
        verify(notifications, times(1)).luckyDrawWon(any());
        assertEquals(first.gift(), service.current().orElseThrow().gift());
    }

    @Test
    void carriesTheGiftImage() {
        // Only the earphones (with an image) can win.
        gifts("🎧 | Earphones | 1 | https://img.example/gifts/earphones.jpg\n📚 | Books | 0");
        LuckyDrawService.SpinResult result = service(3).spin("v", false);
        assertEquals("Earphones", result.gift());
        assertEquals("https://img.example/gifts/earphones.jpg", result.imageUrl());
    }

    @Test
    void adminDeviceSpinIsPracticeOnly() {
        LuckyDrawService.SpinResult result = service(2).spin("admin", true);
        assertTrue(result.practice());
        assertNull(stored.get());
        verify(repository, never()).insert(any(LuckyDraw.class));
        verifyNoInteractions(notifications);
    }

    @Test
    void resetAllowsANewSpin() {
        LuckyDrawService service = service(4);
        service.spin("v", false);
        service.reset();
        assertTrue(service.current().isEmpty());
        service.spin("v", false);
        verify(repository, times(2)).insert(any(LuckyDraw.class));
    }

    @Test
    void noGiftsIsAClearError() {
        gifts("  \n");
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service(5).spin("v", false));
        assertEquals(503, e.getStatusCode().value());
        assertNull(stored.get());
    }

    @Test
    void ignoresTheWhyAndChoicesColumns() {
        List<LuckyDrawService.Gift> gifts = LuckyDrawService.parseGifts(
                "🎁 | Gift card | | https://img.example/gifts/card.jpg | because | Store A, Store B");
        assertEquals("https://img.example/gifts/card.jpg", gifts.get(0).imageUrl());
        assertEquals("Gift card", gifts.get(0).name());
    }

    @Test
    void savesHerChoiceAndAlerts() {
        LuckyDrawService service = service(1);
        service.spin("v1", false);
        LuckyDrawService.SpinResult result = service.choose("  Store   B ", false);
        assertEquals("Store B", result.choice());
        assertEquals("Store B", stored.get().getChoice());
        verify(notifications).luckyDrawChoice(any(LuckyDraw.class));
        // The same pick again changes nothing and doesn't alert twice.
        service.choose("Store B", false);
        verify(notifications, times(1)).luckyDrawChoice(any(LuckyDraw.class));
    }

    @Test
    void choiceNeedsASpinAndSensibleText() {
        LuckyDrawService service = service(1);
        assertThrows(ResponseStatusException.class, () -> service.choose("Store A", false));
        service.spin("v1", false);
        assertThrows(ResponseStatusException.class, () -> service.choose("   ", false));
        assertThrows(ResponseStatusException.class, () -> service.choose("x".repeat(61), false));
    }

    @Test
    void adminChoiceIsPracticeAndChangesAreCapped() {
        LuckyDrawService service = service(1);
        service.spin("v1", false);
        LuckyDrawService.SpinResult practice = service.choose("Store A", true);
        assertTrue(practice.practice());
        assertNull(stored.get().getChoice());
        for (int i = 0; i < LuckyDrawService.MAX_CHOICE_CHANGES; i++) service.choose("Store " + i, false);
        assertThrows(ResponseStatusException.class, () -> service.choose("One more", false));
    }
}
