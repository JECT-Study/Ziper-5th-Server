-- 회원 탈퇴 즉시 영구 삭제(ADR 0025)를 위한 테이블.

-- 탈퇴 후 24시간 재가입 제한. 이메일·소셜 식별자 원문 대신 HMAC-SHA256 해시(hex 64자)만 저장한다.
CREATE TABLE ziper.withdrawn_identities (
    identifier_hash CHAR(64) PRIMARY KEY,
    blocked_until TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_withdrawn_identities_blocked_until ON ziper.withdrawn_identities (blocked_until);

-- 회원을 식별할 수 없는 익명 탈퇴 사유 통계.
CREATE TABLE ziper.withdrawal_reasons (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reason VARCHAR(32) NOT NULL,
    reason_detail VARCHAR(100),
    withdrawn_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_withdrawal_reasons_reason CHECK (
        reason IN ('RARELY_USED', 'HARD_TO_USE', 'INCONVENIENT_SAVING', 'OTHER')
    ),
    CONSTRAINT ck_withdrawal_reasons_detail CHECK (
        (reason = 'OTHER' AND reason_detail IS NOT NULL AND btrim(reason_detail) <> '')
        OR (reason <> 'OTHER' AND reason_detail IS NULL)
    )
);
