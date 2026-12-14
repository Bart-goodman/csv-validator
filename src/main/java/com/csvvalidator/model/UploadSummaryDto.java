package com.csvvalidator.model;

public record UploadSummaryDto(
        long id,
        String fileName,
        String uploadedAt,
        int totalCount,
        int validCount,
        int invalidCount
) {
}
