package com.neup.server.sanction

// 이용약관 제8조에서 글과 댓글로 어길 수 있는 규칙입니다. 바꾸면 DB의 violated_rule 제약과 약관도 함께 바꿉니다.
enum class ViolatedRule {
    SEXUAL,
    ILLEGAL,
    ABUSE,
    SUBJECT_BASHING,
    PERSONAL_INFO,
    RIGHTS_VIOLATION,
    FALSE_INFO,
    SPAM
}
