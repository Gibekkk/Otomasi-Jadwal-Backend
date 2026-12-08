package com.jadwal.restfulapi.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

/** Baca / tulis XLSX & CSV tanpa Spring context. */
class TabularFileCodecTest {

    private final TabularFileCodec codec = new TabularFileCodec();
    private final List<ColumnSpec> columns = List.of(new ColumnSpec("Name", "guide"), new ColumnSpec("Capacity", ""));

    private TabularData readCsv(String text, Charset charset) {
        return codec.read(new MockMultipartFile("file", "x.csv", "text/csv", text.getBytes(charset)));
    }

    @Test
    @DisplayName("xlsx round trip keeps text, numbers, empty cells and row numbers")
    void xlsxRoundTrip() throws Exception {
        byte[] bytes = codec.write(TabularFormat.XLSX, "Rooms", columns, List.of("Example Room", 99),
                List.of(List.of("R1", 30), java.util.Arrays.asList("R2", null)), true);

        TabularData data = codec.read(bytes, TabularFormat.XLSX);
        assertThat(data.hasColumn("name")).isTrue();
        assertThat(data.exampleRowNumber()).isEqualTo(2);
        assertThat(data.rows()).hasSize(2);
        assertThat(data.rows().get(0).get("Name")).isEqualTo("R1");
        assertThat(data.rows().get(0).get("Capacity")).isEqualTo("30");
        assertThat(data.rows().get(1).get("Capacity")).isNull();
        assertThat(data.rows().get(1).rowNumber()).isEqualTo(4);
    }

    @Test
    @DisplayName("csv export has a UTF-8 BOM and escapes formula-like text; import undoes the escape")
    void csvRoundTripAndFormulaEscape() throws Exception {
        byte[] bytes = codec.write(TabularFormat.CSV, "Rooms", columns, List.of("Example", 1),
                List.of(List.of("=1+1", 40), List.of("Ruang \"VIP\", Lt 2", 10)), false);
        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        String text = new String(bytes, StandardCharsets.UTF_8);
        assertThat(text).contains("'=1+1").contains("\"Ruang \"\"VIP\"\", Lt 2\"");

        TabularData data = codec.read(bytes, TabularFormat.CSV);
        assertThat(data.rows().get(0).get("Name")).isEqualTo("=1+1");
        assertThat(data.rows().get(1).get("Name")).isEqualTo("Ruang \"VIP\", Lt 2");
    }

    @Test
    @DisplayName("csv delimiter is detected (, ; tab) and an Excel 'sep=' line is honoured")
    void csvDelimiters() {
        assertThat(readCsv("Name;Capacity\nEx;1\nR1;30\n", StandardCharsets.UTF_8).rows().get(0).get("Capacity")).isEqualTo("30");
        assertThat(readCsv("Name\tCapacity\nEx\t1\nR1\t30\n", StandardCharsets.UTF_8).rows().get(0).get("Capacity")).isEqualTo("30");
        TabularData withSep = readCsv("sep=;\nName;Capacity\nEx;1\nR1;30\n", StandardCharsets.UTF_8);
        assertThat(withSep.rows().get(0).get("Capacity")).isEqualTo("30");
        assertThat(withSep.exampleRowNumber()).isEqualTo(3);
        assertThat(withSep.rows().get(0).rowNumber()).isEqualTo(4);
    }

    @Test
    @DisplayName("csv saved as Windows-1252 ('ANSI') still reads accented names correctly")
    void windows1252() {
        TabularData data = readCsv("Name,Capacity\nEx,1\nRuang Café,30\n", Charset.forName("windows-1252"));
        assertThat(data.rows().get(0).get("Name")).isEqualTo("Ruang Café");
    }

    @Test
    @DisplayName("headers match loosely, blank rows are skipped, the first data row is the example, row numbers follow the file")
    void headersAndBlankRows() {
        TabularData data = readCsv("\n  LAB_type ,name\n\n,R1\n ,  \nx,R2\n\u00A0,\u00A0\ny,R3\n", StandardCharsets.UTF_8);
        assertThat(data.hasColumn("Lab Type")).isTrue();
        assertThat(data.exampleRowNumber()).isEqualTo(4);
        assertThat(data.rows()).extracting(TabularRow::rowNumber).containsExactly(6, 8);
        assertThat(data.rows().get(0).get("Lab Type")).isEqualTo("x");
    }

    @Test
    @DisplayName("bad files are rejected with readable messages")
    void badFiles() {
        assertThatThrownBy(() -> codec.read(new MockMultipartFile("file", "x.csv", "text/csv", new byte[0])))
                .hasMessage("File Cannot Be Empty");
        assertThatThrownBy(() -> codec.read(new MockMultipartFile("file", "x.txt", "text/plain", "a".getBytes())))
                .hasMessageContaining(".xlsx Or .csv");
        assertThatThrownBy(() -> readCsv("Name,name\nR1,R2\n", StandardCharsets.UTF_8))
                .hasMessageContaining("Appears More Than Once");
        assertThatThrownBy(() -> readCsv("\n\n", StandardCharsets.UTF_8)).hasMessage("File Has No Header Row");
        assertThatThrownBy(() -> codec.read(new MockMultipartFile("file", "x.xlsx", "x", "not a zip".getBytes())))
                .hasMessageContaining("Valid .xlsx");
    }

    @Test
    @DisplayName("more than the row limit is rejected, not truncated")
    void rowLimit() {
        StringBuilder csv = new StringBuilder("Name\n");
        for (int i = 0; i <= TabularFileCodec.MAX_DATA_ROWS + 1; i++) // + baris contoh
            csv.append("R").append(i).append('\n');
        assertThatThrownBy(() -> readCsv(csv.toString(), StandardCharsets.UTF_8)).hasMessageContaining("Too Many Rows");
    }

    @Test
    @DisplayName("list cells split on ; with or without spaces, line breaks, non-breaking spaces; '-' means none")
    void splitListTrims() {
        List<String> expected = List.of("Web Development", "Software Engineering");
        for (String cell : List.of("Web Development;Software Engineering", "Web Development; Software Engineering",
                "  Web Development ;   Software Engineering ; ", "Web Development\u00A0;\u00A0Software Engineering",
                "Web Development\r\nSoftware Engineering", "Web Development\uFF1BSoftware Engineering"))
            assertThat(TransferValues.splitList(cell)).as(cell).isEqualTo(expected);
        assertThat(TransferValues.splitList(" - ")).isEmpty();
        assertThat(TransferValues.norm("\u00A0Web   Development\u00A0")).isEqualTo("web development");
        assertThat(new TabularRow(2, java.util.Map.of("name", "\u00A0R1 ")).get("Name")).isEqualTo("R1");
        assertThat(TransferValues.commaHint(List.of("A, B"))).contains("Not ,");
        assertThat(TransferValues.commaHint(List.of("A"))).isEmpty();
    }

    @Test
    @DisplayName("format parameter defaults to xlsx; file type comes from the extension")
    void formats() {
        assertThat(TabularFormat.fromParam(null)).isEqualTo(TabularFormat.XLSX);
        assertThat(TabularFormat.fromParam(" CSV ")).isEqualTo(TabularFormat.CSV);
        assertThatThrownBy(() -> TabularFormat.fromParam("pdf")).hasMessageContaining("Unsupported Format");
        assertThat(TabularFormat.fromFilename("Data.XLSX")).isEqualTo(TabularFormat.XLSX);
        assertThatThrownBy(() -> TabularFormat.fromFilename(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
