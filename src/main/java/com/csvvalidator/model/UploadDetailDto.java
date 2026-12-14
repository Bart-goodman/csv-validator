package com.csvvalidator.model;

import java.util.List;

public record UploadDetailDto(
        long id,
        String fileName,
        String uploadedAt,
        int totalCount,
        int validCount,
        int invalidCount,
        List<ValidatedRow> rows
) {
}
