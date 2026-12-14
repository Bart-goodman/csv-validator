package com.csvvalidator.service;

import com.csvvalidator.model.ValidatedRow;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Service
public class CsvExportService {

    private static final String[] VALID_HEADERS = {"name", "email", "department"};
    private static final String[] INVALID_HEADERS = {"name", "email", "department", "row_number", "error_reasons"};

    public byte[] exportValidCsv(List<ValidatedRow> rows) {
        StringWriter writer = new StringWriter();
        CSVFormat format = CSVFormat.RFC4180.builder()
                .setHeader(VALID_HEADERS)
                .setRecordSeparator("\n")
                .get();
        try (CSVPrinter printer = new CSVPrinter(writer, format)) {
            for (ValidatedRow row : rows) {
                if (row.valid()) {
                    printer.printRecord(row.name(), row.email(), row.department());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("导出 valid.csv 失败", e);
        }
        return writer.toString().getBytes(StandardCharsets.UTF_8);
    }

    public byte[] exportInvalidCsv(List<ValidatedRow> rows) {
        StringWriter writer = new StringWriter();
        CSVFormat format = CSVFormat.RFC4180.builder()
                .setHeader(INVALID_HEADERS)
                .setRecordSeparator("\n")
                .get();
        try (CSVPrinter printer = new CSVPrinter(writer, format)) {
            for (ValidatedRow row : rows) {
                if (!row.valid()) {
                    String joinedErrors = String.join("；", row.errors());
                    printer.printRecord(
                            row.name(),
                            row.email(),
                            row.department(),
                            row.rowNumber(),
                            joinedErrors
                    );
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("导出 invalid.csv 失败", e);
        }
        return writer.toString().getBytes(StandardCharsets.UTF_8);
    }
}
