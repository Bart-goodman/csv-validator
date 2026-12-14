package com.csvvalidator.service;

import com.csvvalidator.exception.CsvValidationException;
import com.csvvalidator.exception.ResourceNotFoundException;
import com.csvvalidator.model.CsvValidationResult;
import com.csvvalidator.model.UploadDetailDto;
import com.csvvalidator.model.UploadSummaryDto;
import com.csvvalidator.repository.UploadHistoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class UploadService {

    private static final DateTimeFormatter TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final CsvValidationService csvValidationService;
    private final CsvExportService csvExportService;
    private final UploadHistoryRepository uploadHistoryRepository;

    public UploadService(
            CsvValidationService csvValidationService,
            CsvExportService csvExportService,
            UploadHistoryRepository uploadHistoryRepository
    ) {
        this.csvValidationService = csvValidationService;
        this.csvExportService = csvExportService;
        this.uploadHistoryRepository = uploadHistoryRepository;
    }

    @Transactional
    public UploadDetailDto uploadAndValidate(MultipartFile file) {
        return uploadAndValidate(file, false);
    }

    @Transactional
    public UploadDetailDto uploadAndValidate(MultipartFile file, boolean deduplicateWithHistory) {
        if (file == null || file.isEmpty()) {
            throw new CsvValidationException("上传的 CSV 文件为空，请选择非空的 CSV 文件");
        }

        byte[] rawBytes;
        try {
            rawBytes = file.getBytes();
        } catch (IOException e) {
            throw new CsvValidationException("读取上传文件失败，请重试", e);
        }

        Set<String> historicalValidEmails = deduplicateWithHistory
                ? uploadHistoryRepository.findAllValidEmailsLowercase()
                : Set.of();

        CsvValidationResult result = csvValidationService.parseAndValidate(rawBytes, historicalValidEmails);

        String fileName = sanitizeFileName(file.getOriginalFilename());
        String uploadedAt = LocalDateTime.now().format(TIMESTAMP_FORMATTER);
        long uploadId = uploadHistoryRepository.saveUpload(fileName, uploadedAt, result);

        return new UploadDetailDto(
                uploadId,
                fileName,
                uploadedAt,
                result.totalCount(),
                result.validCount(),
                result.invalidCount(),
                result.rows()
        );
    }

    public List<UploadSummaryDto> listHistory() {
        return uploadHistoryRepository.findAllSummaries();
    }

    public UploadDetailDto getUploadDetail(long uploadId) {
        return uploadHistoryRepository.findDetailById(uploadId)
                .orElseThrow(() -> new ResourceNotFoundException("未找到对应的历史记录（ID=" + uploadId + "）"));
    }

    public byte[] exportCsv(long uploadId, String type) {
        String normalizedType = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
        if (!"valid".equals(normalizedType) && !"invalid".equals(normalizedType)) {
            throw new CsvValidationException("不支持的下载类型，仅支持 valid 或 invalid");
        }

        UploadDetailDto detail = getUploadDetail(uploadId);
        return "valid".equals(normalizedType)
                ? csvExportService.exportValidCsv(detail.rows())
                : csvExportService.exportInvalidCsv(detail.rows());
    }

    private String sanitizeFileName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            return "uploaded.csv";
        }
        String normalized = originalName.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        return baseName.isBlank() ? "uploaded.csv" : baseName.strip();
    }
}
