package com.csvvalidator.service;

import com.csvvalidator.exception.CsvValidationException;
import com.csvvalidator.model.CsvValidationResult;
import com.csvvalidator.model.ValidatedRow;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class CsvValidationService {

    public static final String COL_NAME = "name";
    public static final String COL_EMAIL = "email";
    public static final String COL_DEPARTMENT = "department";

    private static final List<String> REQUIRED_COLUMNS = List.of(COL_NAME, COL_EMAIL, COL_DEPARTMENT);
    private static final Set<String> ALLOWED_DEPARTMENTS = Set.of("研发", "测试", "运营", "财务", "人事");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    public CsvValidationResult parseAndValidate(byte[] rawBytes) {
        return parseAndValidate(rawBytes, Set.of());
    }

    public CsvValidationResult parseAndValidate(byte[] rawBytes, Set<String> historicalValidEmails) {
        if (rawBytes == null || rawBytes.length == 0) {
            throw new CsvValidationException("上传的 CSV 文件为空，请上传包含表头的有效 CSV 文件");
        }

        Set<String> normalizedHistoryEmails = new HashSet<>();
        if (historicalValidEmails != null) {
            for (String histEmail : historicalValidEmails) {
                if (histEmail != null && !histEmail.isBlank()) {
                    normalizedHistoryEmails.add(histEmail.strip().toLowerCase(Locale.ROOT));
                }
            }
        }

        String decoded = decodeUtf8AllowingBom(rawBytes);
        String cleanedContent = removeBlankPhysicalLinesOutsideQuotes(decoded);
        if (cleanedContent.isEmpty()) {
            throw new CsvValidationException("上传的 CSV 文件为空，请上传包含表头的有效 CSV 文件");
        }

        List<CSVRecord> records = parseCsvRecords(cleanedContent);
        if (records.isEmpty()) {
            throw new CsvValidationException("上传的 CSV 文件为空，请上传包含表头的有效 CSV 文件");
        }

        CSVRecord headerRecord = records.get(0);
        Map<String, Integer> headerIndex = parseAndValidateHeader(headerRecord);
        int expectedColumnCount = headerRecord.size();

        int nameIdx = headerIndex.get(COL_NAME);
        int emailIdx = headerIndex.get(COL_EMAIL);
        int deptIdx = headerIndex.get(COL_DEPARTMENT);

        List<ValidatedRow> validatedRows = new ArrayList<>();
        Set<String> seenValidEmails = new HashSet<>();
        int validCount = 0;
        int invalidCount = 0;

        for (int i = 1; i < records.size(); i++) {
            CSVRecord record = records.get(i);
            int rowNumber = i;

            if (record.size() != expectedColumnCount) {
                throw new CsvValidationException(
                        "CSV 第 " + rowNumber + " 条数据列数与表头不一致（表头 " + expectedColumnCount
                                + " 列，实际 " + record.size() + " 列），请检查分隔符或字段内逗号是否使用双引号包裹"
                );
            }

            String name = cleanField(record.get(nameIdx));
            String email = cleanField(record.get(emailIdx));
            String department = cleanField(record.get(deptIdx));

            List<String> errors = new ArrayList<>();

            // 1. Check required fields and non-empty email format
            boolean nameEmpty = name.isEmpty();
            boolean emailEmpty = email.isEmpty();
            boolean emailFormatInvalid = !emailEmpty && !EMAIL_PATTERN.matcher(email).matches();
            boolean passedNameAndEmail = !nameEmpty && !emailEmpty && !emailFormatInvalid;

            if (nameEmpty) {
                errors.add("姓名不能为空");
            }
            if (emailEmpty) {
                errors.add("邮箱不能为空");
            }
            if (emailFormatInvalid) {
                errors.add("邮箱格式不正确");
            }

            // 2. Check department (optional; when non-empty must be in allowed set, displayed alongside other errors)
            if (!department.isEmpty() && !ALLOWED_DEPARTMENTS.contains(department)) {
                errors.add("部门不在允许范围内");
            }

            // 3. Deduplication (only when name & email passed required + format checks)
            // Priority: in-file deduplication first, then cross-history deduplication.
            if (passedNameAndEmail) {
                String normalizedEmail = email.toLowerCase(Locale.ROOT);
                if (seenValidEmails.contains(normalizedEmail)) {
                    errors.add("邮箱重复");
                } else if (normalizedHistoryEmails.contains(normalizedEmail)) {
                    // Fails history dedup -> invalid and does not occupy in-file email set
                    errors.add("邮箱在历史记录中已存在");
                } else {
                    // Occupies in-file email (even if department was invalid)
                    seenValidEmails.add(normalizedEmail);
                }
            }

            boolean valid = errors.isEmpty();
            if (valid) {
                validCount++;
            } else {
                invalidCount++;
            }

            validatedRows.add(new ValidatedRow(
                    rowNumber,
                    name,
                    email,
                    department,
                    valid,
                    List.copyOf(errors)
            ));
        }

        int totalCount = validatedRows.size();
        return new CsvValidationResult(totalCount, validCount, invalidCount, List.copyOf(validatedRows));
    }

    private String decodeUtf8AllowingBom(byte[] rawBytes) {
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            String text = decoder.decode(ByteBuffer.wrap(rawBytes)).toString();
            if (text.startsWith("\uFEFF")) {
                return text.substring(1);
            }
            return text;
        } catch (CharacterCodingException e) {
            throw new CsvValidationException("文件不是有效的 UTF-8 编码，请保存为 UTF-8 格式后重新上传", e);
        }
    }

    /**
     * Ignores completely empty physical lines and whitespace-only physical lines outside quotes,
     * while preserving delimiter-only rows like ",," and multi-line quoted values.
     */
    private String removeBlankPhysicalLinesOutsideQuotes(String content) {
        StringBuilder result = new StringBuilder(content.length());
        StringBuilder currentLine = new StringBuilder();
        boolean inQuotes = false;
        boolean lineStartedInQuotes = false;

        int len = content.length();
        for (int i = 0; i < len; i++) {
            char ch = content.charAt(i);
            if (ch == '\r' || ch == '\n') {
                if (ch == '\r' && i + 1 < len && content.charAt(i + 1) == '\n') {
                    i++;
                }
                appendLineIfNonBlank(result, currentLine, lineStartedInQuotes, inQuotes);
                currentLine.setLength(0);
                lineStartedInQuotes = inQuotes;
            } else {
                if (ch == '"') {
                    inQuotes = !inQuotes;
                }
                currentLine.append(ch);
            }
        }

        if (!currentLine.isEmpty()) {
            appendLineIfNonBlank(result, currentLine, lineStartedInQuotes, inQuotes);
        }

        return result.toString();
    }

    private void appendLineIfNonBlank(
            StringBuilder result,
            StringBuilder currentLine,
            boolean lineStartedInQuotes,
            boolean lineEndedInQuotes
    ) {
        boolean isBlankPhysicalLine = !lineStartedInQuotes && !lineEndedInQuotes && currentLine.toString().isBlank();
        if (!isBlankPhysicalLine) {
            if (!result.isEmpty()) {
                result.append('\n');
            }
            result.append(currentLine);
        }
    }

    private List<CSVRecord> parseCsvRecords(String content) {
        CSVFormat format = CSVFormat.RFC4180.builder()
                .setIgnoreEmptyLines(false)
                .setIgnoreSurroundingSpaces(true)
                .get();
        try (CSVParser parser = format.parse(new StringReader(content))) {
            return parser.getRecords();
        } catch (IOException | UncheckedIOException | IllegalStateException e) {
            throw new CsvValidationException("CSV 文件无法解析，请检查引号是否成对闭合或格式是否合法", e);
        }
    }

    private Map<String, Integer> parseAndValidateHeader(CSVRecord headerRecord) {
        Map<String, Integer> headerIndex = new HashMap<>();
        for (int i = 0; i < headerRecord.size(); i++) {
            String colName = cleanField(headerRecord.get(i));
            if (headerIndex.containsKey(colName)) {
                throw new CsvValidationException("CSV 表头包含重复列：" + colName);
            }
            headerIndex.put(colName, i);
        }

        List<String> missing = new ArrayList<>();
        for (String required : REQUIRED_COLUMNS) {
            if (!headerIndex.containsKey(required)) {
                missing.add(required);
            }
        }
        if (!missing.isEmpty()) {
            throw new CsvValidationException(
                    "CSV 表头缺少必需列：" + String.join("、", missing)
                            + "（表头区分大小写，必须包含 name、email、department）"
            );
        }

        return headerIndex;
    }

    private String cleanField(String value) {
        return value == null ? "" : value.strip();
    }
}
