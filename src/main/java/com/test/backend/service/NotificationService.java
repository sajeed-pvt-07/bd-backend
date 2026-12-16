package com.test.backend.service;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.test.backend.BackendApplication;
import com.test.backend.dto.ReplyDTO;
import com.test.backend.entity.AnalyticsEvent;

/**
 * Decides what to tell the admin and writes the messages:
 * site opened (once per visit) and thank-you reached go to Telegram; a reply goes to Telegram and email.
 * The public endpoints behind these are open to anyone with the link, so visit alerts are capped per hour.
 * Messages are for the admin only (never shown on the site), so their wording lives here, not in configs.
 * Emails stay deliberately plain (sender, subject and body never mention the site), because anyone who
 * glances at the inbox can see them; the details are only in the private Telegram chat and the email body.
 */
@Service
public class NotificationService {

    /** More visits than this in an hour are still recorded in analytics, just not pinged. */
    static final int MAX_VISIT_ALERTS_PER_HOUR = 20;
    /** Neutral on purpose: an inbox list shows the subject to anyone looking at the screen. */
    static final String EMAIL_SUBJECT = "New message";

    private static final Logger logger = LoggerFactory.getLogger(NotificationService.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)
            .withZone(ZoneId.of(BackendApplication.APP_TIME_ZONE));

    private final NotificationSender sender;
    private final Deque<Instant> recentVisitAlerts = new ArrayDeque<>();

    public NotificationService(NotificationSender sender) {
        this.sender = sender;
    }

    @Async
    public void siteOpened(AnalyticsEvent event, long visitNumber) {
        if (!allowVisitAlert()) return;
        // While the lock is on, the visit lands on the countdown screen, not the site itself.
        String what = "countdown".equals(event.getPage()) ? " (saw the countdown ⏳)" : "";
        sender.sendTelegram("👀 <b>Site opened</b>" + what + "\n"
                + "Visit #" + visitNumber + " on this device · " + device(event) + "\n"
                + time(event.getRecordedAt()));
    }

    @Async
    public void reachedThankYou(AnalyticsEvent event) {
        if (!allowVisitAlert()) return;
        sender.sendTelegram("🎂 <b>Reached the thank-you page</b>\n"
                + device(event) + "\n"
                + time(event.getRecordedAt()));
    }

    @Async
    public void replyReceived(ReplyDTO reply) {
        sender.sendTelegram(replyTelegram(reply));
        sender.sendEmail(EMAIL_SUBJECT, replyEmail(reply));
    }

    @Async
    public void luckyDrawWon(com.test.backend.entity.LuckyDraw draw) {
        sender.sendTelegram(luckyDrawTelegram(draw));
        sender.sendEmail(EMAIL_SUBJECT, "Lucky draw: " + gift(draw) + "\n\n" + visitor(draw.getVisitorId()) + " · " + time(draw.getSpunAt()));
    }

    @Async
    public void luckyDrawChoice(com.test.backend.entity.LuckyDraw draw) {
        sender.sendTelegram(luckyDrawChoiceTelegram(draw));
        sender.sendEmail(EMAIL_SUBJECT, "Lucky draw pick: " + gift(draw) + " → " + draw.getChoice() + "\n\n" + time(draw.getChoiceAt()));
    }

    String luckyDrawChoiceTelegram(com.test.backend.entity.LuckyDraw draw) {
        return "🛍️ <b>She picked</b>\n" + escape(gift(draw)) + " → <b>" + escape(draw.getChoice()) + "</b>\n\n" + time(draw.getChoiceAt());
    }

    String luckyDrawTelegram(com.test.backend.entity.LuckyDraw draw) {
        return "🎁 <b>She spun the wheel</b>\nWon: <b>" + escape(gift(draw)) + "</b>\n\n"
                + visitor(draw.getVisitorId()) + " · " + time(draw.getSpunAt());
    }

    private static String gift(com.test.backend.entity.LuckyDraw draw) {
        String emoji = draw.getEmoji() == null || draw.getEmoji().isBlank() ? "" : draw.getEmoji() + " ";
        return emoji + draw.getGift();
    }

    /** For the admin "send a test" button: runs now, reports each channel. */
    public Map<String, String> sendTest() {
        String when = time(Instant.now());
        Map<String, String> result = new LinkedHashMap<>();
        result.put("telegram", sender.sendTelegram("✅ <b>Test notification</b>\nTelegram is set up.\n" + when));
        result.put("email", sender.sendEmail("Test message", "Email delivery is working.\n" + when));
        return result;
    }

    String replyTelegram(ReplyDTO reply) {
        StringBuilder text = new StringBuilder("📬 <b>New reply</b>\n");
        if (reply.getReaction() != null) {
            text.append("Reaction: ").append(escape(reply.getReaction()));
            if (reply.getReactionLabel() != null) text.append(" ").append(escape(reply.getReactionLabel()));
            text.append("\n");
        }
        if (reply.getSeasonName() != null) {
            text.append("Favourite season: <b>").append(escape(reply.getSeasonName())).append("</b>\n");
        }
        if (reply.getMessage() != null) {
            text.append("\n<i>").append(escape(reply.getMessage())).append("</i>\n");
        }
        text.append("\n").append(visitor(reply.getVisitorId())).append(" · ").append(time(reply.getCreatedAt()));
        return text.toString();
    }

    String replyEmail(ReplyDTO reply) {
        StringBuilder text = new StringBuilder();
        if (reply.getReaction() != null) {
            text.append("Reaction: ").append(reply.getReaction());
            if (reply.getReactionLabel() != null) text.append(" ").append(reply.getReactionLabel());
            text.append("\n");
        }
        if (reply.getSeasonName() != null) text.append("Favourite season: ").append(reply.getSeasonName()).append("\n");
        if (reply.getMessage() != null) text.append("\nMessage:\n").append(reply.getMessage()).append("\n");
        text.append("\n").append(visitor(reply.getVisitorId())).append(" · ").append(time(reply.getCreatedAt()));
        return text.toString();
    }

    private synchronized boolean allowVisitAlert() {
        Instant now = Instant.now();
        Instant hourAgo = now.minus(Duration.ofHours(1));
        while (!recentVisitAlerts.isEmpty() && recentVisitAlerts.peekFirst().isBefore(hourAgo)) {
            recentVisitAlerts.pollFirst();
        }
        if (recentVisitAlerts.size() >= MAX_VISIT_ALERTS_PER_HOUR) {
            logger.info("Visit alert skipped: more than {} in the last hour", MAX_VISIT_ALERTS_PER_HOUR);
            return false;
        }
        recentVisitAlerts.addLast(now);
        return true;
    }

    private static String device(AnalyticsEvent event) {
        return event.getDevice() + " · " + event.getBrowser() + " · " + visitor(event.getVisitorId());
    }

    /** Same short id the admin Replies tab shows, so alerts and replies can be matched up. */
    private static String visitor(String visitorId) {
        return "visitor " + (visitorId == null ? "?" : visitorId.substring(0, Math.min(8, visitorId.length())));
    }

    private static String time(Instant instant) {
        return TIME.format(instant == null ? Instant.now() : instant) + " IST";
    }

    /** Telegram HTML mode: only these three characters need escaping. */
    static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
