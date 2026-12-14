package com.csvvalidator.controller;

import com.csvvalidator.CsvValidatorApplication;
import com.csvvalidator.model.UploadDetailDto;
import com.csvvalidator.model.UploadSummaryDto;
import com.csvvalidator.service.UploadService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PersistenceRestartTest {

    @Test
    void shouldPreserveHistoryDetailAndDownloadsAcrossServiceRestart(@TempDir Path tempDir) throws Exception {
        Path dbFile = tempDir.resolve("restart-check.db");
        String dbUrl = "jdbc:sqlite:" + dbFile.toAbsolutePath();
        byte[] sampleBytes = Files.readAllBytes(Path.of("samples/sample.csv"));

        long savedUploadId;

        // First server lifecycle: upload sample.csv
        try (ConfigurableApplicationContext firstContext = new SpringApplicationBuilder(CsvValidatorApplication.class)
                .run("--server.port=0", "--spring.datasource.url=" + dbUrl)) {
            UploadService uploadService = firstContext.getBean(UploadService.class);
            MockMultipartFile file = new MockMultipartFile("file", "sample.csv", "text/csv", sampleBytes);
            UploadDetailDto created = uploadService.uploadAndValidate(file);
            savedUploadId = created.id();
            assertThat(created.totalCount()).isEqualTo(6);
        }

        // Second server lifecycle (after shutdown & restart): query history, detail, and re-download
        try (ConfigurableApplicationContext secondContext = new SpringApplicationBuilder(CsvValidatorApplication.class)
                .run("--server.port=0", "--spring.datasource.url=" + dbUrl)) {
            UploadService uploadService = secondContext.getBean(UploadService.class);

            List<UploadSummaryDto> history = uploadService.listHistory();
            assertThat(history).hasSize(1);
            assertThat(history.get(0).id()).isEqualTo(savedUploadId);
            assertThat(history.get(0).fileName()).isEqualTo("sample.csv");

            UploadDetailDto detail = uploadService.getUploadDetail(savedUploadId);
            assertThat(detail.totalCount()).isEqualTo(6);
            assertThat(detail.validCount()).isEqualTo(3);
            assertThat(detail.invalidCount()).isEqualTo(3);
            assertThat(detail.rows()).hasSize(6);
            assertThat(detail.rows().get(5).name()).isEqualTo("孙七,实习");

            String validCsv = new String(uploadService.exportCsv(savedUploadId, "valid"), StandardCharsets.UTF_8);
            assertThat(validCsv).contains("\"孙七,实习\",sunqi@example.com,研发");

            String invalidCsv = new String(uploadService.exportCsv(savedUploadId, "invalid"), StandardCharsets.UTF_8);
            assertThat(invalidCsv).contains("王五,ZHANGSAN@example.com,运营,3,邮箱重复");
        }
    }
}
