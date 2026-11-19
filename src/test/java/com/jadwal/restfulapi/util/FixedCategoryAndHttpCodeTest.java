package com.jadwal.restfulapi.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.jadwal.restfulapi.model.Category;

class FixedCategoryAndHttpCodeTest {

    private static Category named(String name) {
        Category category = new Category();
        category.setName(name);
        return category;
    }

    @Test
    @DisplayName("only the exact fixed names count as fixed categories")
    void fixedCategory() {
        assertThat(FixedCategory.isFixed(named("Umum"))).isTrue();
        assertThat(FixedCategory.isFixed(named("Entrepreneurship"))).isTrue();
        assertThat(FixedCategory.isFixed(named("Informatika"))).isFalse();
        assertThat(FixedCategory.isFixed(null)).isFalse();
        assertThat(FixedCategory.LEGACY_NAMES).containsEntry("Enterpreneurship", FixedCategory.ENTREPRENEURSHIP);
    }

    @Test
    @DisplayName("HTTPCode knows the statuses the error page may receive (incl. 413/415) and rejects unknown ones")
    void httpCode() {
        assertThat(HTTPCode.fromCode(413)).isEqualTo(HTTPCode.PAYLOAD_TOO_LARGE);
        assertThat(HTTPCode.fromCode(415)).isEqualTo(HTTPCode.UNSUPPORTED_MEDIA_TYPE);
        assertThat(HTTPCode.fromCode(409).getStatus().value()).isEqualTo(409);
        assertThatThrownBy(() -> HTTPCode.fromCode(418)).isInstanceOf(IllegalArgumentException.class);
    }
}
