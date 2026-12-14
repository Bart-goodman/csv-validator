package com.csvvalidator.model;

import java.util.List;

public record CsvValidationResult(
        int totalCount,
        int validCount,
        int invalidCount,
        List<ValidatedRow> rows
) {
}
