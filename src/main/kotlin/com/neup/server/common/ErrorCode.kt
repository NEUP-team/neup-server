package com.neup.server.common

import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode

enum class ErrorCode(
    val status: HttpStatus,
    val message: String
) {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다."),
    CONTENT_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "올릴 수 없는 내용이 있습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."),
    SIGNUP_EXPIRED(HttpStatus.UNAUTHORIZED, "가입할 수 있는 시간이 지났습니다. 다시 로그인해 주세요."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
    NICKNAME_REQUIRED(HttpStatus.FORBIDDEN, "닉네임을 먼저 정해 주세요."),
    NICKNAME_CHANGE_LIMITED(HttpStatus.FORBIDDEN, "닉네임을 바꾼 지 얼마 되지 않아 아직 바꿀 수 없습니다."),
    CONSENT_REQUIRED(HttpStatus.FORBIDDEN, "약관 동의가 먼저 필요합니다."),
    CANNOT_THANK_OWN_POST(HttpStatus.FORBIDDEN, "내 글에는 덕분에 빠졌어요를 보낼 수 없습니다."),
    CANNOT_BOOKMARK_OWN_POST(HttpStatus.FORBIDDEN, "내 글은 담아 둘 수 없습니다."),
    CANNOT_REPORT_OWN_POST(HttpStatus.FORBIDDEN, "내 글은 신고할 수 없습니다."),
    CANNOT_REPORT_OWN_COMMENT(HttpStatus.FORBIDDEN, "내 댓글은 신고할 수 없습니다."),
    POST_HIDDEN(HttpStatus.FORBIDDEN, "숨겨진 글은 고칠 수 없습니다."),
    WRITE_SUSPENDED(HttpStatus.FORBIDDEN, "규칙을 어겨 지금은 글과 댓글을 쓸 수 없습니다."),
    ACCOUNT_SUSPENDED(HttpStatus.FORBIDDEN, "규칙을 어겨 이용이 정지되었습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "찾을 수 없는 주소입니다."),
    POST_NOT_FOUND(HttpStatus.NOT_FOUND, "소개 글을 찾을 수 없습니다."),
    COMMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "댓글을 찾을 수 없습니다."),
    REACTION_NOT_FOUND(HttpStatus.NOT_FOUND, "새 소식을 찾을 수 없습니다."),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다."),
    NICKNAME_DUPLICATED(HttpStatus.CONFLICT, "이미 있거나 쓸 수 없는 닉네임입니다."),
    TERMS_VERSION_MISMATCH(HttpStatus.CONFLICT, "약관이 바뀌었습니다. 새 약관을 확인해 주세요."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다."),
    PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "요청 본문이 너무 큽니다."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 형식입니다."),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많습니다. 잠시 뒤 다시 시도해 주세요."),
    DAILY_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "오늘 올릴 수 있는 양을 넘었습니다."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버에서 문제가 생겼습니다.");

    companion object {
        fun from(statusCode: HttpStatusCode): ErrorCode {
            val matched = entries.firstOrNull { it.status.value() == statusCode.value() }
            if (matched != null) return matched
            return if (statusCode.is4xxClientError) INVALID_REQUEST else INTERNAL_SERVER_ERROR
        }
    }
}
