package com.mentick.core.segment;

import java.time.Duration;

// 3분 구간 규칙. 시각은 일시정지를 뺀 녹음 시간(밀리초)이고, 구간 번호는 1부터 시작한다.
public final class SegmentWindow {

    public static final long SEGMENT_MS = Duration.ofMinutes(3).toMillis();

    private SegmentWindow() {
    }

    // 지금까지 3분을 다 채운 구간 수. 마지막 3분 미만은 센 구간에 포함하지 않는다. (녹음 중에는 3분을 채워야 요약한다)
    public static int completedCount(long elapsedMs) {
        return (int) Math.max(0, elapsedMs / SEGMENT_MS);
    }

    // 녹음이 끝났을 때 요약할 마지막 구간 수. 3분을 못 채운 끝부분이 있으면 그것도 한 구간으로 센다.
    // 녹음 길이가 3분의 배수인 경우는 거의 없으므로, 대부분의 녹음에는 이 마지막 구간이 있다.
    public static int totalCount(long totalMs) {
        return completedCount(totalMs) + (hasRemainder(totalMs) ? 1 : 0);
    }

    private static boolean hasRemainder(long totalMs) {
        return totalMs > completedCount(totalMs) * SEGMENT_MS;
    }

    public static long startMs(int seq) {
        return (seq - 1L) * SEGMENT_MS;
    }

    public static long endMs(int seq) {
        return seq * SEGMENT_MS;
    }
}
