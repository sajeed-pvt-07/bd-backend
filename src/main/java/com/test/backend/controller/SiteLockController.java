package com.test.backend.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.test.backend.service.SiteLockService;

import jakarta.servlet.http.HttpServletRequest;

@RestController
public class SiteLockController {

    private final SiteLockService siteLockService;

    public SiteLockController(SiteLockService siteLockService) {
        this.siteLockService = siteLockService;
    }

    @GetMapping("/api/v1/site-status")
    public Map<String, Object> status() {
        return siteLockService.status();
    }

    @PostMapping("/api/v1/site-status/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void checkPin(@RequestBody Map<String, String> body, HttpServletRequest request) {
        siteLockService.checkPin(body == null ? null : body.get("pin"), clientKey(request));
    }

    @GetMapping("/api/v1/admin/site-lock")
    public Map<String, Object> adminStatus() {
        return siteLockService.adminStatus();
    }

    /** Render sits behind a proxy, so the visitor's address is the first X-Forwarded-For entry. */
    private static String clientKey(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
