package com.jadwal.restfulapi.transfer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.UnsupportedFileFormatException;
import org.apache.poi.openxml4j.exceptions.OLE2NotOfficeXmlFileException;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * Baca / tulis tabel sederhana (1 baris header + baris data) sebagai XLSX atau CSV.
 *
 * <ul>
 * <li>Baris data pertama (baris 2 di Excel) adalah baris contoh: template & export
 * menulis contoh di sana, dan import selalu melewatinya.</li>
 * <li>Header dicocokkan tanpa peduli huruf besar, spasi, dan simbol.</li>
 * <li>CSV ditulis UTF-8 dengan BOM (agar Excel membaca huruf non-ASCII dengan benar)
 * dan dibaca dengan deteksi otomatis pemisah {@code ,} / {@code ;} / tab, karena
 * Excel berlocale Indonesia menyimpan CSV dengan {@code ;}.</li>
 * <li>Teks yang diawali {@code = + - @} diberi prefiks {@code '} di CSV supaya tidak
 * dieksekusi sebagai formula saat dibuka di Excel; prefiks itu dibuang lagi saat
 * import. Di XLSX semua teks ditulis sebagai sel string, jadi aman.</li>
 * </ul>
 */
@Component
public class TabularFileCodec {

    public static final int MAX_DATA_ROWS = 5000;
    private static final int MAX_COLUMN_WIDTH_CHARS = 60;
    /** Batas ukuran satu entry XML di dalam .xlsx (setelah di-unzip) supaya file "zip bomb" tidak menghabiskan memori. */
    private static final long MAX_XLSX_ENTRY_BYTES = 100L * 1024 * 1024;

    static {
        ZipSecureFile.setMaxEntrySize(MAX_XLSX_ENTRY_BYTES);
    }

    // ------------------------------------------------------------------ write

    /** Catatan umum di bawah daftar kolom pada sheet "Guide". */
    static final List<String[]> GUIDE_NOTES = List.of(
            new String[] { "Row 2 (example)", "Row 2 of the data sheet is an example and is NEVER imported, "
                    + "whatever it contains. Keep it or overwrite it, but start your own data at row 3." },
            new String[] { "Lists ( ; )", TransferValues.LIST_GUIDE },
            new String[] { "Spaces", "Spaces at the start or end of a cell are ignored, and so are spaces around ; ." });

    public byte[] write(TabularFormat format, String sheetName, List<ColumnSpec> columns,
            List<List<Object>> rows, boolean includeGuide) {
        return write(format, sheetName, columns, null, rows, includeGuide);
    }

    /**
     * @param exampleRow ditulis sebagai baris 2 (abu-abu miring di XLSX); null = tanpa baris contoh
     *                   (untuk export yang tidak bisa di-import kembali).
     */
    public byte[] write(TabularFormat format, String sheetName, List<ColumnSpec> columns, List<Object> exampleRow,
            List<List<Object>> rows, boolean includeGuide) {
        List<List<Object>> all = new ArrayList<>();
        if (exampleRow != null)
            all.add(exampleRow);
        all.addAll(rows);
        try {
            return switch (format) {
                case XLSX -> writeXlsx(sheetName, columns, all, exampleRow != null, includeGuide);
                case CSV -> writeCsv(columns, all);
            };
        } catch (IOException e) {
            throw new IllegalStateException("Failed To Build File: " + e.getMessage(), e);
        }
    }

    private byte[] writeXlsx(String sheetName, List<ColumnSpec> columns, List<List<Object>> rows,
            boolean firstRowIsExample, boolean includeGuide) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle headerStyle = boldStyle(workbook);
            CellStyle exampleStyle = exampleStyle(workbook);
            Sheet sheet = workbook.createSheet(sheetName);
            int[] widths = new int[columns.size()];

            Row header = sheet.createRow(0);
            for (int c = 0; c < columns.size(); c++) {
                Cell cell = header.createCell(c);
                cell.setCellValue(columns.get(c).name());
                cell.setCellStyle(headerStyle);
                widths[c] = columns.get(c).name().length();
            }
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r + 1);
                List<Object> values = rows.get(r);
                for (int c = 0; c < columns.size() && c < values.size(); c++) {
                    Object value = values.get(c);
                    if (value == null)
                        continue;
                    Cell cell = row.createCell(c);
                    if (value instanceof Number number) {
                        cell.setCellValue(number.doubleValue());
                    } else {
                        cell.setCellValue(value.toString());
                    }
                    if (r == 0 && firstRowIsExample)
                        cell.setCellStyle(exampleStyle);
                    widths[c] = Math.max(widths[c], value.toString().length());
                }
            }
            // autoSizeColumn butuh font sistem (tidak ada di image alpine), jadi lebar dihitung manual.
            for (int c = 0; c < columns.size(); c++) {
                sheet.setColumnWidth(c, (Math.min(widths[c], MAX_COLUMN_WIDTH_CHARS) + 3) * 256);
            }
            sheet.createFreezePane(0, 1);

            if (includeGuide) {
                Sheet guide = workbook.createSheet("Guide");
                Row guideHeader = guide.createRow(0);
                String[] titles = { "Column", "How To Fill" };
                for (int c = 0; c < titles.length; c++) {
                    Cell cell = guideHeader.createCell(c);
                    cell.setCellValue(titles[c]);
                    cell.setCellStyle(headerStyle);
                }
                int next = 1;
                for (ColumnSpec column : columns) {
                    Row row = guide.createRow(next++);
                    row.createCell(0).setCellValue(column.name());
                    row.createCell(1).setCellValue(column.guide());
                }
                next++; // baris kosong pemisah
                Row notesHeader = guide.createRow(next++);
                notesHeader.createCell(0).setCellValue("Notes");
                notesHeader.getCell(0).setCellStyle(headerStyle);
                for (String[] note : GUIDE_NOTES) {
                    Row row = guide.createRow(next++);
                    row.createCell(0).setCellValue(note[0]);
                    row.createCell(1).setCellValue(note[1]);
                }
                guide.setColumnWidth(0, 24 * 256);
                guide.setColumnWidth(1, 110 * 256);
            }

            workbook.write(out);
            return out.toByteArray();
        }
    }

    private CellStyle boldStyle(XSSFWorkbook workbook) {
        XSSFFont font = workbook.createFont();
        font.setBold(true);
        CellStyle style = workbook.createCellStyle();
        style.setFont(font);
        return style;
    }

    private CellStyle exampleStyle(XSSFWorkbook workbook) {
        XSSFFont font = workbook.createFont();
        font.setItalic(true);
        font.setColor(org.apache.poi.ss.usermodel.IndexedColors.GREY_50_PERCENT.getIndex());
        CellStyle style = workbook.createCellStyle();
        style.setFont(font);
        return style;
    }

    private byte[] writeCsv(List<ColumnSpec> columns, List<List<Object>> rows) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF });
        try (Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
                CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            printer.printRecord(columns.stream().map(ColumnSpec::name).toList());
            for (List<Object> row : rows) {
                List<String> values = new ArrayList<>(columns.size());
                for (int c = 0; c < columns.size(); c++) {
                    Object value = c < row.size() ? row.get(c) : null;
                    values.add(value == null ? "" : escapeFormula(value instanceof Number n ? formatNumber(n)
                            : value.toString()));
                }
                printer.printRecord(values);
            }
        }
        return out.toByteArray();
    }

    private static String formatNumber(Number number) {
        double d = number.doubleValue();
        return d == Math.rint(d) ? Long.toString((long) d) : number.toString();
    }

    private static String escapeFormula(String value) {
        if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0)
            return "'" + value;
        return value;
    }

    private static String unescapeFormula(String value) {
        if (value.length() > 1 && value.charAt(0) == '\'' && "=+-@\t\r".indexOf(value.charAt(1)) >= 0)
            return value.substring(1);
        return value;
    }

    // ------------------------------------------------------------------- read

    public TabularData read(MultipartFile file) {
        if (file == null || file.isEmpty())
            throw new IllegalArgumentException("File Cannot Be Empty");
        TabularFormat format = TabularFormat.fromFilename(file.getOriginalFilename());
        try {
            List<List<String>> table = new ArrayList<>();
            List<Integer> rowNumbers = new ArrayList<>();
            switch (format) {
                case XLSX -> readXlsx(file.getInputStream(), table, rowNumbers);
                case CSV -> readCsv(file.getBytes(), table, rowNumbers);
            }
            return toTabularData(table, rowNumbers);
        } catch (OLE2NotOfficeXmlFileException e) {
            throw new IllegalArgumentException("This Is An Old .xls File, Open It In Excel And Save As .xlsx");
        } catch (UnsupportedFileFormatException e) {
            // Exception POI ini turunan IllegalArgumentException; jangan teruskan pesan teknisnya.
            throw new IllegalArgumentException("File Could Not Be Read As XLSX, Make Sure It Is A Valid .xlsx File");
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (UncheckedIOException e) {
            // commons-csv: mis. tanda kutip yang tidak ditutup.
            throw new IllegalArgumentException("CSV Could Not Be Read: " + e.getMessage());
        } catch (Exception e) {
            throw new IllegalArgumentException("File Could Not Be Read As " + format.name()
                    + ", Make Sure It Is A Valid ." + format.getExtension() + " File");
        }
    }

    private void readXlsx(InputStream in, List<List<String>> table, List<Integer> rowNumbers) throws IOException {
        try (Workbook workbook = new XSSFWorkbook(in)) {
            if (workbook.getNumberOfSheets() == 0)
                return;
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter();
            // Formula tidak dievaluasi ulang (fungsi yang tidak didukung POI / link ke file lain akan gagal);
            // dipakai hasil terakhir yang tersimpan oleh Excel.
            formatter.setUseCachedValuesForFormulaCells(true);
            for (Row row : sheet) {
                List<String> values = new ArrayList<>();
                for (int c = 0; c < Math.max(row.getLastCellNum(), 0); c++) {
                    Cell cell = row.getCell(c);
                    values.add(cell == null ? "" : formatter.formatCellValue(cell, null));
                }
                addRow(table, rowNumbers, values, row.getRowNum() + 1);
            }
        }
    }

    private void readCsv(byte[] bytes, List<List<String>> table, List<Integer> rowNumbers) throws IOException {
        String text = decode(bytes);
        if (!text.isEmpty() && text.charAt(0) == '﻿')
            text = text.substring(1);

        int lineOffset = 0;
        char delimiter;
        String firstLine = text.lines().findFirst().orElse("");
        if (firstLine.toLowerCase().startsWith("sep=") && firstLine.length() >= 5) {
            // Petunjuk pemisah dari Excel ("sep=;"), bukan baris data.
            delimiter = firstLine.charAt(4);
            text = text.substring(text.indexOf(firstLine) + firstLine.length()).replaceFirst("^\r?\n", "");
            lineOffset = 1;
        } else {
            delimiter = detectDelimiter(firstLine);
        }

        CSVFormat csvFormat = CSVFormat.DEFAULT.builder()
                .setDelimiter(delimiter)
                .setIgnoreEmptyLines(false)
                .build();
        try (CSVParser parser = CSVParser.parse(new StringReader(text), csvFormat)) {
            for (CSVRecord record : parser) {
                List<String> values = new ArrayList<>(record.size());
                record.forEach(v -> values.add(unescapeFormula(v)));
                addRow(table, rowNumbers, values, (int) record.getRecordNumber() + lineOffset);
            }
        }
    }

    /**
     * Baris kosong tidak disimpan (Excel sering menyimpan ribuan baris kosong berformat). Batas baris
     * dihitung dari baris berisi, dan file yang melebihi batas ditolak -- bukan dipotong diam-diam.
     */
    private static void addRow(List<List<String>> table, List<Integer> rowNumbers, List<String> values,
            int rowNumber) {
        if (values.stream().allMatch(v -> v == null || v.isBlank()))
            return;
        if (table.size() >= MAX_DATA_ROWS + 2) // + header + baris contoh
            throw new IllegalArgumentException("File Has Too Many Rows (Max " + MAX_DATA_ROWS + ")");
        table.add(values);
        rowNumbers.add(rowNumber);
    }

    /** UTF-8 bila valid, selain itu Windows-1252 (CSV "ANSI" dari Excel lama). */
    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    private static char detectDelimiter(String headerLine) {
        char best = ',';
        long bestCount = headerLine.chars().filter(ch -> ch == ',').count();
        for (char candidate : new char[] { ';', '\t' }) {
            long count = headerLine.chars().filter(ch -> ch == candidate).count();
            if (count > bestCount) {
                best = candidate;
                bestCount = count;
            }
        }
        return best;
    }

    private TabularData toTabularData(List<List<String>> table, List<Integer> rowNumbers) {
        int headerIndex = -1;
        for (int i = 0; i < table.size(); i++) {
            if (table.get(i).stream().anyMatch(v -> v != null && !v.isBlank())) {
                headerIndex = i;
                break;
            }
        }
        if (headerIndex < 0)
            throw new IllegalArgumentException("File Has No Header Row");

        List<String> header = table.get(headerIndex);
        List<String> keys = new ArrayList<>(header.size());
        Set<String> headerKeys = new LinkedHashSet<>();
        for (String name : header) {
            String key = TabularRow.normalizeHeader(name);
            keys.add(key);
            if (key.isEmpty())
                continue;
            if (!headerKeys.add(key))
                throw new IllegalArgumentException("Column \"" + name.trim() + "\" Appears More Than Once");
        }

        List<TabularRow> rows = new ArrayList<>();
        Integer exampleRowNumber = null;
        for (int i = headerIndex + 1; i < table.size(); i++) {
            List<String> values = table.get(i);
            Map<String, String> cells = new HashMap<>();
            for (int c = 0; c < keys.size(); c++) {
                if (keys.get(c).isEmpty())
                    continue;
                cells.put(keys.get(c), c < values.size() ? values.get(c) : null);
            }
            TabularRow row = new TabularRow(rowNumbers.get(i), cells);
            if (row.isBlank())
                continue;
            if (exampleRowNumber == null) {
                // Baris data pertama = baris contoh dari template / export: tidak pernah di-import.
                exampleRowNumber = row.rowNumber();
                continue;
            }
            rows.add(row);
        }
        if (rows.size() > MAX_DATA_ROWS)
            throw new IllegalArgumentException("File Has Too Many Rows (Max " + MAX_DATA_ROWS + ")");
        return new TabularData(headerKeys, rows, exampleRowNumber);
    }

    /** Untuk test: baca byte array tanpa MultipartFile. */
    TabularData read(byte[] bytes, TabularFormat format) throws IOException {
        List<List<String>> table = new ArrayList<>();
        List<Integer> rowNumbers = new ArrayList<>();
        if (format == TabularFormat.XLSX)
            readXlsx(new ByteArrayInputStream(bytes), table, rowNumbers);
        else
            readCsv(bytes, table, rowNumbers);
        return toTabularData(table, rowNumbers);
    }
}
