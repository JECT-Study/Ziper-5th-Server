-- 회원별 현재 비밀번호 오입력 횟수와 30분 잠금 상태. 회원 삭제 시 함께 지운다.
CREATE TABLE ziper.password_failures (
    user_id BIGINT PRIMARY KEY,
    failed_attempts INTEGER NOT NULL,
    last_failed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    locked_until TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_password_failures_user FOREIGN KEY (user_id)
        REFERENCES ziper.users (id) ON DELETE CASCADE,
    CONSTRAINT ck_password_failures_attempts CHECK (failed_attempts BETWEEN 1 AND 5),
    CONSTRAINT ck_password_failures_lock CHECK (locked_until IS NULL OR failed_attempts = 5)
);
