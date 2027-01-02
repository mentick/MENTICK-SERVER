package com.mentick.core.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TextsTest {

    @Test
    @DisplayName("비어 있으면 null, 짧으면 공백만 없애고, 길면 max자로 자른다")
    void truncate() {
        assertThat(Texts.truncate(null, 5)).isNull();
        assertThat(Texts.truncate("   ", 5)).isNull();
        assertThat(Texts.truncate("  안녕  ", 5)).isEqualTo("안녕");
        assertThat(Texts.truncate("가나다라마바사", 5)).isEqualTo("가나다라마");
    }

    @Test
    @DisplayName("이모지의 중간에서 자르지 않는다")
    void doesNotSplitSurrogatePair() {
        String value = "가나다" + "😀" + "라마";

        // 4번째 칸이 이모지의 앞 절반이므로 그 앞까지만 남긴다.
        assertThat(Texts.truncate(value, 4)).isEqualTo("가나다");
        assertThat(Texts.truncate(value, 5)).isEqualTo("가나다😀");
    }
}
