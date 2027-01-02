package com.mentick.api.global.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SwaggerConfig {

    private static final String SESSION = "sessionCookie";

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("MENTICK API")
                        .description("MENTICK 서버 API 문서. 로그인하면 브라우저가 세션 쿠키를 함께 보내므로 "
                                + "Authorize에 값을 넣지 않아도 됩니다.")
                        .version("v1"))
                .components(new Components()
                        .addSecuritySchemes(SESSION, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name("SESSION")))
                .addSecurityItem(new SecurityRequirement().addList(SESSION));
    }
}
