package com.mentick.api.global.exception;

import static com.mentick.api.support.TestRequests.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mentick.api.domain.auth.controller.EmailAuthController;
import com.mentick.api.domain.auth.exception.AuthErrorCode;
import com.mentick.api.domain.auth.service.AuthService;
import com.mentick.api.support.ImportSecurity;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserConsentRepository;
import com.mentick.storage.user.UserRepository;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(EmailAuthController.class)
@ActiveProfiles("local")
@ImportSecurity
@Import(GlobalExceptionHandlerTest.FailingController.class)
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private static final String LOGIN = "/api/v1/auth/login";
    private static final String LOGIN_BODY = """
            {"email": "secret@example.com", "password": "password123"}""";

    @Autowired MockMvc mockMvc;
    @MockitoBean AuthService authService;
    @MockitoBean UserRepository userRepository;
    @MockitoBean UserConsentRepository userConsentRepository;

    @Test
    @DisplayName("없는 주소는 404")
    void notFound() throws Exception {
        expectError(get("/api/v1/auth/none"), CommonErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("잘못된 메서드는 405이고 허용하는 메서드를 Allow 헤더로 알려준다")
    void methodNotAllowed() throws Exception {
        expectError(get(LOGIN), CommonErrorCode.METHOD_NOT_ALLOWED)
                .andExpect(header().string("Allow", "POST"));
    }

    @Test
    @DisplayName("JSON이 아닌 요청은 415")
    void unsupportedMediaType() throws Exception {
        expectError(post(LOGIN).with(csrf()).contentType(MediaType.TEXT_PLAIN).content("hello"),
                CommonErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    @Test
    @DisplayName("JSON이 아닌 응답을 요청하면 406이고, 에러 본문은 JSON이다")
    void notAcceptable() throws Exception {
        User user = User.createWithEmail("secret@example.com", "hash", "secret");
        ReflectionTestUtils.setField(user, "id", 1L);
        given(authService.login(any())).willReturn(user);

        expectError(post(LOGIN).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY)
                .accept(MediaType.APPLICATION_XML), CommonErrorCode.NOT_ACCEPTABLE);
    }

    @Test
    @DisplayName("깨진 JSON은 400이고, 로그에 입력값을 남기지 않는다")
    void brokenJson(CapturedOutput output) throws Exception {
        expectError(post(LOGIN).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"email\": secret@example.com"),
                CommonErrorCode.INVALID_REQUEST);
        assertThat(output).contains("HttpMessageNotReadableException").doesNotContain("secret");
    }

    @Test
    @DisplayName("입력값 검증 실패는 400이고 틀린 필드를 알려준다")
    void validation() throws Exception {
        mockMvc.perform(post(LOGIN).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"not-email\", \"password\": \"password123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("email: 이메일 형식이 올바르지 않습니다."));
    }

    @Test
    @DisplayName("CustomException은 에러 코드를 warn 로그로 남기고, 메시지는 남기지 않는다")
    void customException(CapturedOutput output) throws Exception {
        given(authService.login(any()))
                .willThrow(new CustomException(AuthErrorCode.INVALID_CREDENTIALS, "secret@example.com"));

        login().andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        assertThat(output).contains("WARN").contains("code=INVALID_CREDENTIALS").doesNotContain("secret");
    }

    @Test
    @DisplayName("예상하지 못한 예외는 500이고 error 로그를 남긴다")
    void unexpected(CapturedOutput output) throws Exception {
        given(authService.login(any())).willThrow(new IllegalStateException("boom"));

        login().andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.message").value(CommonErrorCode.INTERNAL_SERVER_ERROR.message()));
        assertThat(output).contains("ERROR").contains("Unhandled exception").contains("boom");
    }

    @Test
    @DisplayName("CommonErrorCode에 없는 상태 코드도 원래 상태 그대로 응답한다")
    void unmappedStatus() throws Exception {
        for (int status : new int[]{429, 504}) {
            mockMvc.perform(get("/api/v1/auth/test/status/" + status))
                    .andExpect(status().is(status))
                    .andExpect(jsonPath("$.status").value(status));
        }
    }

    @Test
    @DisplayName("이미 응답을 보내기 시작했으면 에러 본문을 덧붙이지 않는다")
    void committedResponse() throws Exception {
        for (String type : new String[]{"spring", "custom", "unexpected"}) {
            mockMvc.perform(get("/api/v1/auth/test/committed/" + type))
                    .andExpect(status().isOk())
                    .andExpect(content().string("sent"));
        }
    }

    private ResultActions login() throws Exception {
        return mockMvc.perform(post(LOGIN).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY));
    }

    private ResultActions expectError(MockHttpServletRequestBuilder request, CommonErrorCode expected)
            throws Exception {
        return mockMvc.perform(request)
                .andExpect(status().is(expected.status()))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(expected.status()))
                .andExpect(jsonPath("$.code").value(expected.code()))
                .andExpect(jsonPath("$.message").value(expected.message()))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @TestComponent
    @RestController
    static class FailingController {

        @GetMapping("/api/v1/auth/test/status/{status}")
        void status(@PathVariable int status) {
            throw new ResponseStatusException(HttpStatusCode.valueOf(status));
        }

        @GetMapping("/api/v1/auth/test/committed/{type}")
        void committed(@PathVariable String type, HttpServletResponse response) throws IOException {
            response.getWriter().write("sent");
            response.flushBuffer();
            throw switch (type) {
                case "spring" -> new ResponseStatusException(HttpStatusCode.valueOf(500));
                case "custom" -> new CustomException(CommonErrorCode.NOT_FOUND);
                default -> new IllegalStateException("boom");
            };
        }
    }
}
