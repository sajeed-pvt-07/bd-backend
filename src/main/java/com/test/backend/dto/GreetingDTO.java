package com.test.backend.dto;

import lombok.Data;

@Data
public class GreetingDTO {

    private String id;
    private String userId;
    private String message;
    private Boolean active = true;
    /** Photos of a handwritten letter, in page order (images bucket, greetings/). Empty = text letter. */
    private java.util.List<String> letterImages = new java.util.ArrayList<>();
}
