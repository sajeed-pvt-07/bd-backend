package com.test.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.test.backend.config.NotificationProperties;

class NotificationSenderTest {

    private static final NotificationProperties CONFIGURED = new NotificationProperties(
            "123456:ABC-def_ghi", "987654", "re_test_key", "me@example.com, backup@example.com",
            "Notifications <onboarding@resend.dev>");

    @Test
    void postsToTelegramWithTheChatAndHtmlMode() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.telegram.org/bot123456:ABC-def_ghi/sendMessage"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.chat_id").value("987654"))
                .andExpect(jsonPath("$.parse_mode").value("HTML"))
                .andExpect(jsonPath("$.text").value("Hi <b>there</b>"))
                .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));

        assertEquals("sent", new NotificationSender(CONFIGURED, builder.build()).sendTelegram("Hi <b>there</b>"));
        server.verify();
    }

    @Test
    void sendsEmailThroughResendToEveryRecipient() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(header("Authorization", "Bearer re_test_key"))
                .andExpect(jsonPath("$.to[0]").value("me@example.com"))
                .andExpect(jsonPath("$.to[1]").value("backup@example.com"))
                .andExpect(jsonPath("$.subject").value("Subject"))
                .andExpect(jsonPath("$.text").value("Body"))
                .andRespond(withSuccess("{\"id\":\"x\"}", MediaType.APPLICATION_JSON));

        assertEquals("sent", new NotificationSender(CONFIGURED, builder.build()).sendEmail("Subject", "Body"));
        server.verify();
    }

    @Test
    void reportsAFailureInsteadOfThrowing() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.telegram.org/bot123456:ABC-def_ghi/sendMessage"))
                .andRespond(withBadRequest().body("{\"ok\":false,\"description\":\"Bad Request: chat not found\"}"));

        assertEquals("failed (HTTP 400)", new NotificationSender(CONFIGURED, builder.build()).sendTelegram("Hi"));
    }

    @Test
    void staysQuietWhenNotSetUp() {
        NotificationProperties empty = new NotificationProperties("", "", "", "", "");
        NotificationSender sender = new NotificationSender(empty, RestClient.builder().build());
        assertEquals("not configured", sender.sendTelegram("Hi"));
        assertEquals("not configured", sender.sendEmail("S", "B"));
    }
}
