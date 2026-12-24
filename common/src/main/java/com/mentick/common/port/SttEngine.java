package com.mentick.common.port;

public interface SttEngine {

    SttStream open(SttOptions options, SttListener listener);

    record SttOptions(String language, int sampleRate) {
    }

    interface SttStream extends AutoCloseable {

        void sendAudio(byte[] chunk);

        // 더 보낼 소리가 없음을 알리고, 남은 확정 결과를 받는다.
        void finish();

        @Override
        void close();
    }

    interface SttListener {

        // 아직 바뀔 수 있는 임시 글자
        void onPartial(String text, long startMs, long endMs);

        // 확정된 문장
        void onFinal(String text, long startMs, long endMs);

        void onError(Throwable error);
    }
}
