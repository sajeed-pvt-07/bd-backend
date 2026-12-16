package com.test.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.test.backend.dto.ReplyDTO;
import com.test.backend.entity.AnalyticsEvent;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock private NotificationSender sender;
    @InjectMocks private NotificationService notificationService;

    @Test
    void replyGoesToTelegramAndEmailWithEverythingSheSent() {
        ReplyDTO reply = reply();
        notificationService.replyReceived(reply);

        verify(sender).sendTelegram(argThat(text -> text.contains("🥹 Thoda emotional ho gaye")
                && text.contains("Favourite season: <b>black mamba</b>")
                && text.contains("visitor 46ed3f40")
                && text.contains("16 Jan 2027, 12:15 AM IST")));
        verify(sender).sendEmail(eq("New message"), argThat(text -> text.contains("Message:\n<b>Bold</b> & more")));
    }

    @Test
    void luckyDrawWinGoesToTelegramAndAPlainEmail() {
        com.test.backend.entity.LuckyDraw draw = new com.test.backend.entity.LuckyDraw();
        draw.setEmoji("🎧");
        draw.setGift("Earphones <wireless>");
        draw.setVisitorId("46ed3f40-aaaa");
        draw.setSpunAt(java.time.Instant.parse("2027-01-15T18:45:00Z"));
        notificationService.luckyDrawWon(draw);

        verify(sender).sendTelegram(argThat(text -> text.contains("She spun the wheel")
                && text.contains("Won: <b>🎧 Earphones &lt;wireless&gt;</b>")
                && text.contains("visitor 46ed3f40")));
        verify(sender).sendEmail(eq("New message"), argThat(text -> text.startsWith("Lucky draw: 🎧 Earphones <wireless>")));
    }

    @Test
    void emailsNeverGiveAwayWhatTheyAreAbout() {
        notificationService.replyReceived(reply());
        notificationService.sendTest();
        org.mockito.ArgumentCaptor<String> subjects = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<String> bodies = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(sender, times(2)).sendEmail(subjects.capture(), bodies.capture());
        for (String text : java.util.stream.Stream.concat(subjects.getAllValues().stream(), bodies.getAllValues().stream()).toList()) {
            String lower = text.toLowerCase();
            assertFalse(lower.contains("birthday") || lower.contains("site") || lower.contains("reply"), text);
        }
        assertEquals("Notifications <onboarding@resend.dev>",
                new com.test.backend.config.NotificationProperties("", "", "k", "a@b.c", "").getEmailFrom());
    }

    @Test
    void herMessageCannotBreakTelegramFormatting() {
        String text = notificationService.replyTelegram(reply());
        assertTrue(text.contains("<i>&lt;b&gt;Bold&lt;/b&gt; &amp; more</i>"));
        assertFalse(text.contains("<b>Bold</b>"));
    }

    @Test
    void leavesOutPartsSheSkipped() {
        ReplyDTO reply = new ReplyDTO();
        reply.setVisitorId("46ed3f40-83f2-4497-944b-630f95318fde");
        reply.setMessage("Only words");
        reply.setCreatedAt(Instant.parse("2027-01-15T18:45:00Z"));
        String text = notificationService.replyTelegram(reply);
        assertFalse(text.contains("Reaction"));
        assertFalse(text.contains("Favourite season"));
        assertTrue(text.contains("<i>Only words</i>"));
    }

    @Test
    void visitAlertsMentionTheVisitNumberAndDevice() {
        notificationService.siteOpened(event(), 3);
        verify(sender).sendTelegram(argThat(text -> text.startsWith("👀 <b>Site opened</b>")
                && text.contains("Visit #3 on this device · Mobile · Safari · visitor 46ed3f40")));
    }

    @Test
    void visitAlertsSayWhenSheOnlySawTheCountdown() {
        AnalyticsEvent locked = event();
        locked.setPage("countdown");
        notificationService.siteOpened(locked, 1);
        verify(sender).sendTelegram(argThat(text -> text.startsWith("👀 <b>Site opened</b> (saw the countdown ⏳)")));
    }

    @Test
    void visitAlertsStopAfterTheHourlyCap() {
        for (int i = 0; i < NotificationService.MAX_VISIT_ALERTS_PER_HOUR + 5; i++) {
            notificationService.reachedThankYou(event());
        }
        verify(sender, times(NotificationService.MAX_VISIT_ALERTS_PER_HOUR)).sendTelegram(anyString());
    }

    @Test
    void testButtonReportsEachChannel() {
        when(sender.sendTelegram(anyString())).thenReturn("sent");
        when(sender.sendEmail(anyString(), anyString())).thenReturn("not configured");
        assertEquals(Map.of("telegram", "sent", "email", "not configured"), notificationService.sendTest());
    }

    private static ReplyDTO reply() {
        ReplyDTO reply = new ReplyDTO();
        reply.setVisitorId("46ed3f40-83f2-4497-944b-630f95318fde");
        reply.setReaction("🥹");
        reply.setReactionLabel("Thoda emotional ho gaye");
        reply.setSeasonName("black mamba");
        reply.setMessage("<b>Bold</b> & more");
        reply.setCreatedAt(Instant.parse("2027-01-15T18:45:00Z"));
        return reply;
    }

    private static AnalyticsEvent event() {
        AnalyticsEvent event = new AnalyticsEvent();
        event.setVisitorId("46ed3f40-83f2-4497-944b-630f95318fde");
        event.setDevice("Mobile");
        event.setBrowser("Safari");
        event.setRecordedAt(Instant.now());
        return event;
    }
}
