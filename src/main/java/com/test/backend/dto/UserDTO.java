package com.test.backend.dto;

import java.time.LocalDate;
import java.util.List;

import lombok.Data;

@Data
public class UserDTO {
    private String id;
    private String name;
    private String dp;
    private String background;
    private int precedence;
    private String subtitle;
    private Boolean active = true;

    // Computed from the profile's active timeline items; never stored.
    private LocalDate firstDate;
    private LocalDate lastDate;
    private int memoryCount;
    private List<LocalDate> memoryDates;
}
