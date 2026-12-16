package com.test.backend.controller;

import com.test.backend.service.LuckyDrawService;
import com.test.backend.service.LuckyDrawService.SpinResult;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * Public: see the saved spin, spin the wheel. Admin (under /api/v1/admin): view and reset.
 * A GET with no saved spin answers 204.
 */
@RestController
public class LuckyDrawController {

    public record SpinRequest(String visitorId, boolean fromAdminDevice) {
    }

    public record ChoiceRequest(String choice, boolean fromAdminDevice) {
    }

    private final LuckyDrawService service;

    public LuckyDrawController(LuckyDrawService service) {
        this.service = service;
    }

    @GetMapping({"/api/v1/lucky-draw", "/api/v1/admin/lucky-draw"})
    public ResponseEntity<SpinResult> current() {
        return service.current().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/api/v1/lucky-draw/spin")
    public SpinResult spin(@RequestBody(required = false) SpinRequest request) {
        String visitorId = request == null || request.visitorId() == null ? null
                : request.visitorId().substring(0, Math.min(64, request.visitorId().length()));
        return service.spin(visitorId, request != null && request.fromAdminDevice());
    }

    /** Her pick for a gift with choices (which store for the gift card…). */
    @PostMapping("/api/v1/lucky-draw/choice")
    public ResponseEntity<SpinResult> choose(@RequestBody ChoiceRequest request) {
        SpinResult result = service.choose(request.choice(), request.fromAdminDevice());
        return result == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(result);
    }

    @DeleteMapping("/api/v1/admin/lucky-draw")
    public ResponseEntity<Void> reset() {
        service.reset();
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> refused(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", e.getReason() == null ? "" : e.getReason()));
    }
}
