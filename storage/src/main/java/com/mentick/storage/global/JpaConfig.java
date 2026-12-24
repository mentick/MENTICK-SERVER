package com.mentick.storage.global;

import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

// api·realtime 어느 앱에서 실행해도 storage의 엔티티·레포지토리를 찾도록 등록한다.
@Configuration
@EnableJpaAuditing
@AutoConfigurationPackage(basePackages = "com.mentick.storage")
public class JpaConfig {
}
