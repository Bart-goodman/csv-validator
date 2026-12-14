package com.csvvalidator.controller;

import com.csvvalidator.model.UploadDetailDto;
import com.csvvalidator.model.UploadSummaryDto;
import com.csvvalidator.service.UploadService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/uploads")
public class UploadController {

    private static final MediaType TEXT_CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final UploadService uploadService;

    public UploadController(UploadService uploadService) {
        this.uploadService = uploadService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadDetailDto> uploadCsv(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "deduplicateWithHistory", defaultValue = "false") boolean deduplicateWithHistory
    ) {
        UploadDetailDto detail = uploadService.uploadAndValidate(file, deduplicateWithHistory);
        return ResponseEntity.status(HttpStatus.CREATED).body(detail);
    }

    @GetMapping
    public List<UploadSummaryDto> listHistory() {
        return uploadService.listHistory();
    }

    @GetMapping("/{id}")
    public UploadDetailDto getUploadDetail(@PathVariable("id") long id) {
        return uploadService.getUploadDetail(id);
    }

    @GetMapping("/{id}/download/{type}")
    public ResponseEntity<byte[]> downloadResult(
            @PathVariable("id") long id,
            @PathVariable("type") String type
    ) {
        byte[] csvBytes = uploadService.exportCsv(id, type);
        String fileName = "valid".equalsIgnoreCase(type.trim()) ? "valid.csv" : "invalid.csv";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(
                ContentDisposition.attachment()
                        .filename(fileName, StandardCharsets.UTF_8)
                        .build()
        );
        return new ResponseEntity<>(csvBytes, headers, HttpStatus.OK);
    }
}
