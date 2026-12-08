package com.test.backend.config;

import java.util.Arrays;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/**
 * Where notifications go (app.notify.* in application.yaml, filled from Render env vars).
 * A channel with missing settings is simply off; nothing fails because of it.
 */
@Component
public class NotificationProperties {

    private static final Logger logger = LoggerFactory.getLogger(NotificationProperties.class);

    @Value("${app.notify.telegram-bot-token:}")
    private String telegramBotToken;

    @Value("${app.notify.telegram-chat-id:}")
    private String telegramChatId;

    @Value("${app.notify.resend-api-key:}")
    private String resendApiKey;

    /** One address, or several separated by commas. */
    @Value("${app.notify.email-to:}")
    private String emailTo;

    @Value("${app.notify.email-from:Notifications <onboarding@resend.dev>}")
    private String emailFrom;

    /** The one Spring uses; the fields are then filled from app.notify.*. */
    @Autowired
    public NotificationProperties() {
    }

    /** For tests. */
    public NotificationProperties(String telegramBotToken, String telegramChatId, String resendApiKey,
            String emailTo, String emailFrom) {
        this.telegramBotToken = telegramBotToken;
        this.telegramChatId = telegramChatId;
        this.resendApiKey = resendApiKey;
        this.emailTo = emailTo;
        this.emailFrom = emailFrom;
    }

    @PostConstruct
    void logChannels() {
        // Only on/off: the values themselves are secrets and never logged.
        logger.info("Notifications: Telegram {}, email {}",
                telegramEnabled() ? "on" : "off (set TELEGRAM_BOT_TOKEN and TELEGRAM_CHAT_ID)",
                emailEnabled() ? "on" : "off (set RESEND_API_KEY and NOTIFY_EMAIL_TO)");
    }

    public boolean telegramEnabled() {
        return !isBlank(telegramBotToken) && !isBlank(telegramChatId);
    }

    public boolean emailEnabled() {
        return !isBlank(resendApiKey) && !emailRecipients().isEmpty();
    }

    public String getTelegramBotToken() {
        return telegramBotToken.trim();
    }

    public String getTelegramChatId() {
        return telegramChatId.trim();
    }

    public String getResendApiKey() {
        return resendApiKey.trim();
    }

    public List<String> emailRecipients() {
        if (isBlank(emailTo)) return List.of();
        return Arrays.stream(emailTo.split(",")).map(String::trim).filter(value -> !value.isEmpty()).toList();
    }

    public String getEmailFrom() {
        return isBlank(emailFrom) ? "Notifications <onboarding@resend.dev>" : emailFrom.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
