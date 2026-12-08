package com.test.backend.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.test.backend.service.NotificationService;

@RestController
@RequestMapping("/api/v1/admin/notifications")
public class AdminNotificationController {

    private final NotificationService notificationService;

    public AdminNotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /** Sends one test message per channel and says how each went ("sent", "not configured", "failed (…)"). */
    @PostMapping("/test")
    public Map<String, String> sendTest() {
        return notificationService.sendTest();
    }
}
