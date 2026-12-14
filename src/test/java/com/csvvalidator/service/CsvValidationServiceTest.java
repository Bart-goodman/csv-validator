package com.csvvalidator.service;

import com.csvvalidator.exception.CsvValidationException;
import com.csvvalidator.model.CsvValidationResult;
import com.csvvalidator.model.ValidatedRow;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvValidationServiceTest {

    private final CsvValidationService service = new CsvValidationService();

    @Test
    void shouldMatchOfficialSampleCsvExpectations() throws Exception {
        byte[] bytes = Files.readAllBytes(Path.of("samples/sample.csv"));
        CsvValidationResult result = service.parseAndValidate(bytes);

        assertThat(result.totalCount()).isEqualTo(6);
        assertThat(result.validCount()).isEqualTo(3);
        assertThat(result.invalidCount()).isEqualTo(3);
        assertThat(result.rows()).hasSize(6);

        // Row 1: valid
        ValidatedRow row1 = result.rows().get(0);
        assertThat(row1.rowNumber()).isEqualTo(1);
        assertThat(row1.name()).isEqualTo("张三");
        assertThat(row1.email()).isEqualTo("zhangsan@example.com");
        assertThat(row1.department()).isEqualTo("研发");
        assertThat(row1.valid()).isTrue();
        assertThat(row1.errors()).isEmpty();

        // Row 2: valid
        ValidatedRow row2 = result.rows().get(1);
        assertThat(row2.rowNumber()).isEqualTo(2);
        assertThat(row2.valid()).isTrue();

        // Row 3: duplicate email (case-insensitive after trimming spaces), original case preserved
        ValidatedRow row3 = result.rows().get(2);
        assertThat(row3.rowNumber()).isEqualTo(3);
        assertThat(row3.name()).isEqualTo("王五");
        assertThat(row3.email()).isEqualTo("ZHANGSAN@example.com");
        assertThat(row3.department()).isEqualTo("运营");
        assertThat(row3.valid()).isFalse();
        assertThat(row3.errors()).containsExactly("邮箱重复");

        // Row 4: missing name
        ValidatedRow row4 = result.rows().get(3);
        assertThat(row4.rowNumber()).isEqualTo(4);
        assertThat(row4.name()).isEmpty();
        assertThat(row4.email()).isEqualTo("empty@example.com");
        assertThat(row4.valid()).isFalse();
        assertThat(row4.errors()).containsExactly("姓名不能为空");

        // Row 5: invalid email format
        ValidatedRow row5 = result.rows().get(4);
        assertThat(row5.rowNumber()).isEqualTo(5);
        assertThat(row5.name()).isEqualTo("赵六");
        assertThat(row5.email()).isEqualTo("invalid-email");
        assertThat(row5.valid()).isFalse();
        assertThat(row5.errors()).containsExactly("邮箱格式不正确");

        // Row 6: quoted comma in name preserved and valid
        ValidatedRow row6 = result.rows().get(5);
        assertThat(row6.rowNumber()).isEqualTo(6);
        assertThat(row6.name()).isEqualTo("孙七,实习");
        assertThat(row6.email()).isEqualTo("sunqi@example.com");
        assertThat(row6.department()).isEqualTo("研发");
        assertThat(row6.valid()).isTrue();
        assertThat(row6.errors()).isEmpty();
    }

    @Test
    void shouldHandleRequiredFormatAndMultipleErrorsPerRow() {
        String csv = """
                name,email,department
                正常用户,ok@example.com,
                ,onlyemail@example.com,研发
                缺邮箱,,测试
                ,,
                ,not-an-email,财务
                """;

        CsvValidationResult result = service.parseAndValidate(csv.getBytes(StandardCharsets.UTF_8));

        assertThat(result.totalCount()).isEqualTo(5);
        assertThat(result.validCount()).isEqualTo(1);
        assertThat(result.invalidCount()).isEqualTo(4);

        // Department can be empty
        assertThat(result.rows().get(0).valid()).isTrue();
        assertThat(result.rows().get(0).department()).isEmpty();

        // Missing name only
        assertThat(result.rows().get(1).errors()).containsExactly("姓名不能为空");

        // Missing email only (should not report format error)
        assertThat(result.rows().get(2).errors()).containsExactly("邮箱不能为空");

        // Both missing (",," row still validated!)
        assertThat(result.rows().get(3).errors()).containsExactly("姓名不能为空", "邮箱不能为空");

        // Missing name AND invalid email format -> both errors
        assertThat(result.rows().get(4).errors()).containsExactly("姓名不能为空", "邮箱格式不正确");
    }

    @Test
    void shouldNotReserveEmailWhenFirstRowIsInvalid() {
        String csv = """
                name,email,department
                ,repeat@example.com,研发
                张三, REPEAT@Example.com ,测试
                李四,repeat@example.com,运营
                """;

        CsvValidationResult result = service.parseAndValidate(csv.getBytes(StandardCharsets.UTF_8));

        assertThat(result.totalCount()).isEqualTo(3);
        assertThat(result.validCount()).isEqualTo(1);
        assertThat(result.invalidCount()).isEqualTo(2);

        // Row 1 invalid (missing name) -> does not occupy repeat@example.com
        assertThat(result.rows().get(0).valid()).isFalse();
        assertThat(result.rows().get(0).errors()).containsExactly("姓名不能为空");

        // Row 2 valid and preserves trimmed original case
        assertThat(result.rows().get(1).valid()).isTrue();
        assertThat(result.rows().get(1).email()).isEqualTo("REPEAT@Example.com");

        // Row 3 duplicate of Row 2
        assertThat(result.rows().get(2).valid()).isFalse();
        assertThat(result.rows().get(2).errors()).containsExactly("邮箱重复");
    }

    @Test
    void shouldSupportUtf8BomBlankLinesQuotedCommasAndReorderedHeaders() {
        String csvWithBom = "\uFEFFdepartment,email,name\r\n"
                + "\r\n"
                + "   \t  \r\n"
                + " 研发 , \"alice@example.com\" , \"张,三\" \r\n"
                + ",,\r\n"
                + "   \r\n";

        CsvValidationResult result = service.parseAndValidate(csvWithBom.getBytes(StandardCharsets.UTF_8));

        assertThat(result.totalCount()).isEqualTo(2);
        assertThat(result.validCount()).isEqualTo(1);
        assertThat(result.invalidCount()).isEqualTo(1);

        ValidatedRow row1 = result.rows().get(0);
        assertThat(row1.rowNumber()).isEqualTo(1);
        assertThat(row1.name()).isEqualTo("张,三");
        assertThat(row1.email()).isEqualTo("alice@example.com");
        assertThat(row1.department()).isEqualTo("研发");
        assertThat(row1.valid()).isTrue();

        ValidatedRow row2 = result.rows().get(1);
        assertThat(row2.rowNumber()).isEqualTo(2);
        assertThat(row2.valid()).isFalse();
        assertThat(row2.errors()).containsExactly("姓名不能为空", "邮箱不能为空");
    }

    @Test
    void shouldProcessHeaderOnlyFileWithZeroCounts() {
        String csv = "name,email,department\n   \n";
        CsvValidationResult result = service.parseAndValidate(csv.getBytes(StandardCharsets.UTF_8));

        assertThat(result.totalCount()).isZero();
        assertThat(result.validCount()).isZero();
        assertThat(result.invalidCount()).isZero();
        assertThat(result.rows()).isEmpty();
    }

    @Test
    void shouldRejectEmptyAndWhitespaceOnlyFiles() {
        assertThatThrownBy(() -> service.parseAndValidate(new byte[0]))
                .isInstanceOf(CsvValidationException.class)
                .hasMessageContaining("为空");

        assertThatThrownBy(() -> service.parseAndValidate("\uFEFF  \r\n\t \n".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(CsvValidationException.class)
                .hasMessageContaining("为空");
    }

    @Test
    void shouldRejectMissingOrWrongCaseHeaders() {
        String missingDept = "name,email\n张三,a@b.com\n";
        assertThatThrownBy(() -> service.parseAndValidate(missingDept.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(CsvValidationException.class)
                .hasMessageContaining("department");

        String wrongCase = "Name,email,department\n张三,a@b.com,研发\n";
        assertThatThrownBy(() -> service.parseAndValidate(wrongCase.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(CsvValidationException.class)
                .hasMessageContaining("name");
    }

    @Test
    void shouldRejectMalformedCsvAndInvalidUtf8() {
        String unclosedQuote = "name,email,department\n\"张三,a@b.com,研发\n";
        assertThatThrownBy(() -> service.parseAndValidate(unclosedQuote.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(CsvValidationException.class)
                .hasMessageContaining("无法解析");

        byte[] invalidUtf8 = new byte[]{(byte) 0xFF, (byte) 0xFE, 0x00, 0x01};
        assertThatThrownBy(() -> service.parseAndValidate(invalidUtf8))
                .isInstanceOf(CsvValidationException.class)
                .hasMessageContaining("UTF-8");

        String badColumnCount = "name,email,department\n孙七,实习,sunqi@example.com,研发\n";
        assertThatThrownBy(() -> service.parseAndValidate(badColumnCount.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(CsvValidationException.class)
                .hasMessageContaining("列数与表头不一致");
    }

    @Test
    void shouldValidateSupplementarySampleFiles() throws Exception {
        // samples/edge_cases.csv: 7 data rows -> 1 valid (row 2), 6 invalid (row 7 department "研发,一部" not in allowed set)
        CsvValidationResult edgeResult = service.parseAndValidate(Files.readAllBytes(Path.of("samples/edge_cases.csv")));
        assertThat(edgeResult.totalCount()).isEqualTo(7);
        assertThat(edgeResult.validCount()).isEqualTo(1);
        assertThat(edgeResult.invalidCount()).isEqualTo(6);
        assertThat(edgeResult.rows().get(0).errors()).containsExactly("姓名不能为空");
        assertThat(edgeResult.rows().get(1).valid()).isTrue();
        assertThat(edgeResult.rows().get(1).email()).isEqualTo("FIRST-INVALID@example.com");
        assertThat(edgeResult.rows().get(2).errors()).containsExactly("邮箱重复");
        assertThat(edgeResult.rows().get(3).errors()).containsExactly("姓名不能为空", "邮箱不能为空");
        assertThat(edgeResult.rows().get(4).errors()).containsExactly("姓名不能为空", "邮箱格式不正确");
        assertThat(edgeResult.rows().get(5).valid()).isFalse();
        assertThat(edgeResult.rows().get(5).errors()).containsExactly("邮箱格式不正确");
        assertThat(edgeResult.rows().get(6).valid()).isFalse();
        assertThat(edgeResult.rows().get(6).department()).isEqualTo("研发,一部");
        assertThat(edgeResult.rows().get(6).name()).isEqualTo("孙七,实习");
        assertThat(edgeResult.rows().get(6).errors()).containsExactly("部门不在允许范围内");

        // samples/header_only.csv -> 0/0/0
        CsvValidationResult headerOnly = service.parseAndValidate(Files.readAllBytes(Path.of("samples/header_only.csv")));
        assertThat(headerOnly.totalCount()).isZero();
        assertThat(headerOnly.validCount()).isZero();
        assertThat(headerOnly.invalidCount()).isZero();

        // samples/missing_column.csv -> throws CsvValidationException
        byte[] missingColBytes = Files.readAllBytes(Path.of("samples/missing_column.csv"));
        assertThatThrownBy(() -> service.parseAndValidate(missingColBytes))
                .isInstanceOf(CsvValidationException.class)
                .hasMessageContaining("department");
    }

    @Test
    void shouldValidateAllowedDepartmentsAndReserveEmailWhenOnlyDepartmentInvalid() {
        String csv = """
                name,email,department
                张三,a@example.com,研发
                李四,b@example.com,人事
                王五,c@example.com,
                赵六,d@example.com,行政
                钱七,D@EXAMPLE.COM,测试
                ,e@example.com,后勤
                """;

        CsvValidationResult result = service.parseAndValidate(csv.getBytes(StandardCharsets.UTF_8));

        assertThat(result.totalCount()).isEqualTo(6);
        assertThat(result.validCount()).isEqualTo(3);
        assertThat(result.invalidCount()).isEqualTo(3);

        // Allowed departments & empty department are valid
        assertThat(result.rows().get(0).valid()).isTrue();
        assertThat(result.rows().get(1).valid()).isTrue();
        assertThat(result.rows().get(2).valid()).isTrue();

        // Row 4: disallowed department -> invalid, but occupies d@example.com
        assertThat(result.rows().get(3).valid()).isFalse();
        assertThat(result.rows().get(3).errors()).containsExactly("部门不在允许范围内");

        // Row 5: same email as row 4 -> duplicate email
        assertThat(result.rows().get(4).valid()).isFalse();
        assertThat(result.rows().get(4).errors()).containsExactly("邮箱重复");

        // Row 6: missing name + disallowed department -> both errors displayed together
        assertThat(result.rows().get(5).valid()).isFalse();
        assertThat(result.rows().get(5).errors()).containsExactly("姓名不能为空", "部门不在允许范围内");
    }

    @Test
    void shouldDeduplicateAgainstHistoryWithLowerPriorityThanInFileAndNotOccupyOnHistoryFailure() {
        String csv = """
                name,email,department
                张三,hist@example.com,研发
                李四,HIST@example.com,测试
                王五,fresh@example.com,运营
                赵六,FRESH@example.com,财务
                """;

        CsvValidationResult result = service.parseAndValidate(
                csv.getBytes(StandardCharsets.UTF_8),
                Set.of("hist@example.com")
        );

        assertThat(result.totalCount()).isEqualTo(4);
        assertThat(result.validCount()).isEqualTo(1);
        assertThat(result.invalidCount()).isEqualTo(3);

        // Row 1 & Row 2: both hit history (row 1 fails history check so does not occupy in-file email)
        assertThat(result.rows().get(0).errors()).containsExactly("邮箱在历史记录中已存在");
        assertThat(result.rows().get(1).errors()).containsExactly("邮箱在历史记录中已存在");

        // Row 3 valid, Row 4 duplicates Row 3 in-file
        assertThat(result.rows().get(2).valid()).isTrue();
        assertThat(result.rows().get(3).errors()).containsExactly("邮箱重复");
    }
}
