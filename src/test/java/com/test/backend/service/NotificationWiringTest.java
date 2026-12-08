package com.test.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import com.test.backend.config.NotificationProperties;
import com.test.backend.controller.AdminNotificationController;

/**
 * Lets Spring itself build the notification beans, the way the app does on startup.
 * (The other tests create these classes by hand, which can't catch wiring mistakes.)
 */
class NotificationWiringTest {

    @Test
    void springCanCreateTheNotificationBeansFromSettings() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "app.notify.telegram-bot-token", "123:abc",
                    "app.notify.telegram-chat-id", "42",
                    "app.notify.email-to", "me@example.com")));
            context.register(NotificationProperties.class, NotificationSender.class, NotificationService.class,
                    AdminNotificationController.class);
            context.refresh();

            NotificationProperties properties = context.getBean(NotificationProperties.class);
            assertTrue(properties.telegramEnabled());
            assertFalse(properties.emailEnabled(), "no Resend key set, so email stays off");
            assertEquals("Notifications <onboarding@resend.dev>", properties.getEmailFrom());
            context.getBean(AdminNotificationController.class);
        }
    }

    @Test
    void everythingIsOffWhenNothingIsSet() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(
                NotificationProperties.class, NotificationSender.class, NotificationService.class)) {
            assertEquals(Map.of("telegram", "not configured", "email", "not configured"),
                    context.getBean(NotificationService.class).sendTest());
        }
    }
}
