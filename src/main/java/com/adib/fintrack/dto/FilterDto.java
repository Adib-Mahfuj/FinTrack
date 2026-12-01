package com.adib.fintrack.dto;

import lombok.Data;

import java.time.LocalDate;

@Data
public class FilterDto {

    private String type;
    private LocalDate startDate;
    private LocalDate endDate;
    private String keyword;
    private String sortField; //date, amount, name
    private String sortOrder; //asc or dsc
    private Integer page;     // 0-based, filter endpoint only
    private Integer size;     // capped by the server, filter endpoint only
}