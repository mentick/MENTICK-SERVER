package com.mentick.api.domain.auth;

import static com.mentick.api.support.TestRequests.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mentick.api.domain.auth.controller.AuthController;
import com.mentick.api.domain.auth.controller.EmailAuthController;
import com.mentick.api.domain.auth.service.AuthService;
import com.mentick.api.support.ImportSecurity;
import com.mentick.storage.user.UserConsentRepository;
import com.mentick.storage.user.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {AuthController.class, EmailAuthController.class},
        properties = {"WEB_BASE_URL=https://app.example.com", "REALTIME_WS_URL=wss://rt.example.com/ws/recording"})
@ActiveProfiles("prod")
@ImportSecurity
class EmailLoginDisabledTest {

    @Autowired MockMvc mockMvc;
    @MockitoBean AuthService authService;
    @MockitoBean UserRepository userRepository;
    @MockitoBean UserConsentRepository userConsentRepository;

    @Test
    @DisplayName("운영에서는 이메일 가입·로그인 API가 없다")
    void disabledInProd() throws Exception {
        for (String path : new String[]{"/api/v1/auth/signup", "/api/v1/auth/login"}) {
            mockMvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
    }

    @Test
    @DisplayName("운영에서는 CSRF 쿠키가 Secure다")
    void secureCookie() throws Exception {
        mockMvc.perform(get("/api/v1/other")).andExpect(cookie().secure("XSRF-TOKEN", true));
    }
}
