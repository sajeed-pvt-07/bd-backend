package com.test.backend.entity;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "greetings")
@Data
public class Greeting {

    @Id
    private String id;
    private String userId;
    private String message;
    private Boolean active = true;
    /** Photos of a handwritten letter, in page order (images bucket, greetings/). Empty = text letter. */
    private java.util.List<String> letterImages = new java.util.ArrayList<>();

}
