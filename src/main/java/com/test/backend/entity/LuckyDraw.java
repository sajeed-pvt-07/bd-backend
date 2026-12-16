package com.test.backend.entity;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** The one saved lucky-draw spin: the first real spin is final (admin can reset it). */
@Document(collection = "lucky_draw")
@Data
public class LuckyDraw {

    public static final String SINGLE_ID = "the-spin";

    @Id
    private String id = SINGLE_ID;
    /** Position of the won gift in the lucky-draw-gifts list at spin time. */
    private int giftIndex;
    private String emoji;
    private String gift;
    private String imageUrl;
    private Instant spunAt;
    private String visitorId;
    /** For gifts with choices (e.g. which store's gift card): what she picked or typed. */
    private String choice;
    private Instant choiceAt;
    /** How many times the pick was changed (capped, the endpoint is public). */
    private int choiceChanges;
}
