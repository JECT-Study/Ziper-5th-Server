# 0026 이메일 로그인 (이메일·IP) 단위 반복 실패 잠금과 신뢰 프록시 IP 경계

- 상태: 채택; 로컬·PostgreSQL 17.6 통합 검증 완료, Infra Worker 헤더 정화·Edge 공유 비밀 연동([JEC-97](https://linear.app/ject5-team6/issue/JEC-97))과 운영 배포는 미검증
- 날짜: 2026-11-23

## 배경

`POST /api/v1/auth/email/login`은 실패 횟수 제한 없이 매 요청 BCrypt 비교를 수행했다(JEC-94). 오답을 반복해도 정답 로그인이 성공해 비밀번호 추측과 CPU·DB 연결 점유를 막지 못했다. PM이 확정한 정책은 이메일과 IP를 함께 보고, 같은 곳에서 5번 연속 틀리면 30분 동안 막으며, 잠긴 동안에는 비밀번호 검사를 하지 않고, 5번 전에 성공하거나 30분이 지나면 횟수를 0으로 되돌리는 것이다. 이메일 단위로만 잠그면 타인이 계정을 잠가 버리는 DoS가 가능하므로 IP를 함께 쓴다. 운영 홈서버는 Cloudflare Tunnel 뒤에 있고 백업은 Worker를 거쳐 Cloud Run으로 들어오므로 `getRemoteAddr()`만 쓰면 모든 사용자가 같은 프록시 주소로 합쳐진다.

## 결정

제한 키는 `(정규화한 이메일, requester_key)`이다. 이메일은 `trim` 후 소문자로 바꾸고, `requester_key`는 `JWT_SECRET_BASE64`를 키로 한 HMAC-SHA256(`"email-login-requester:" + 클라이언트 IP 버킷`) 64자 hex이며 원본 IP는 저장하지 않는다. `ziper.email_login_failures`(V16)에 실패 횟수(1~5), 마지막 실패 시각, 5회 도달 시 30분 잠금 해제 시각을 두고 로그인 성공 시 행을 지운다. 잠금 해제 시각이나 마지막 실패 후 30분이 지난 행은 횟수 0으로 판정한다. 5번째 실패와 잠금 중 요청은 `LOGIN_ATTEMPTS_EXCEEDED`(429, `비밀번호 최대 입력 횟수를 초과했습니다. 30분 후 다시 시도해 주세요.`), 1~4번째 실패는 기존 `UNAUTHORIZED`(401)이며 [ADR 0012](0012-email-verification-lockout.md)와 같은 방식이다.

`EmailLoginService.login`은 `@Transactional` 대신 `TransactionTemplate`을 사용해 실패 기록을 커밋한 뒤 트랜잭션 밖에서 오류로 응답한다. `login-failure:{email}:{requesterKey}` advisory lock으로 같은 키의 동시 요청을 직렬화해 동시 시도가 한도를 넘어 BCrypt를 병렬 실행하지 못하게 한다. 잠긴 요청은 회원 조회와 `PasswordEncoder.matches`를 건너뛴다. 미가입 이메일, 비밀번호 없는 OAuth 전용 계정, 오답은 같은 비교를 거쳐 같은 횟수로 센다. 탈퇴 계정의 정답은 기존처럼 403이며 횟수를 바꾸지 않는다. 마지막 실패 후 30분이 지난 기록과 잠금이 끝난 기록은 `EmailLoginFailureCleaner`가 1분마다 `FOR UPDATE SKIP LOCKED` 배치(100건)로 지운다.

클라이언트 IP는 `global/security`의 `ClientIpResolver`가 판별한다. 기본값은 헤더를 읽지 않고 직전 홉 주소를 쓴다(`CLIENT_IP_TRUST_CF_CONNECTING_IP=false`). 헤더(`CF-Connecting-IP`)는 다음을 모두 통과할 때만 신뢰한다. (1) 설정이 신뢰를 켰다. (2) 직전 홉이 `CLIENT_IP_TRUSTED_PROXY_CIDRS`에 속한다. 켜면서 비우거나 `/0`을 넣으면 부팅이 실패한다. (3) `CLIENT_IP_PROXY_SECRET`이 설정돼 있으면 `X-Ziper-Edge-Secret`이 하나만 있고 상수시간 비교가 일치한다. 기본 헤더가 아닌 커스텀 헤더는 비밀을 필수로 한다. (4) 신뢰 헤더가 정확히 하나이고 DNS 조회 없이 파싱되는 순수 IP 리터럴이다. 쉼표·포트·대괄호·zone·선행 0·미지정·멀티캐스트 값은 거부한다. 어느 하나라도 어긋나면 예외 없이 직전 홉으로 되돌린다. `X-Forwarded-For`는 읽지 않는다. (5) IPv4-mapped IPv6는 IPv4로 풀고 IPv6는 `/64` 단위로 묶어 표기 변형과 호스트 비트 회전을 막는다.

## 대안

- `request.getRemoteAddr()`만 사용: 터널·프록시 뒤에서 모든 사용자가 한 주소로 합쳐져 이메일 단독 잠금이 되고 타인이 계정을 잠글 수 있다.
- 이메일 단독 잠금: 구현은 단순하지만 위 DoS가 그대로 남는다.
- `X-Forwarded-For` 폴백: 클라이언트가 값을 덧붙여 한도를 우회할 수 있어 제외했다.
- 프로세스 메모리 카운터: 인스턴스마다 상태가 달라지고 재시작에 사라져 AGENTS.md와 충돌한다.
- `EmailVerificationController`에도 같은 판별 적용: 이번 범위에서는 제외한다. 발송 제한의 출처 판별 변경은 안정화 이후 별도로 결정한다.

## 영향과 한계

서버만 배포하면 기본값이 Fail-Closed이므로 헤더를 쓰지 않고 이메일과 프록시 주소 단위로 잠긴다. 실제 사용자 IP를 구분하려면 Infra Worker가 `X-Real-IP` 등 위조 가능 헤더를 제거하고 Same/Cross-Zone에 맞는 헤더와 공유 비밀을 주입하며 Secret Manager에 `CLIENT_IP_*`를 반영해야 한다(JEC-97). 같은 `/64` 안의 사용자와 같은 NAT 뒤 사용자는 제한을 공유한다. 서로 다른 IP를 많이 쓰는 분산 공격은 IP별로 5회씩 BCrypt를 실행할 수 있고 Hikari 풀 크기가 5이므로 advisory lock을 잡은 채 연결을 점유하는 요청이 몰리면 대기할 수 있다. `JWT_SECRET_BASE64`를 교체하면 기존 requester key와 맞지 않아 기록이 사실상 초기화되며 30분 안에 정리된다. 로그인 외 엔드포인트의 요청 횟수 제한은 이 결정에 포함하지 않는다.
