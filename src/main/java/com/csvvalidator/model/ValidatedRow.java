package com.csvvalidator.model;

import java.util.List;

public record ValidatedRow(
        int rowNumber,
        String name,
        String email,
        String department,
        boolean valid,
        List<String> errors
) {
}
