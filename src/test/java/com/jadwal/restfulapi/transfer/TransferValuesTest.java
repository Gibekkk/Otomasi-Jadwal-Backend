package com.jadwal.restfulapi.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TransferValuesTest {

    @ParameterizedTest
    @ValueSource(strings = { "Yes", "y", "TRUE", "1", "ya", " Iya " })
    @DisplayName("yes-like words (English and Indonesian) are true")
    void trueWords(String value) {
        assertThat(TransferValues.parseBoolean(value, "Lab")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "No", "n", "false", "0", "tidak", "TDK" })
    @DisplayName("no-like words are false")
    void falseWords(String value) {
        assertThat(TransferValues.parseBoolean(value, "Lab")).isFalse();
    }

    @Test
    @DisplayName("blank means 'not given' and anything else is a clear error")
    void booleanEdgeCases() {
        assertThat(TransferValues.parseBoolean(null, "Lab")).isNull();
        assertThatThrownBy(() -> TransferValues.parseBoolean("maybe", "Lab"))
                .hasMessage("Lab Must Be Yes Or No (Got \"maybe\")");
        assertThat(TransferValues.yesNo(true)).isEqualTo("Yes");
        assertThat(TransferValues.yesNo(null)).isNull();
    }

    @Test
    @DisplayName("whole numbers accept Excel's '40.0', reject decimals and text")
    void integers() {
        assertThat(TransferValues.parseInt("40", "Capacity")).isEqualTo(40);
        assertThat(TransferValues.parseInt(" 40.0 ", "Capacity")).isEqualTo(40);
        assertThat(TransferValues.parseInt(null, "Capacity")).isNull();
        assertThatThrownBy(() -> TransferValues.parseInt("40.5", "Capacity")).hasMessageContaining("Whole Number");
        assertThatThrownBy(() -> TransferValues.parseInt("forty", "Capacity")).hasMessageContaining("Whole Number");
        assertThatThrownBy(() -> TransferValues.requireRange(0, 1, 4, "SKS")).hasMessage("SKS Must Be Between 1 And 4");
    }

    @Test
    @DisplayName("lists split on ; or newlines, drop blanks and '-', and join sorted")
    void lists() {
        assertThat(TransferValues.splitList(" A ; B\nC;;-; ")).containsExactly("A", "B", "C");
        assertThat(TransferValues.splitList(null)).isEmpty();
        assertThat(TransferValues.joinList(List.of("b", "A", "c"))).isEqualTo("A; b; c");
        assertThat(TransferValues.joinList(List.of())).isEmpty();
    }

    @Test
    @DisplayName("names match case- and spacing-insensitively; '-' counts as empty")
    void normalisation() {
        assertThat(TransferValues.norm("  Teknik   Informatika ")).isEqualTo("teknik informatika");
        assertThat(TransferValues.norm(null)).isEmpty();
        assertThat(TransferValues.blankIfDash(" - ")).isNull();
        assertThat(TransferValues.blankIfDash("Lab A")).isEqualTo("Lab A");
    }
}
