package com.mentick.core.segment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SegmentWindowTest {

    private static final long MINUTE = 60_000;

    @Test
    @DisplayName("3분을 다 채운 구간만 센다. 마지막 3분 미만은 포함하지 않는다")
    void completedCount() {
        assertThat(SegmentWindow.completedCount(0)).isZero();
        assertThat(SegmentWindow.completedCount(3 * MINUTE - 1)).isZero();
        assertThat(SegmentWindow.completedCount(3 * MINUTE)).isEqualTo(1);
        assertThat(SegmentWindow.completedCount(8 * MINUTE)).isEqualTo(2);
        assertThat(SegmentWindow.completedCount(-5)).isZero();
    }

    @Test
    @DisplayName("구간 번호는 1부터 시작하고 3분씩 이어진다")
    void bounds() {
        assertThat(SegmentWindow.startMs(1)).isZero();
        assertThat(SegmentWindow.endMs(1)).isEqualTo(3 * MINUTE);
        assertThat(SegmentWindow.startMs(2)).isEqualTo(3 * MINUTE);
        assertThat(SegmentWindow.endMs(2)).isEqualTo(6 * MINUTE);
    }

    @Test
    @DisplayName("녹음이 끝나면 3분을 못 채운 마지막 끝부분도 한 구간으로 센다")
    void totalCount() {
        assertThat(SegmentWindow.totalCount(0)).isZero();
        assertThat(SegmentWindow.totalCount(1_000)).isEqualTo(1);
        assertThat(SegmentWindow.totalCount(3 * MINUTE)).isEqualTo(1);
        assertThat(SegmentWindow.totalCount(3 * MINUTE + 1)).isEqualTo(2);
        assertThat(SegmentWindow.totalCount(8 * MINUTE)).isEqualTo(3);
    }
}
