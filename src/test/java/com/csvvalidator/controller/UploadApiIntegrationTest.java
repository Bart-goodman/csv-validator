package com.csvvalidator.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class UploadApiIntegrationTest {

    @TempDir
    static Path tempDir;

    @DynamicPropertySource
    static void overrideDatasource(DynamicPropertyRegistry registry) {
        Path dbPath = tempDir.resolve("api-test.db");
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + dbPath.toAbsolutePath());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldUploadSampleViewHistoryDetailAndDownloadValidInvalidCsv() throws Exception {
        byte[] sampleBytes = Files.readAllBytes(Path.of("samples/sample.csv"));
        MockMultipartFile sampleFile = new MockMultipartFile(
                "file", "sample.csv", "text/csv", sampleBytes
        );

        MvcResult uploadResult = mockMvc.perform(multipart("/api/uploads").file(sampleFile))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fileName").value("sample.csv"))
                .andExpect(jsonPath("$.totalCount").value(6))
                .andExpect(jsonPath("$.validCount").value(3))
                .andExpect(jsonPath("$.invalidCount").value(3))
                .andExpect(jsonPath("$.rows.length()").value(6))
                .andExpect(jsonPath("$.rows[2].email").value("ZHANGSAN@example.com"))
                .andExpect(jsonPath("$.rows[2].valid").value(false))
                .andExpect(jsonPath("$.rows[2].errors[0]").value("邮箱重复"))
                .andExpect(jsonPath("$.rows[5].name").value("孙七,实习"))
                .andExpect(jsonPath("$.rows[5].valid").value(true))
                .andReturn();

        JsonNode body = objectMapper.readTree(uploadResult.getResponse().getContentAsString(StandardCharsets.UTF_8));
        long uploadId = body.get("id").asLong();

        // History detail endpoint returns the same rows
        mockMvc.perform(get("/api/uploads/{id}", uploadId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(uploadId))
                .andExpect(jsonPath("$.rows.length()").value(6));

        // Download valid.csv
        MvcResult validDownload = mockMvc.perform(get("/api/uploads/{id}/download/valid", uploadId))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("valid.csv")))
                .andReturn();
        String validCsv = validDownload.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(validCsv).isEqualTo(
                "name,email,department\n"
                        + "张三,zhangsan@example.com,研发\n"
                        + "李四,lisi@example.com,测试\n"
                        + "\"孙七,实习\",sunqi@example.com,研发\n"
        );

        // Download invalid.csv
        MvcResult invalidDownload = mockMvc.perform(get("/api/uploads/{id}/download/invalid", uploadId))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("invalid.csv")))
                .andReturn();
        String invalidCsv = invalidDownload.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(invalidCsv).isEqualTo(
                "name,email,department,row_number,error_reasons\n"
                        + "王五,ZHANGSAN@example.com,运营,3,邮箱重复\n"
                        + "\"\",empty@example.com,研发,4,姓名不能为空\n"
                        + "赵六,invalid-email,财务,5,邮箱格式不正确\n"
        );
    }

    @Test
    void shouldHandleHeaderOnlyCsvAndKeepReverseChronologicalHistoryWithoutFailedUploads() throws Exception {
        // Record initial history count
        MvcResult beforeList = mockMvc.perform(get("/api/uploads"))
                .andExpect(status().isOk())
                .andReturn();
        int initialCount = objectMapper.readTree(beforeList.getResponse().getContentAsString(StandardCharsets.UTF_8)).size();

        // Upload failing files -> must return 400 and NOT create history records
        MockMultipartFile emptyFile = new MockMultipartFile("file", "empty.csv", "text/csv", new byte[0]);
        mockMvc.perform(multipart("/api/uploads").file(emptyFile))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("为空")));

        MockMultipartFile missingCol = new MockMultipartFile(
                "file", "missing.csv", "text/csv", "name,email\n张三,a@b.com\n".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/uploads").file(missingCol))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("department")));

        MockMultipartFile brokenCsv = new MockMultipartFile(
                "file", "broken.csv", "text/csv", "name,email,department\n\"unclosed,a@b.com,研发\n".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/uploads").file(brokenCsv))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("无法解析")));

        // Verify history count unchanged after 3 failures
        MvcResult afterFailures = mockMvc.perform(get("/api/uploads"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(afterFailures.getResponse().getContentAsString(StandardCharsets.UTF_8)).size())
                .isEqualTo(initialCount);

        // Upload valid header-only file -> 0/0/0, header-only downloads, added to top of history
        MockMultipartFile headerOnly = new MockMultipartFile(
                "file", "header_only.csv", "text/csv", "name,email,department\n".getBytes(StandardCharsets.UTF_8)
        );
        MvcResult headerResult = mockMvc.perform(multipart("/api/uploads").file(headerOnly))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalCount").value(0))
                .andExpect(jsonPath("$.validCount").value(0))
                .andExpect(jsonPath("$.invalidCount").value(0))
                .andReturn();

        long headerUploadId = objectMapper
                .readTree(headerResult.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("id").asLong();

        // Download header-only valid & invalid CSVs
        MvcResult validHeaderOnly = mockMvc.perform(get("/api/uploads/{id}/download/valid", headerUploadId))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(validHeaderOnly.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo("name,email,department\n");

        MvcResult invalidHeaderOnly = mockMvc.perform(get("/api/uploads/{id}/download/invalid", headerUploadId))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(invalidHeaderOnly.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo("name,email,department,row_number,error_reasons\n");

        // Newest upload appears first in history list
        mockMvc.perform(get("/api/uploads"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(headerUploadId))
                .andExpect(jsonPath("$[0].fileName").value("header_only.csv"));
    }

    @Test
    void shouldReturn404ForUnknownHistoryId() throws Exception {
        mockMvc.perform(get("/api/uploads/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void shouldSupportCrossHistoryDeduplicationOnlyAgainstHistoricalValidEmails() throws Exception {
        String batch1 = """
                name,email,department
                历史有效,history-ok@example.com,研发
                ,history-invalid@example.com,测试
                """;
        MockMultipartFile file1 = new MockMultipartFile(
                "file", "batch1.csv", "text/csv", batch1.getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/uploads").file(file1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validCount").value(1))
                .andExpect(jsonPath("$.invalidCount").value(1));

        String batch2 = """
                name,email,department
                重复历史有效,HISTORY-OK@example.com,运营
                复用历史无效邮箱,history-invalid@example.com,财务
                新邮箱一,brandnew@example.com,人事
                新邮箱二,BRANDNEW@example.com,研发
                非法部门,deptbad@example.com,行政
                """;
        MockMultipartFile file2 = new MockMultipartFile(
                "file", "batch2.csv", "text/csv", batch2.getBytes(StandardCharsets.UTF_8)
        );

        // With deduplicateWithHistory=true
        mockMvc.perform(multipart("/api/uploads").file(file2).param("deduplicateWithHistory", "true"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalCount").value(5))
                .andExpect(jsonPath("$.validCount").value(2))
                .andExpect(jsonPath("$.invalidCount").value(3))
                .andExpect(jsonPath("$.rows[0].errors[0]").value("邮箱在历史记录中已存在"))
                .andExpect(jsonPath("$.rows[1].valid").value(true))
                .andExpect(jsonPath("$.rows[2].valid").value(true))
                .andExpect(jsonPath("$.rows[3].errors[0]").value("邮箱重复"))
                .andExpect(jsonPath("$.rows[4].errors[0]").value("部门不在允许范围内"));

        // Default deduplicateWithHistory=false allows history-ok@example.com again
        String batch3 = "name,email,department\n允许重复,history-ok@example.com,研发\n";
        MockMultipartFile file3 = new MockMultipartFile(
                "file", "batch3.csv", "text/csv", batch3.getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/uploads").file(file3))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.validCount").value(1))
                .andExpect(jsonPath("$.invalidCount").value(0));
    }
}
