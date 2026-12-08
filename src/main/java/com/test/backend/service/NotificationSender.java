package com.test.backend.service;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.test.backend.config.NotificationProperties;

/**
 * Delivers a finished message: Telegram via the Bot API, email via Resend's HTTP API
 * (HTTP rather than SMTP, because Render's free plan blocks mail ports).
 * Each call returns a short status for the admin test button; failures are logged, never thrown.
 */
@Component
public class NotificationSender {

    public static final String SENT = "sent";
    public static final String NOT_CONFIGURED = "not configured";

    private static final Logger logger = LoggerFactory.getLogger(NotificationSender.class);
    private static final URI RESEND_URI = URI.create("https://api.resend.com/emails");

    private final NotificationProperties properties;
    private final RestClient client;

    /** The one Spring uses (marked, because a second constructor exists for tests). */
    @Autowired
    public NotificationSender(NotificationProperties properties) {
        this(properties, RestClient.builder().requestFactory(timeouts()).build());
    }

    /** For tests, with a client bound to a mock server. */
    NotificationSender(NotificationProperties properties, RestClient client) {
        this.properties = properties;
        this.client = client;
    }

    /** Sends Telegram-HTML text (only &lt;b&gt;, &lt;i&gt; and escaped text) to the configured chat. */
    public String sendTelegram(String html) {
        if (!properties.telegramEnabled()) return NOT_CONFIGURED;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chat_id", properties.getTelegramChatId());
        body.put("text", html);
        body.put("parse_mode", "HTML");
        body.put("disable_web_page_preview", true);
        // The token is part of the address; it is built here (not as a URI template, which would
        // encode its ':') and is never logged.
        URI uri = URI.create("https://api.telegram.org/bot" + properties.getTelegramBotToken() + "/sendMessage");
        return post("Telegram", () -> client.post().uri(uri).contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve().toBodilessEntity());
    }

    public String sendEmail(String subject, String text) {
        if (!properties.emailEnabled()) return NOT_CONFIGURED;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", properties.getEmailFrom());
        body.put("to", properties.emailRecipients());
        body.put("subject", subject);
        body.put("text", text);
        return post("Email", () -> client.post().uri(RESEND_URI)
                .header("Authorization", "Bearer " + properties.getResendApiKey())
                .contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve().toBodilessEntity());
    }

    private String post(String channel, Runnable call) {
        try {
            call.run();
            return SENT;
        } catch (RestClientResponseException exception) {
            // The service's own error text (e.g. "chat not found") helps setup; it never contains our secrets.
            String reason = exception.getResponseBodyAsString();
            reason = reason.length() > 200 ? reason.substring(0, 200) : reason;
            logger.warn("{} notification failed: HTTP {} {}", channel, exception.getStatusCode().value(), reason);
            return "failed (HTTP " + exception.getStatusCode().value() + ")";
        } catch (RestClientException exception) {
            // Not the message: for Telegram it would include the address, which holds the bot token.
            logger.warn("{} notification failed: {}", channel, exception.getClass().getSimpleName());
            return "failed (" + exception.getClass().getSimpleName() + ")";
        }
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return factory;
    }
}
