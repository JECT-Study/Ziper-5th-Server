-- (이메일, 요청자 IP 키) 단위 로그인 비밀번호 오입력 횟수와 30분 잠금 상태. 원본 IP는 저장하지 않고 HMAC 해시만 보관한다.
CREATE TABLE ziper.email_login_failures (
    email VARCHAR(255) NOT NULL,
    requester_key VARCHAR(64) NOT NULL,
    failed_attempts INTEGER NOT NULL,
    last_failed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    locked_until TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_email_login_failures PRIMARY KEY (email, requester_key),
    CONSTRAINT ck_email_login_failures_attempts CHECK (failed_attempts BETWEEN 1 AND 5),
    CONSTRAINT ck_email_login_failures_lock CHECK (locked_until IS NULL OR failed_attempts = 5),
    CONSTRAINT ck_email_login_failures_email_normalized CHECK (email COLLATE "C" = lower(btrim(email) COLLATE "C") AND email <> ''),
    CONSTRAINT ck_email_login_failures_requester_key_len CHECK (char_length(requester_key) = 64)
);

CREATE INDEX idx_email_login_failures_last_failed_at
    ON ziper.email_login_failures (last_failed_at);
