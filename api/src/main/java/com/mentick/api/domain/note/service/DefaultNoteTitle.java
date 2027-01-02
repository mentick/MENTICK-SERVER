package com.mentick.api.domain.note.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// "1월 2일 녹음", 같은 날 또 녹음하면 "1월 2일 녹음 (1)", "(2)"
final class DefaultNoteTitle {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("M월 d일 '녹음'");

    private DefaultNoteTitle() {
    }

    static String next(LocalDate date, List<String> sameDayTitles) {
        String base = date.format(FORMAT);
        // 사용자가 고친 제목의 큰 숫자로 넘치지 않도록 자릿수를 제한한다.
        Pattern pattern = Pattern.compile(Pattern.quote(base) + "(?: \\((\\d{1,9})\\))?");
        OptionalInt last = sameDayTitles.stream()
                .map(pattern::matcher)
                .filter(Matcher::matches)
                .mapToInt(matcher -> matcher.group(1) == null ? 0 : Integer.parseInt(matcher.group(1)))
                .max();
        // 이름을 바꾼 녹음도 세고, 삭제로 개수가 줄어도 남은 번호와 겹치지 않게 한다.
        int number = Math.max(sameDayTitles.size(), last.isPresent() ? last.getAsInt() + 1 : 0);
        return number == 0 ? base : base + " (" + number + ")";
    }
}
