package com.mentick.api.domain.note.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DefaultNoteTitleTest {

    private static final LocalDate DATE = LocalDate.of(2027, 1, 2);

    @Test
    @DisplayName("그날 첫 녹음에는 번호를 붙이지 않는다")
    void firstTitle() {
        assertThat(DefaultNoteTitle.next(DATE, List.of()))
                .isEqualTo("1월 2일 녹음");
    }

    @Test
    @DisplayName("이름을 바꾼 녹음도 번호에 센다")
    void countsRenamedNotes() {
        assertThat(DefaultNoteTitle.next(DATE, List.of("1월 2일 녹음", "녹음")))
                .isEqualTo("1월 2일 녹음 (2)");
    }

    @Test
    @DisplayName("삭제된 녹음이 있어도 남은 번호와 겹치지 않는다")
    void skipsRemainingNumbers() {
        assertThat(DefaultNoteTitle.next(DATE, List.of("1월 2일 녹음 (3)", "1월 2일 녹음 (1)")))
                .isEqualTo("1월 2일 녹음 (4)");
    }
}
