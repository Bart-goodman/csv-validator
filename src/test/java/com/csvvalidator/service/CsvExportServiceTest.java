package com.csvvalidator.service;

import com.csvvalidator.model.ValidatedRow;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CsvExportServiceTest {

    private final CsvExportService exportService = new CsvExportService();

    @Test
    void shouldExportValidAndInvalidCsvWithHeadersAndProperQuoting() {
        List<ValidatedRow> rows = List.of(
                new ValidatedRow(1, "孙七,实习", "sunqi@example.com", "研发", true, List.of()),
                new ValidatedRow(2, "", "bad-email", "财务", false, List.of("姓名不能为空", "邮箱格式不正确"))
        );

        String validCsv = new String(exportService.exportValidCsv(rows), StandardCharsets.UTF_8);
        assertThat(validCsv).isEqualTo(
                "name,email,department\n"
                        + "\"孙七,实习\",sunqi@example.com,研发\n"
        );

        String invalidCsv = new String(exportService.exportInvalidCsv(rows), StandardCharsets.UTF_8);
        assertThat(invalidCsv).isEqualTo(
                "name,email,department,row_number,error_reasons\n"
                        + "\"\",bad-email,财务,2,姓名不能为空；邮箱格式不正确\n"
        );
    }

    @Test
    void shouldExportHeaderOnlyCsvWhenNoRowsPresent() {
        String validCsv = new String(exportService.exportValidCsv(List.of()), StandardCharsets.UTF_8);
        String invalidCsv = new String(exportService.exportInvalidCsv(List.of()), StandardCharsets.UTF_8);

        assertThat(validCsv).isEqualTo("name,email,department\n");
        assertThat(invalidCsv).isEqualTo("name,email,department,row_number,error_reasons\n");
    }
}
