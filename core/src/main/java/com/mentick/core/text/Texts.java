package com.mentick.core.text;

// AI가 준 문자열을 DB 컬럼 길이에 맞출 때 쓴다.
public final class Texts {

    private Texts() {
    }

    // 앞뒤 공백을 없애고 max자로 자른다. 비어 있으면 null.
    // 이모지처럼 두 칸(UTF-16)을 차지하는 문자의 중간에서 자르면 깨진 문자가 DB 오류를 내므로, 그런 경우 한 칸 더 줄인다.
    public static String truncate(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String stripped = value.strip();
        if (stripped.length() <= max) {
            return stripped;
        }
        int end = Character.isHighSurrogate(stripped.charAt(max - 1)) ? max - 1 : max;
        return stripped.substring(0, end);
    }
}
