package com.mentick.api.global.exception;

import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.common.exception.ErrorCode;
import com.mentick.common.response.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

// 4xx는 에러 코드와 예외 종류만 warn으로 남긴다. 예외 메시지에는 이메일 같은 입력값이 들어 있을 수 있다.
// 5xx는 원인을 찾아야 하므로 스택 트레이스까지 error로 남긴다. 예외를 직접 던질 때 메시지에 개인정보를 넣지 않는다.
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(CustomException.class)
    public ResponseEntity<ApiResponse<Object>> handleCustomException(
            CustomException e, HttpServletResponse response) {
        ErrorCode errorCode = e.getErrorCode();
        log.warn("CustomException: status={}, code={}", errorCode.status(), errorCode.code());
        return json(response, HttpStatusCode.valueOf(errorCode.status()), new HttpHeaders(),
                ApiResponse.fail(errorCode, e.getMessage(), e.getData()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpectedException(
            Exception e, HttpServletResponse response) {
        log.error("Unhandled exception", e);
        CommonErrorCode errorCode = CommonErrorCode.INTERNAL_SERVER_ERROR;
        return json(response, HttpStatusCode.valueOf(errorCode.status()), new HttpHeaders(),
                ApiResponse.fail(errorCode));
    }

    // 입력값 검증 실패는 어떤 필드가 틀렸는지 알려준다.
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError != null
                ? fieldError.getField() + ": " + fieldError.getDefaultMessage()
                : CommonErrorCode.INVALID_REQUEST.message();
        return handleExceptionInternal(
                e, ApiResponse.fail(CommonErrorCode.INVALID_REQUEST, message), headers, status, request);
    }

    // 스프링 MVC 예외(없는 주소, 잘못된 메서드 등)는 모두 여기를 거쳐 ApiResponse 형식으로 나간다.
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        CommonErrorCode errorCode = toErrorCode(status);
        if (status.is5xxServerError()) {
            log.error("Spring MVC exception: status={}", status.value(), e);
        } else {
            log.warn("Spring MVC exception: status={}, code={}, type={}",
                    status.value(), errorCode.code(), e.getClass().getSimpleName());
        }

        // 스프링이 만든 기본 본문은 영어 예외 메시지를 담고 있어 쓰지 않는다.
        Object responseBody = body instanceof ApiResponse<?>
                ? body
                : new ApiResponse<>(status.value(), errorCode.code(), errorCode.message(), null);
        return json(((ServletWebRequest) request).getResponse(), status, headers, responseBody);
    }

    // 클라이언트가 Accept로 다른 형식을 요청해도 에러는 항상 JSON으로 응답한다.
    private static <T> ResponseEntity<T> json(
            HttpServletResponse response, HttpStatusCode status, HttpHeaders headers, T body) {
        // 이미 응답을 보내기 시작했으면 상태를 바꿀 수 없고, 본문을 쓰면 앞서 보낸 내용 뒤에 붙는다.
        if (response != null && response.isCommitted()) {
            return null;
        }
        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    // CommonErrorCode에 없는 상태는 가장 가까운 코드와 문구를 쓰고, 상태 코드는 원래 값을 유지한다.
    private static CommonErrorCode toErrorCode(HttpStatusCode status) {
        return Arrays.stream(CommonErrorCode.values())
                .filter(errorCode -> errorCode.status() == status.value())
                .findFirst()
                .orElse(status.is5xxServerError()
                        ? CommonErrorCode.INTERNAL_SERVER_ERROR
                        : CommonErrorCode.INVALID_REQUEST);
    }
}
