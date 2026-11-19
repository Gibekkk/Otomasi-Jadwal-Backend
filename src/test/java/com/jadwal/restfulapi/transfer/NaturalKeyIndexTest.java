package com.jadwal.restfulapi.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NaturalKeyIndexTest {

    record Item(String id, String name) {
    }

    private final Item a = new Item("1", "Lab A");
    private final Item b = new Item("2", "Lab B");
    private final Item twinOne = new Item("3", "Twin");
    private final Item twinTwo = new Item("4", "twin");
    private final NaturalKeyIndex<Item> index = new NaturalKeyIndex<>("Lab", List.of(a, b, twinOne, twinTwo),
            Item::id, Item::name);

    @Test
    @DisplayName("an ID wins over the name; an unknown ID is an error, not a new record")
    void byId() {
        assertThat(index.resolve("2", "whatever")).contains(b);
        assertThatThrownBy(() -> index.resolve("99", "Lab A")).hasMessageContaining("Lab ID \"99\" Not Found");
    }

    @Test
    @DisplayName("without an ID, the name matches case-insensitively; no match means a new record")
    void byName() {
        assertThat(index.resolve(null, " lab  a ")).contains(a);
        assertThat(index.resolve(null, "Lab C")).isEmpty();
    }

    @Test
    @DisplayName("two records with the same name require the ID column")
    void ambiguousName() {
        assertThatThrownBy(() -> index.resolve(null, "TWIN")).hasMessageContaining("Fill In The ID Column");
    }

    @Test
    @DisplayName("isNameTakenByOther ignores the record itself")
    void nameTaken() {
        assertThat(index.isNameTakenByOther("Lab A", a)).isFalse();
        assertThat(index.isNameTakenByOther("Lab A", b)).isTrue();
        assertThat(index.isNameTakenByOther("Lab A", null)).isTrue();
        assertThat(index.isNameTakenByOther("Lab Z", null)).isFalse();
    }

    @Test
    @DisplayName("DuplicateGuard reports the first row that used a key")
    void duplicateGuard() {
        DuplicateGuard guard = new DuplicateGuard();
        guard.check("lab a", 2, "Name \"Lab A\"");
        assertThatThrownBy(() -> guard.check("lab a", 5, "Name \"lab a\""))
                .hasMessage("Name \"lab a\" Already Appears In Row 2");
    }
}
