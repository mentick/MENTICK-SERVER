package com.mentick.api.domain.user.dto;

import com.mentick.api.global.util.SeoulTime;
import com.mentick.core.usage.UsageBalance;
import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.User;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Duration;
import java.time.OffsetDateTime;

public record MyInfoResponse(
        @Schema(description = "사용자 ID", example = "843920174635028480")
        String id,
        @Schema(description = "이름", example = "멘틱")
        String name,
        @Schema(description = "이메일", example = "email@gmail.com")
        String email,
        @Schema(description = "가입 방식", example = "GOOGLE")
        AuthProviderType provider,
        @Schema(description = "프로필 이미지 주소. 없으면 null", example = "https://lh3.googleusercontent.com/a/example",
                nullable = true)
        String profileImageUrl,
        Usage usage
) {

    public static MyInfoResponse of(User user, UsageBalance balance) {
        return new MyInfoResponse(user.getId().toString(), user.getName(), user.getEmail(), user.getProvider(),
                user.getProfileImageUrl(), Usage.from(balance));
    }

    public record Usage(
            @Schema(description = "사용한 시간(분). limitMinutes - remainingMinutes", example = "120")
            long usedMinutes,
            @Schema(description = "이번 달 한도(분)", example = "300")
            long limitMinutes,
            @Schema(description = "남은 시간(분). 1분 미만은 버립니다.", example = "180")
            long remainingMinutes,
            @Schema(description = "남은 시간(밀리초)", example = "10800000")
            long remainingMs,
            @Schema(description = "다음 초기화 시각", example = "2027-01-01T00:00:00+09:00")
            OffsetDateTime resetAt
    ) {

        static Usage from(UsageBalance balance) {
            long limitMinutes = Duration.ofMillis(balance.limitMs()).toMinutes();
            long remainingMinutes = Duration.ofMillis(balance.remainingMs()).toMinutes();
            return new Usage(limitMinutes - remainingMinutes, limitMinutes, remainingMinutes,
                    balance.remainingMs(), SeoulTime.from(balance.resetAt()));
        }
    }
}
