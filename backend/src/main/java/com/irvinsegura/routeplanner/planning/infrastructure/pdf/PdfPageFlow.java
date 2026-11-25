package com.irvinsegura.routeplanner.planning.infrastructure.pdf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/**
 * Writes text and tables down the pages of a PDF, starting a new page when the next block does not fit. Uses the
 * standard Helvetica fonts, so nothing is embedded; characters they cannot show are printed as '?'.
 */
final class PdfPageFlow implements AutoCloseable {

    static final float MARGIN = 36;
    /** Room kept at the bottom of every page for its footer. */
    static final float FOOTER = 22;
    static final float LEADING = 1.25f;

    enum Tone {
        NORMAL(0.10f), MUTED(0.42f), ALERT(-1), WHITE(1);

        private final float gray;

        Tone(float gray) {
            this.gray = gray;
        }
    }

    /**
     * A run of text in one style; a cell holds several, each starting on its own line.
     */
    record Line(String text, PDFont font, float size, Tone tone) {
    }

    enum Align {
        LEFT, RIGHT, CENTER, CHECKBOX
    }

    record Column(String header, float width, Align align) {
    }

    final PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    final PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    final PDFont italic = new PDType1Font(Standard14Fonts.FontName.HELVETICA_OBLIQUE);

    private final PDDocument document;
    private final PDRectangle size;
    private final Map<PDFont, Map<Integer, Boolean>> encodable = new HashMap<>();
    private PDPageContentStream out;
    private float y;
    private Runnable continuation;

    PdfPageFlow(PDDocument document, PDRectangle size) {
        this.document = document;
        this.size = size;
    }

    void newPage() {
        closeStream();
        PDPage page = new PDPage(size);
        document.addPage(page);
        try {
            out = new PDPageContentStream(document, page);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        y = size.getHeight() - MARGIN;
    }

    float left() {
        return MARGIN;
    }

    float width() {
        return size.getWidth() - 2 * MARGIN;
    }

    float y() {
        return y;
    }

    void down(float distance) {
        y -= distance;
    }

    /**
     * Starts a new page unless {@code height} still fits on this one; then runs what repeats on continued pages, such
     * as a table's header.
     */
    void ensure(float height) {
        if (y - height < MARGIN + FOOTER) {
            newPage();
            if (continuation != null) {
                continuation.run();
            }
        }
    }

    void text(String text, PDFont font, float fontSize, Tone tone, float x, float baseline) {
        String safe = safe(font, text);
        if (safe.isEmpty()) {
            return;
        }
        try {
            color(tone);
            out.beginText();
            out.setFont(font, fontSize);
            out.newLineAtOffset(x, baseline);
            out.showText(safe);
            out.endText();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void textRight(String text, PDFont font, float fontSize, Tone tone, float right, float baseline) {
        text(text, font, fontSize, tone, right - textWidth(text, font, fontSize), baseline);
    }

    float textWidth(String text, PDFont font, float fontSize) {
        try {
            return font.getStringWidth(safe(font, text)) / 1000 * fontSize;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * A paragraph wrapped to the width, at the current position, moving down past it.
     */
    void paragraph(String text, PDFont font, float fontSize, Tone tone) {
        for (String line : wrap(text, font, fontSize, width())) {
            ensure(fontSize * LEADING);
            y -= fontSize * LEADING;
            text(line, font, fontSize, tone, left(), y + fontSize * 0.25f);
        }
    }

    void fill(float x, float bottom, float w, float h, float gray) {
        try {
            out.setNonStrokingColor(gray, gray, gray);
            out.addRect(x, bottom, w, h);
            out.fill();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void rule(float x1, float y1, float x2, float y2, float gray, float lineWidth) {
        try {
            out.setStrokingColor(gray, gray, gray);
            out.setLineWidth(lineWidth);
            out.moveTo(x1, y1);
            out.lineTo(x2, y2);
            out.stroke();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void box(float x, float bottom, float w, float h) {
        try {
            out.setStrokingColor(0.2f, 0.2f, 0.2f);
            out.setLineWidth(0.8f);
            out.addRect(x, bottom, w, h);
            out.stroke();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Starts a table: prints its header now and again at the top of every page it continues on.
     */
    void startTable(List<Column> columns) {
        continuation = () -> header(columns);
        ensure(48);
        header(columns);
    }

    void endTable() {
        continuation = null;
        y -= 8;
    }

    /**
     * One row; its cells wrap to their column and the row is as tall as its tallest cell.
     *
     * @param minHeight room to leave even if the text is short, e.g. for a signature
     */
    void row(List<Column> columns, List<List<Line>> cells, boolean shaded, float minHeight) {
        row(columns, cells, shaded, minHeight, true);
    }

    /**
     * @param boxes whether checkbox columns get a box on this row; a totals row has nothing to tick
     */
    void row(List<Column> columns, List<List<Line>> cells, boolean shaded, float minHeight, boolean boxes) {
        float padding = 4;
        List<List<Line>> wrapped = new ArrayList<>();
        float height = minHeight;
        for (int c = 0; c < columns.size(); c++) {
            List<Line> lines = new ArrayList<>();
            for (Line line : cells.get(c)) {
                for (String part : wrap(line.text(), line.font(), line.size(), columns.get(c).width() - 2 * padding)) {
                    lines.add(new Line(part, line.font(), line.size(), line.tone()));
                }
            }
            wrapped.add(lines);
            height = Math.max(height, linesHeight(lines) + 2 * padding);
        }
        ensure(height);
        float top = y;
        if (shaded) {
            fill(left(), top - height, width(), height, 0.95f);
        }
        float x = left();
        for (int c = 0; c < columns.size(); c++) {
            Column column = columns.get(c);
            if (boxes && column.align() == Align.CHECKBOX) {
                box(x + (column.width() - 10) / 2, top - padding - 11, 10, 10);
            }
            float baseline = top - padding;
            for (Line line : wrapped.get(c)) {
                baseline -= line.size() * LEADING;
                float lineBaseline = baseline + line.size() * 0.25f;
                switch (column.align()) {
                    case RIGHT -> textRight(line.text(), line.font(), line.size(), line.tone(),
                            x + column.width() - padding, lineBaseline);
                    case CENTER -> text(line.text(), line.font(), line.size(), line.tone(),
                            x + (column.width() - textWidth(line.text(), line.font(), line.size())) / 2,
                            lineBaseline);
                    default -> text(line.text(), line.font(), line.size(), line.tone(), x + padding, lineBaseline);
                }
            }
            x += column.width();
        }
        y = top - height;
        rule(left(), y, left() + width(), y, 0.8f, 0.4f);
    }

    /**
     * Label and value pairs side by side, {@code perRow} to a row, in a light box.
     */
    void facts(List<String[]> pairs, int perRow) {
        float cell = width() / perRow;
        int rows = (pairs.size() + perRow - 1) / perRow;
        float rowHeight = 26;
        ensure(rows * rowHeight + 6);
        float top = y;
        fill(left(), top - rows * rowHeight - 4, width(), rows * rowHeight + 4, 0.94f);
        for (int i = 0; i < pairs.size(); i++) {
            float x = left() + 6 + (i % perRow) * cell;
            float rowTop = top - 2 - (i / perRow) * rowHeight;
            text(pairs.get(i)[0].toUpperCase(Locale.ROOT), regular, 6.5f, Tone.MUTED, x, rowTop - 9);
            String value = pairs.get(i)[1];
            List<String> fitted = wrap(value, bold, 9.5f, cell - 10);
            text(fitted.isEmpty() ? "" : fitted.getFirst(), bold, 9.5f, Tone.NORMAL, x, rowTop - 21);
        }
        y = top - rows * rowHeight - 4 - 10;
    }

    /**
     * Lines to sign on, side by side, at the end of a document.
     */
    void signatures(List<String> labels) {
        ensure(52);
        y -= 36;
        float gap = 24;
        float each = (width() - gap * (labels.size() - 1)) / labels.size();
        for (int i = 0; i < labels.size(); i++) {
            float x = left() + i * (each + gap);
            rule(x, y, x + each, y, 0.3f, 0.6f);
            text(labels.get(i), regular, 8, Tone.MUTED, x, y - 10);
        }
        y -= 16;
    }

    List<String> wrap(String text, PDFont font, float fontSize, float maxWidth) {
        String clean = text == null ? "" : text.replaceAll("\\s+", " ").strip();
        List<String> lines = new ArrayList<>();
        if (clean.isEmpty()) {
            return lines;
        }
        StringBuilder current = new StringBuilder();
        for (String word : clean.split(" ")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (textWidth(candidate, font, fontSize) <= maxWidth) {
                current.setLength(0);
                current.append(candidate);
                continue;
            }
            if (!current.isEmpty()) {
                lines.add(current.toString());
                current.setLength(0);
            }
            // A word wider than the column is cut wherever it reaches the edge
            for (int i = 0; i < word.length(); ) {
                int end = i + 1;
                while (end < word.length() && textWidth(word.substring(i, end + 1), font, fontSize) <= maxWidth) {
                    end++;
                }
                String piece = word.substring(i, end);
                if (end < word.length()) {
                    lines.add(piece);
                } else {
                    current.append(piece);
                }
                i = end;
            }
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }

    @Override
    public void close() {
        closeStream();
    }

    private void header(List<Column> columns) {
        float height = 16;
        fill(left(), y - height, width(), height, 0.22f);
        float x = left();
        for (Column column : columns) {
            float baseline = y - 11;
            switch (column.align()) {
                case RIGHT -> textRight(column.header(), bold, 7.5f, Tone.WHITE, x + column.width() - 4, baseline);
                case CENTER, CHECKBOX -> text(column.header(), bold, 7.5f, Tone.WHITE,
                        x + (column.width() - textWidth(column.header(), bold, 7.5f)) / 2, baseline);
                default -> text(column.header(), bold, 7.5f, Tone.WHITE, x + 4, baseline);
            }
            x += column.width();
        }
        y -= height;
    }

    private static float linesHeight(List<Line> lines) {
        float height = 0;
        for (Line line : lines) {
            height += line.size() * LEADING;
        }
        return height;
    }

    private void color(Tone tone) throws IOException {
        if (tone == Tone.ALERT) {
            out.setNonStrokingColor(0.75f, 0.1f, 0.1f);
        } else {
            out.setNonStrokingColor(tone.gray, tone.gray, tone.gray);
        }
    }

    // The standard fonts only know Western European characters (WinAnsi): anything else becomes '?'
    private String safe(PDFont font, String text) {
        if (text == null) {
            return "";
        }
        Map<Integer, Boolean> known = encodable.computeIfAbsent(font, f -> new HashMap<>());
        StringBuilder safe = new StringBuilder(text.length());
        text.codePoints().forEach(codePoint -> {
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                safe.append(' ');
                return;
            }
            boolean ok = known.computeIfAbsent(codePoint, cp -> {
                try {
                    font.encode(new String(Character.toChars(cp)));
                    return true;
                } catch (IOException | IllegalArgumentException e) {
                    return false;
                }
            });
            safe.append(ok ? new String(Character.toChars(codePoint)) : "?");
        });
        return safe.toString();
    }

    private void closeStream() {
        if (out != null) {
            try {
                out.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            out = null;
        }
    }
}
