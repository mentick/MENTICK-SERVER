package com.mentick.api.support;

import com.mentick.api.domain.auth.google.GoogleLoginConfigurer;
import com.mentick.api.domain.auth.google.GoogleLoginHandler;
import com.mentick.api.domain.auth.service.OAuthLoginService;
import com.mentick.api.domain.user.service.ConsentService;
import com.mentick.api.global.config.SecurityConfig;
import com.mentick.api.global.security.LoginSessionManager;
import com.mentick.api.global.security.SecurityErrorHandler;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.Import;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

// @WebMvcTest는 이 빈들을 등록하지 않는다.
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import({SecurityConfig.class, SecurityErrorHandler.class, LoginSessionManager.class, GoogleLoginConfigurer.class,
        GoogleLoginHandler.class, OAuthLoginService.class, ConsentService.class})
@MockitoBean(types = FindByIndexNameSessionRepository.class)
public @interface ImportSecurity {
}
