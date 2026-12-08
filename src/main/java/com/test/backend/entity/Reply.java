package com.test.backend.entity;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import lombok.Data;

/** What she wrote back from the write-back page: any mix of a reaction, a favourite season and a message. */
@Data
@Document(collection = "replies")
public class Reply {

    @Id
    private String id;
    @Indexed
    private String visitorId;
    private String sessionId;
    private String reaction;
    /** What the reaction means, from the options config at the time (shown in admin and notifications). */
    private String reactionLabel;
    /** The profile she picked as her favourite season, and its name at the time (kept if the profile is renamed later). */
    private String seasonUserId;
    private String seasonName;
    private String message;
    @Indexed
    /** Sent from a browser signed in to admin (a test): saved, but no notification. */
    private boolean fromAdminDevice;
    private Instant createdAt;
}
