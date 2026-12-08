package com.test.backend.dto;

import java.time.Instant;

import lombok.Data;

@Data
public class ReplyDTO {
    private String id;
    private String visitorId;
    private String sessionId;
    private String reaction;
    /** What the reaction means, from the options config at the time (shown in admin and notifications). */
    private String reactionLabel;
    private String seasonUserId;
    private String seasonName;
    private String message;
    /** Sent from a browser signed in to admin (a test): saved, but no notification. */
    private boolean fromAdminDevice;
    private Instant createdAt;
}
