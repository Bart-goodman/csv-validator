package com.csvvalidator.repository;

import com.csvvalidator.model.CsvValidationResult;
import com.csvvalidator.model.UploadDetailDto;
import com.csvvalidator.model.UploadSummaryDto;
import com.csvvalidator.model.ValidatedRow;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public class UploadHistoryRepository {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public UploadHistoryRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public long saveUpload(String fileName, String uploadedAt, CsvValidationResult result) {
        jdbcTemplate.update(
                """
                INSERT INTO upload_history (file_name, uploaded_at, total_count, valid_count, invalid_count)
                VALUES (?, ?, ?, ?, ?)
                """,
                fileName,
                uploadedAt,
                result.totalCount(),
                result.validCount(),
                result.invalidCount()
        );

        Long uploadId = jdbcTemplate.queryForObject("SELECT last_insert_rowid()", Long.class);
        if (uploadId == null) {
            throw new IllegalStateException("保存上传记录失败，未获取到记录 ID");
        }

        List<ValidatedRow> rows = result.rows();
        if (!rows.isEmpty()) {
            jdbcTemplate.batchUpdate(
                    """
                    INSERT INTO upload_record (
                        upload_id, row_number, name, email, department, is_valid, error_reasons_json
                    ) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    new BatchPreparedStatementSetter() {
                        @Override
                        public void setValues(PreparedStatement ps, int i) throws SQLException {
                            ValidatedRow row = rows.get(i);
                            ps.setLong(1, uploadId);
                            ps.setInt(2, row.rowNumber());
                            ps.setString(3, row.name());
                            ps.setString(4, row.email());
                            ps.setString(5, row.department());
                            ps.setInt(6, row.valid() ? 1 : 0);
                            ps.setString(7, serializeErrors(row.errors()));
                        }

                        @Override
                        public int getBatchSize() {
                            return rows.size();
                        }
                    }
            );
        }

        return uploadId;
    }

    public List<UploadSummaryDto> findAllSummaries() {
        return jdbcTemplate.query(
                """
                SELECT id, file_name, uploaded_at, total_count, valid_count, invalid_count
                FROM upload_history
                ORDER BY uploaded_at DESC, id DESC
                """,
                (rs, rowNum) -> new UploadSummaryDto(
                        rs.getLong("id"),
                        rs.getString("file_name"),
                        rs.getString("uploaded_at"),
                        rs.getInt("total_count"),
                        rs.getInt("valid_count"),
                        rs.getInt("invalid_count")
                )
        );
    }

    public Optional<UploadDetailDto> findDetailById(long uploadId) {
        List<UploadSummaryDto> summaries = jdbcTemplate.query(
                """
                SELECT id, file_name, uploaded_at, total_count, valid_count, invalid_count
                FROM upload_history
                WHERE id = ?
                """,
                (rs, rowNum) -> new UploadSummaryDto(
                        rs.getLong("id"),
                        rs.getString("file_name"),
                        rs.getString("uploaded_at"),
                        rs.getInt("total_count"),
                        rs.getInt("valid_count"),
                        rs.getInt("invalid_count")
                ),
                uploadId
        );

        if (summaries.isEmpty()) {
            return Optional.empty();
        }

        UploadSummaryDto summary = summaries.get(0);
        List<ValidatedRow> rows = jdbcTemplate.query(
                """
                SELECT row_number, name, email, department, is_valid, error_reasons_json
                FROM upload_record
                WHERE upload_id = ?
                ORDER BY row_number ASC
                """,
                (rs, rowNum) -> new ValidatedRow(
                        rs.getInt("row_number"),
                        rs.getString("name"),
                        rs.getString("email"),
                        rs.getString("department"),
                        rs.getInt("is_valid") == 1,
                        deserializeErrors(rs.getString("error_reasons_json"))
                ),
                uploadId
        );

        return Optional.of(new UploadDetailDto(
                summary.id(),
                summary.fileName(),
                summary.uploadedAt(),
                summary.totalCount(),
                summary.validCount(),
                summary.invalidCount(),
                rows
        ));
    }

    public Set<String> findAllValidEmailsLowercase() {
        List<String> emails = jdbcTemplate.queryForList(
                """
                SELECT DISTINCT LOWER(email)
                FROM upload_record
                WHERE is_valid = 1
                """,
                String.class
        );
        return new HashSet<>(emails);
    }

    private String serializeErrors(List<String> errors) {
        try {
            return objectMapper.writeValueAsString(errors);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化错误原因失败", e);
        }
    }

    private List<String> deserializeErrors(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST_TYPE);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("反序列化错误原因失败", e);
        }
    }
}
