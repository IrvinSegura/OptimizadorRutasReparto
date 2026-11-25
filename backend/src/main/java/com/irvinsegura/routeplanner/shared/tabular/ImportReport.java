package com.irvinsegura.routeplanner.shared.tabular;

import java.util.List;

/**
 * The outcome of importing a file. By default an import is all or nothing: with any error nothing is saved, and the
 * errors say which line and column to fix. Asked to skip invalid rows, it saves the good ones and leaves the rest out.
 *
 * @param dryRun a preview: the file was checked but nothing was saved
 * @param applied whether the rows were saved
 * @param created rows that create a record (or would, in a preview); only rows without errors count
 * @param updated rows that change an existing record (or would); only rows without errors count
 * @param skipped rows with errors, left out of what was or would be saved
 */
public record ImportReport(boolean dryRun, boolean applied, int totalRows, int created, int updated, int skipped,
        List<RowError> errors) {

    public ImportReport {
        errors = List.copyOf(errors);
    }

    /**
     * Counts as skipped every row that neither creates nor updates.
     */
    public static ImportReport of(boolean dryRun, boolean applied, int totalRows, int created, int updated,
            List<RowError> errors) {
        return new ImportReport(dryRun, applied, totalRows, created, updated,
                Math.max(0, totalRows - created - updated), errors);
    }

    /**
     * @param line the line in the spreadsheet; 0 for a problem with the whole file
     * @param column the column to fix, or null
     */
    public record RowError(int line, String column, String message) {
    }
}
