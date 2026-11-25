package com.irvinsegura.routeplanner.shared.tabular;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Reads the CSV and Excel files people export from their spreadsheets and ERPs. Column names are normalized
 * ({@code Código Postal} becomes {@code codigo_postal}) so imports accept Spanish and English headers alike.
 */
public final class TabularFiles {

    public static final int MAX_ROWS = 5_000;

    private TabularFiles() {
    }

    /**
     * @param fileName decides the format: {@code .xlsx} is Excel, anything else is read as CSV (comma or semicolon)
     * @throws UnreadableFileException if the file is empty, malformed or too long
     */
    public static Table read(String fileName, byte[] content) {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        Table table = name.endsWith(".xlsx") ? readExcel(content) : readCsv(content);
        if (table.headers().isEmpty()) {
            throw new UnreadableFileException("The file has no header row");
        }
        if (table.rows().size() > MAX_ROWS) {
            throw new UnreadableFileException("At most %d rows per file; split it".formatted(MAX_ROWS));
        }
        return table;
    }

    /**
     * {@code  Código Postal } → {@code codigo_postal}.
     */
    public static String normalizeHeader(String header) {
        return Normalizer.normalize(header.strip(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace("﻿", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_|_$", "");
    }

    private static Table readCsv(byte[] content) {
        String text = new String(content, StandardCharsets.UTF_8);
        String firstLine = text.lines().findFirst().orElse("");
        // Spreadsheets in Spanish locales export with semicolons, since the comma is the decimal separator
        char delimiter = count(firstLine, ';') > count(firstLine, ',') ? ';' : ',';
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setDelimiter(delimiter)
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true)
                .setTrim(true)
                .get();
        try (Reader reader = new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8);
                CSVParser parser = CSVParser.parse(reader, format)) {
            List<String> headers = parser.getHeaderNames().stream().map(TabularFiles::normalizeHeader).toList();
            List<TableRow> rows = new ArrayList<>();
            for (CSVRecord record : parser) {
                Map<String, String> values = new LinkedHashMap<>();
                for (int i = 0; i < headers.size() && i < record.size(); i++) {
                    values.put(headers.get(i), record.get(i));
                }
                if (values.values().stream().anyMatch(value -> !value.isBlank())) {
                    // +1 for the header, +1 because people count lines from 1
                    rows.add(new TableRow((int) record.getRecordNumber() + 1, values));
                }
                if (rows.size() > MAX_ROWS) {
                    break;
                }
            }
            return new Table(headers, rows);
        } catch (IOException | RuntimeException e) {
            throw new UnreadableFileException("Not a valid CSV file: " + e.getMessage());
        }
    }

    private static Table readExcel(byte[] content) {
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(content))) {
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            Row headerRow = sheet.getRow(sheet.getFirstRowNum());
            if (headerRow == null) {
                return new Table(List.of(), List.of());
            }
            List<String> headers = new ArrayList<>();
            for (Cell cell : headerRow) {
                headers.add(normalizeHeader(formatter.formatCellValue(cell)));
            }
            List<TableRow> rows = new ArrayList<>();
            for (int r = headerRow.getRowNum() + 1; r <= sheet.getLastRowNum() && rows.size() <= MAX_ROWS; r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                Map<String, String> values = new LinkedHashMap<>();
                for (int c = 0; c < headers.size(); c++) {
                    Cell cell = row.getCell(c);
                    values.put(headers.get(c), cell == null ? "" : text(cell, formatter));
                }
                if (values.values().stream().anyMatch(value -> !value.isBlank())) {
                    rows.add(new TableRow(r + 1, values));
                }
            }
            return new Table(headers, rows);
        } catch (IOException | RuntimeException e) {
            throw new UnreadableFileException("Not a valid Excel (.xlsx) file: " + e.getMessage());
        }
    }

    // Date cells come out as ISO dates (2026-11-12): the sheet's own format, such as m/d/yy, is ambiguous. Times of
    // day (a fraction of a day) keep their format
    private static String text(Cell cell, DataFormatter formatter) {
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)
                && cell.getNumericCellValue() >= 1) {
            return cell.getLocalDateTimeCellValue().toLocalDate().toString();
        }
        return formatter.formatCellValue(cell).strip();
    }

    private static long count(String text, char character) {
        return text.chars().filter(c -> c == character).count();
    }

    public record Table(List<String> headers, List<TableRow> rows) {
    }

    /**
     * @param line the line number a person sees in the spreadsheet
     */
    public record TableRow(int line, Map<String, String> values) {

        /**
         * The first non-blank value among the column's aliases, or null.
         */
        public String get(String... aliases) {
            for (String alias : aliases) {
                String value = values.get(alias);
                if (value != null && !value.isBlank()) {
                    return value.strip();
                }
            }
            return null;
        }
    }
}
