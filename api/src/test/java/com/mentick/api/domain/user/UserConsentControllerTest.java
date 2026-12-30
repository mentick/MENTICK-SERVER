package com.mentick.api.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mentick.api.domain.user.controller.UserConsentController;
import com.mentick.api.domain.user.service.ConsentService;
import com.mentick.api.global.config.SecurityConfig;
import com.mentick.api.global.security.JwtConfig;
import com.mentick.api.global.security.JwtProvider;
import com.mentick.api.global.security.SecurityErrorHandler;
import com.mentick.storage.user.ConsentType;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserConsent;
import com.mentick.storage.user.UserConsentRepository;
import com.mentick.storage.user.UserRepository;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(UserConsentController.class)
@ActiveProfiles("local")
@Import({SecurityConfig.class, JwtConfig.class, JwtProvider.class, SecurityErrorHandler.class, ConsentService.class,
        UserConsentControllerTest.OtherController.class})
class UserConsentControllerTest {

    private static final String PATH = "/api/v1/users/me/consents";
    private static final String BODY = """
            {"consents": ["TERMS", "PRIVACY", "RECORDING_CONSENT"], "termsVersion": "2026-12"}""";

    @Autowired MockMvc mockMvc;
    @Autowired JwtProvider jwtProvider;
    @MockitoBean UserRepository userRepository;
    @MockitoBean UserConsentRepository userConsentRepository;

    @RestController
    static class OtherController {

        @GetMapping("/api/v1/other")
        String other() {
            return "ok";
        }
    }

    @Test
    @DisplayName("필수 동의 3개를 저장하면 consentRequired가 false")
    void save() throws Exception {
        givenUser();

        send(BODY).andExpect(status().isOk()).andExpect(jsonPath("$.data.consentRequired").value(false));
        assertThat(savedConsents()).extracting(UserConsent::getType)
                .containsExactlyInAnyOrder(ConsentType.values());
        assertThat(savedConsents()).extracting(UserConsent::getTermsVersion).containsOnly("2026-12");
    }

    @Test
    @DisplayName("이미 동의한 항목은 다시 저장하지 않는다")
    void saveOnlyMissing() throws Exception {
        givenUser();
        given(userConsentRepository.findAgreedTypes(7L, "2026-12")).willReturn(Set.of(ConsentType.TERMS));

        send(BODY).andExpect(status().isOk());
        assertThat(savedConsents()).extracting(UserConsent::getType)
                .containsExactlyInAnyOrder(ConsentType.PRIVACY, ConsentType.RECORDING_CONSENT);
    }

    @Test
    @DisplayName("항목이 빠지면 CONSENT_REQUIRED, 버전이나 값이 틀리면 INVALID_REQUEST")
    void invalid() throws Exception {
        givenUser();
        for (String consents : new String[]{"null", "[]", "[\"TERMS\", \"PRIVACY\"]"}) {
            send("{\"consents\": " + consents + ", \"termsVersion\": \"2026-12\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
        }
        for (String body : new String[]{
                BODY.replace("2026-12", "2025-01"), BODY.replace("TERMS\"", "OTHER\""),
                BODY.replace("[", "[null, "), "{}"}) {
            send(body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verify(userConsentRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("토큰이 없거나 회원이 없으면 401")
    void unauthorized() throws Exception {
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        send(BODY).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("동의 전에는 다른 API가 403 CONSENT_REQUIRED, 동의하면 같은 토큰으로 쓸 수 있다")
    void blockUntilConsent() throws Exception {
        String token = "Bearer " + jwtProvider.createAccessToken(7L);
        given(userConsentRepository.findAgreedTypes(7L, "2026-12")).willReturn(Set.of(ConsentType.TERMS));
        mockMvc.perform(get("/api/v1/other").header("Authorization", token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));

        given(userConsentRepository.findAgreedTypes(7L, "2026-12")).willReturn(Set.of(ConsentType.values()));
        mockMvc.perform(get("/api/v1/other").header("Authorization", token)).andExpect(status().isOk());
    }

    private void givenUser() {
        given(userRepository.findByIdForUpdate(7L))
                .willReturn(Optional.of(User.createWithGoogle("google-sub", "mentick@gmail.com", "멘틱")));
    }

    private ResultActions send(String body) throws Exception {
        return mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("Authorization", "Bearer " + jwtProvider.createAccessToken(7L)));
    }

    private List<UserConsent> savedConsents() {
        ArgumentCaptor<List<UserConsent>> saved = ArgumentCaptor.captor();
        verify(userConsentRepository).saveAll(saved.capture());
        return saved.getValue();
    }
}
