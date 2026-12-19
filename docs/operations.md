# 보안과 관측 설정

5xx 예외는 Sentry 활성화 여부와 관계없이 서버 오류 로그에 요청 ID와 스택 트레이스를 기록합니다. 응답은 정적인 오류 정보만 제공합니다. 예외 메시지에 비밀 값을 넣지 않으며 JWT 설정의 문자열 표현은 비밀 키를 마스킹합니다.

## JWT 인증

Bearer 인증에서 JWT `sub`는 양수 `Long` 회원 ID여야 합니다. `JwtUserId`가 형식과 범위를 검증하며 유효하지 않은 값은 인증 변환기에서 401로 거부합니다.

일반 API의 인증은 `Authorization: Bearer <token>` 헤더를 사용하는 무상태 방식입니다. Refresh Token 쿠키는 세션 재발급과 로그아웃에만 사용합니다. HS256 키는 Base64로 인코딩한 최소 32바이트 값이며 `JWT_SECRET_BASE64`로 전달합니다. `iss=ziper-server`, `aud=ziper-api`, 비어 있지 않은 `sub`, 유효한 `exp`를 검증합니다. 발급자와 대상은 환경 변수로 변경할 수 있습니다. 탈퇴 후 24시간 재가입 제한의 이메일·소셜 식별자 HMAC 키도 이 비밀에서 파생하므로([ADR 0025](adr/0025-user-withdrawal-hard-delete.md)) `JWT_SECRET_BASE64`를 교체하면 그 시점에 진행 중인 재가입 제한이 풀립니다. 별도 운영 비밀은 추가하지 않습니다.

브라우저가 Refresh Token 쿠키를 받으려면 로그인·가입·재발급·로그아웃에 `X-Refresh-Token-Mode: cookie`와 `credentials: "include"`를 사용합니다. 서버는 쿠키 모드에서 `Origin`이 `CORS_ALLOWED_ORIGINS`에 명시된 출처와 정확히 일치할 때만 처리합니다. 일반 API는 Bearer 헤더를 사용하며 쿠키 인증용 CSRF 검사는 인증 경로의 쿠키 요청에 적용합니다. 인증 경로에 한해 CORS 자격 증명을 허용합니다.

운영 웹의 Origin은 `https://app.ziper.cc`를 런타임 `CORS_ALLOWED_ORIGINS`에 등록하고, 웹은 같은 사이트인 `https://api.ziper.cc`로 API를 요청합니다. CORS 사전 요청(`OPTIONS`) 응답에는 `Access-Control-Max-Age: 7200`(2시간)을 포함해 브라우저가 허용된 Origin의 사전 요청을 반복 전송하지 않도록 캐시합니다. Cookie 속성은 `HttpOnly; Secure; SameSite=Lax; Path=/api/v1/auth`이며 API 호스트에 한정합니다. 웹은 재발급과 로그아웃에 Refresh Token 본문을 보내지 않습니다. 모바일은 opt-in 헤더 없이 기존 JSON 본문으로 Refresh Token을 보내고 받습니다. [ADR 0018](adr/0018-web-refresh-and-signup-consent.md)을 따릅니다.

자체 토큰은 `type` 클레임으로 Access Token(`type=access`)과 Refresh Token(`type=refresh`)을 구분하며, Bearer API 인증은 `type=refresh` 토큰을 거부합니다. 만료 시간은 `JWT_ACCESS_EXPIRATION_SECONDS`(기본 3600초)와 `JWT_REFRESH_EXPIRATION_SECONDS`(기본 1209600초)로 설정합니다.

Bearer API 인증은 서명·만료·클레임 검증 뒤 `sub`의 회원이 `users`에 존재하고 `status=ACTIVE`인지 요청마다 PK 조회 한 번으로 확인합니다(`ActiveUserJwtAuthenticationConverter`와 `ActiveUserChecker`). 숫자가 아닌 `sub`, 삭제된 회원, `WITHDRAWN` 회원의 만료 전 Access Token은 기존 JWT 401과 같은 `ProblemFactory` 응답(`UNAUTHORIZED`)으로 거부합니다. 업무 코드는 FK 위반을 잡지 않습니다. 프로세스 메모리 캐시는 두지 않으므로 탈퇴는 즉시 반영되며 보호 API 요청마다 쿼리 한 번이 추가됩니다. 조회 중 DB 장애는 인증 필터에서 5xx 경로로 처리되어 인증을 통과시키지 않습니다.

소셜 로그인(`POST /api/v1/auth/oauth/{provider}`)은 프로바이더별 전략(`OAuthProviderStrategy`)으로 토큰을 검증합니다. 인가 코드 교환(`POST /api/v1/auth/oauth/{provider}/code`)은 본문 `{"code":"...","redirectUri":"...","state":"..."}`(`redirectUri`·`state` 선택)을 받아 `RestClientAuthorizationCodeTokenResponseClient` 기반 `OAuthAuthorizationCodeExchanger`로 프로바이더 토큰 엔드포인트와 통신한 뒤 동일한 검증 전략으로 연결합니다. Apple 코드 교환은 `APPLE_AUTH_CLIENT_ID`, `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY`(PKCS#8 EC P-256 개인키)로 단기 ES256 `client_secret` JWT를 서명해 `APPLE_TOKEN_URI`에서 `id_token`을 획득하고, Naver는 `NAVER_CLIENT_ID`·`NAVER_CLIENT_SECRET`·`state`로 `NAVER_TOKEN_URI`에서 `access_token`을, Kakao는 `KAKAO_CLIENT_ID`·선택 `KAKAO_CLIENT_SECRET`·`redirectUri`로 `KAKAO_TOKEN_URI`에서 `access_token`을 획득합니다. Apple 로그인은 `APPLE_CLIENT_IDS`에 등록된 iOS·웹 클라이언트 ID와 `APPLE_ISSUER`, `APPLE_JWKS_URI`를 기준으로 ID Token을 검증하고, Naver 로그인은 클라이언트가 전달한 Access Token으로 `NAVER_USER_INFO_URI` 사용자 정보 엔드포인트(`GET /v1/nid/me`)를 호출해 `resultcode=00`, 사용자 식별자(`response.id`)와 선택 이메일(`response.email`)을 검증·추출하며, Kakao 로그인은 클라이언트가 전달한 Access Token으로 `KAKAO_USER_INFO_URI` 사용자 정보 엔드포인트(`GET /v2/user/me`)를 호출해 사용자 식별자(`id`)와 선택 이메일(`kakao_account.email`)을 검증·추출합니다. 프로바이더 이메일은 소문자로 정규화해 저장하며, 같은 이메일(대소문자 무시)의 회원이 이미 있으면 `EMAIL_ALREADY_REGISTERED`(`409`)로 거부합니다. 자체 Access Token(`type=access`)과 Refresh Token(`type=refresh`)을 발급하며, Bearer API 인증은 `type=refresh` 토큰을 거부합니다. Refresh Token은 SHA-256 해시만 `ziper.sessions` 테이블에 저장하고 재발급(`POST /api/v1/auth/reissue`) 시 회전하며 로그아웃(`POST /api/v1/auth/logout`) 시 삭제합니다. 세션 행은 `SELECT ... FOR UPDATE`로 잠가 회전과 폐기를 직렬화하며, 로그아웃은 현재 해시뿐 아니라 회전 직전 해시로도 같은 세션을 찾아 폐기합니다. 재발급은 현재 해시만 허용합니다. 쿠키 모드 로그아웃은 세션이 없거나 쿠키가 무효여서 401을 반환해도 항상 만료 쿠키(`Max-Age=0`, 같은 속성)를 응답에 포함하고, 본문 모드는 쿠키를 내리지 않습니다. 가입 전 화면에서 사용하는 닉네임 중복 검사 `GET /api/v1/users/nickname/availability`도 인증 없이 허용합니다. 이 경로는 닉네임 사용 여부만 응답하며 요청 횟수 제한은 아직 없습니다. 프로세스 메모리를 영속 저장소처럼 사용하지 않습니다. 로컬 리뷰어가 `http://localhost:5173`(`scripts/oauth-e2e-demo.py --mode env`)에서 실제 OAuth 콘솔과 연동해 테스트할 때는 Kakao·Naver 개발자 콘솔에 `http://localhost:5173` Web 도메인과 `http://localhost:5173/callback/{kakao|naver}` Redirect URI를 등록하며, HTTPS 실도메인만 허용하는 Apple 콘솔은 등록된 HTTPS Return URL 또는 `--mode mock` 로컬 IdP로 검증합니다.

미가입 소셜 계정 확인 시 `SIGNUP_REQUIRED`와 10분 유효한 `signupToken`을 반환합니다. 클라이언트는 `POST /api/v1/auth/oauth/signup`에 가입 토큰과 동의 값을 제출합니다. 서비스 약관과 개인정보 수집·이용 동의가 확인된 뒤에만 이메일 유무와 관계없이 회원과 세션을 만들고 `authType: LOGIN`을 반환합니다.

이메일 로그인 `POST /api/v1/auth/email/login`은 이메일과 비밀번호로 인증하고 세션을 생성합니다. 메일 발송 기능을 꺼도 로그인할 수 있습니다. 이메일·소셜 로그인 성공, 가입 완료, 토큰 재발급 응답은 `agreements`에 기록된 동의 여부와 시각을 포함합니다.

같은 이메일과 같은 클라이언트 IP에서 5번 연속 틀리면 30분 동안 `LOGIN_ATTEMPTS_EXCEEDED`(`429`, `비밀번호 최대 입력 횟수를 초과했습니다. 30분 후 다시 시도해 주세요.`)로 거부하며 잠긴 동안에는 회원 조회와 비밀번호 해시 비교를 하지 않습니다. 1~4번째 실패는 `UNAUTHORIZED`(`401`)이고 30분이 지나거나 5번 전에 성공하면 횟수를 0으로 되돌립니다([ADR 0026](adr/0026-email-login-lockout.md)).

### 클라이언트 IP 판별

로그인 제한의 IP는 `ClientIpResolver`가 판별합니다. 기본값은 헤더를 읽지 않고 직전 홉 주소를 씁니다. `X-Forwarded-For`는 읽지 않습니다. 헤더 신뢰를 켜면 직전 홉이 신뢰 CIDR에 속하고, 공유 비밀이 설정돼 있으면 일치하며, 헤더가 정확히 하나이고 순수 IP 리터럴일 때만 사용하고 아니면 직전 홉으로 되돌립니다. IPv6는 `/64`로 묶고 IPv4-mapped IPv6는 IPv4로 풉니다. 원본 IP와 비밀은 저장·로그하지 않습니다.

| 환경 변수 | 기본값 | 역할 |
| --- | --- | --- |
| `CLIENT_IP_TRUST_CF_CONNECTING_IP` | `false` | 프록시 클라이언트 IP 헤더 신뢰 여부 |
| `CLIENT_IP_TRUSTED_PROXY_CIDRS` | 없음 | 신뢰할 직전 홉 CIDR 목록. 신뢰를 켜면 필수이며 `/0`은 거부 |
| `CLIENT_IP_TRUSTED_HEADER_NAME` | `CF-Connecting-IP` | 신뢰 헤더 이름. 다른 값이면 공유 비밀 필수 |
| `CLIENT_IP_PROXY_SECRET_HEADER` | `X-Ziper-Edge-Secret` | 공유 비밀을 담는 헤더 이름 |
| `CLIENT_IP_PROXY_SECRET` | 없음 | Edge와 공유하는 32바이트 이상 비밀(로그·응답 노출 금지) |

Worker의 위조 헤더(`X-Real-IP` 등) 제거와 공유 비밀 주입, Secret Manager 반영은 [JEC-97](https://linear.app/ject5-team6/issue/JEC-97)에서 별도로 진행하며 완료 전까지 운영은 기본값(Fail-Closed)입니다.

## 이메일 인증번호

`EMAIL_MAIL_ENABLED`의 기본값은 `false`입니다. 활성화할 때 `EMAIL_FROM`, 별도 Base64 인코딩 32바이트 이상 키 `EMAIL_CODE_SECRET_BASE64`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`를 런타임 환경에서 공급합니다. 운영 기본 발신인 Mailgun을 쓰면 `joonamin.dev` 도메인의 SPF·DKIM DNS 검증을 완료한 뒤 호스트 `smtp.mailgun.org`, 포트 `587`, 발신 주소(`EMAIL_FROM`)와 SMTP 사용자 이름(`MAIL_USERNAME`)을 `noreply@joonamin.dev`로 설정하고 `MAIL_PASSWORD`에는 Mailgun SMTP 비밀번호를 사용합니다(로컬 테스트에서 Gmail을 쓰면 `smtp.gmail.com`, 포트 `587`, 앱 비밀번호 사용). SMTP 인증·STARTTLS와 서버 인증서 호스트 검증을 켜며 연결·읽기·쓰기 시간 제한은 각각 5초입니다. SMTP는 readiness 검사에 포함하지 않습니다.

공개 API는 `POST /api/v1/auth/email/verifications`(본문 `{"email":"member@example.com"}`, 성공 `201`과 `flowId`), `POST /api/v1/auth/email/verifications/{flowId}/resend`(성공 `204`), `POST /api/v1/auth/email/verifications/{flowId}/verify`(본문 `{"code":"123456"}`, 성공 `204`)입니다. `GET /api/v1/auth/email/verifications/{flowId}`는 이메일 단위 `failedAttempts`, `remainingAttempts`와 `expiresAt`, `remainingSeconds`, `verified`, 잠금 해제 시각 `lockedUntil`(잠기지 않았으면 `null`)을 `Cache-Control: no-store`로 반환합니다. 클라이언트는 이 상태로 오입력 횟수와 타이머를 표시하고, 서버의 만료·횟수 판정을 최종 결과로 사용합니다. 번호는 6자리이고 3분 동안 유효합니다. 재전송은 같은 흐름에 새 번호를 추가하며 마지막 발송 뒤 3분이 지나야 합니다. 같은 연결 출처는 시간당 20회까지 발송할 수 있고, 3분 간격이나 출처 한도를 넘으면 `EMAIL_REQUEST_LIMITED`(`429`)를 반환합니다. 이메일당 시간당 발송 한도는 없습니다.

잘못된 번호는 `EMAIL_CODE_INVALID`(`400`), 만료는 `EMAIL_CODE_EXPIRED`(`410`)입니다. 오입력은 흐름과 관계없이 이메일 단위로 합산합니다. 다섯 번째 오입력에서 해당 이메일을 30분 동안 잠그고 `EMAIL_CODE_ATTEMPTS_EXCEEDED`(`429`, `인증을 완료하지 못했어요.`)를 반환합니다. 잠금 동안 같은 이메일의 발급·재전송·확인도 같은 오류로 거부합니다. 30분이 지나면 횟수가 초기화되며, 잠기지 않은 실패도 마지막 실패 후 30분이 지나면 초기화됩니다. 인증에 성공하면 실패 기록을 지웁니다. 클라이언트는 이 오류 코드로 모달을 표시하고 다른 방법 또는 다른 이메일 인증으로 이동합니다. 검증 성공은 DB의 `verified_at`만 기록하며 회원 가입이나 로그인 토큰을 발급하지 않습니다. 이미 가입된 이메일(OAuth 가입 포함, 대소문자 무시)은 발급·재전송에서 `EMAIL_ALREADY_REGISTERED`(`409`)로 거부하며 발급 행과 메일을 만들지 않습니다.

이메일 회원 가입 `POST /api/v1/auth/email/signup`은 본문 `{"flowId":"...","password":"...","nickname":"...","agreements":{"termsOfService":true,"privacyPolicy":true,"marketing":false}}`를 받아 성공 시 `201`과 세션 토큰 및 약관 상태를 `Cache-Control: no-store`로 반환합니다. 인증을 마친 뒤 30분 안의 흐름만 한 번 사용할 수 있고, 미인증·소비·만료 흐름은 `EMAIL_FLOW_INVALID`(`400`)입니다. 비밀번호는 영문·숫자·특수문자를 각각 포함한 공백 없는 ASCII 8~64자이며 위반 시 `INVALID_PASSWORD`(`400`)입니다. 닉네임은 중복 검사 API와 같은 규칙(`INVALID_NICKNAME`·`DUPLICATE_NICKNAME`)을 적용하고, 필수 약관 미동의는 `INVALID_REQUEST`(`400`)입니다. 비밀번호는 `DelegatingPasswordEncoder`의 BCrypt 해시로만 저장하며 회원·기본 보드·세션 생성과 흐름 소비를 한 트랜잭션에서 처리합니다([ADR 0016](adr/0016-email-password-signup.md)). 이메일 기능과 같이 `EMAIL_MAIL_ENABLED=true`일 때만 노출됩니다.

발급 기록은 DB에 먼저 커밋한 뒤 메일을 보냅니다. SMTP 실패는 전역 `5xx` 오류로 전달하고 자동 재발송하지 않으며, 남은 기록에도 발송 제한을 적용합니다. 로컬 Gmail 발송·수신의 검증 범위는 [2026-11-14 검증 이력](verification.md#2026-11-14-jec-43-이메일-인증번호-발송확인)에, Mailgun(`smtp.mailgun.org`, `noreply@joonamin.dev`) 로컬 발송·수신 및 Secret Manager 등록 기록은 [2026-11-16 Mailgun 검증 이력](verification.md#2026-11-16-mailgun-smtp-이메일-인증-발송수신)에 기록합니다. [ADR 0009](adr/0009-email-verification-delivery.md)에 이 일관성 경계를, [ADR 0012](adr/0012-email-verification-lockout.md)에 이메일 단위 잠금과 한도 변경을 기록했습니다.

## 상품 카드 이미지 저장소와 비동기 B-2 미러링

상품 카드 직접 업로드(`POST /api/v1/files/images`, JWT 인증 필수)와 외부 OG 이미지 비동기 미러링은 모두 4:3 세로 비율(최대 `480×640`) WebP 썸네일로 정규화해 비공개 Object Storage에 저장하고 단기 서명 URL로 서빙합니다([ADR 0017](adr/0017-product-image-storage-and-thumbnail-policy.md)). 로컬(`local`)과 테스트(`test`) 프로필은 기본으로 인메모리 어댑터(`memory`)를 사용합니다. 운영 환경은 비공개 Cloudflare R2 Standard(`STORAGE_PROVIDER=r2`, 버킷 `ziper-product-images-production`)를 사용하며, 버킷 이름과 비용 보호 기준은 [ADR 0021](adr/0021-r2-product-image-storage.md)에 기록했습니다.

| 환경 변수 | 기본값 | 역할 |
| --- | --- | --- |
| `STORAGE_PROVIDER` | `supabase` (`local`/`test`: `memory`) | Object Storage 어댑터 선택 (`r2` \| `supabase` \| `memory`) |
| `STORAGE_R2_ENDPOINT` | 없음 | Cloudflare R2 S3 API HTTPS 엔드포인트(`https://<ACCOUNT_ID>.r2.cloudflarestorage.com`) |
| `STORAGE_R2_ACCESS_KEY_ID` | 없음 | R2 버킷 전용 S3 Access Key ID(로그·응답 노출 금지) |
| `STORAGE_R2_SECRET_ACCESS_KEY` | 없음 | R2 버킷 전용 S3 Secret Access Key(로그·응답 노출 금지) |
| `STORAGE_R2_CONNECT_TIMEOUT_MS` / `STORAGE_R2_READ_TIMEOUT_MS` | `3000` / `15000` | R2 S3 호출 연결·읽기 타임아웃(ms) |
| `STORAGE_SUPABASE_URL` | 없음 | Supabase 프로젝트 HTTPS URL(`supabase` 어댑터용) |
| `STORAGE_SUPABASE_SERVICE_ROLE_KEY` | 없음 | Supabase Storage 접근용 Service Role 키(로그·응답 노출 금지) |
| `STORAGE_BUCKET` | `product-images` | 비공개 이미지 버킷 이름(운영 R2: `ziper-product-images-production`) |
| `STORAGE_SIGNED_URL_EXPIRATION_SECONDS` | `900` | 단기 서명 URL 유효 시간(초) |
| `STORAGE_MAX_FILE_SIZE_BYTES` | `5242880` | 업로드·다운로드 최대 파일 크기(5MB) |
| `IMAGE_MIRRORING_ENABLED` | `true` | 외부 OG 이미지 미러링 전역 킬 스위치(`false` 시 작업 미등록, 원본 `image_url` 유지) |
| `IMAGE_MIRRORING_DISABLED_HOSTS` | 없음 | 쉼표 구분 호스트별 미러링 중단 목록 |
| `IMAGE_MIRRORING_WORKER_ENABLED` | `true` (`test`: `false`) | `ziper.image_mirror_jobs` 폴링 및 커밋 후 빠른 경로 워커 활성화 |
| `IMAGE_MIRRORING_POLL_INTERVAL_MS` | `5000` | 스케줄러 `FOR UPDATE SKIP LOCKED` 폴링 주기(ms) |
| `IMAGE_MIRRORING_BATCH_SIZE` | `5` | 워커 1회 클레임 최대 작업 수 |
| `IMAGE_MIRRORING_CONNECT_TIMEOUT_MS` / `IMAGE_MIRRORING_READ_TIMEOUT_MS` | `5000` / `10000` | 외부 이미지 다운로드 연결 타임아웃과 홉당 전체 기한(ms). 읽기 값은 헤더·본문 수신을 합친 총 기한이며 초과 시 연결을 끊고 일시적 오류로 처리 |
| `IMAGE_MIRRORING_HOST_MAX_CONCURRENCY` / `IMAGE_MIRRORING_HOST_MIN_INTERVAL_MS` | `2` / `200` | CDN 호스트별 동시 요청 상한 및 최소 요청 간격(ms) |
| `IMAGE_MIRRORING_CIRCUIT_FAILURE_THRESHOLD` / `IMAGE_MIRRORING_CIRCUIT_OPEN_SECONDS` | `3` / `300` | 연속 `429`/`503` 발생 시 호스트 자동 차단 임계치 및 쿨다운(초). `403`은 경로별 결과라 서킷에 반영하지 않음. 서킷 상태는 인스턴스별 메모리의 일시적 계측값이며 재시작 시 초기화 |
| `IMAGE_MIRRORING_DEDUP_TTL_SECONDS` | `30` | 동일 `source_url_hash` 최근 다운로드 중복 제거 TTL(초) |
| `IMAGE_MIRRORING_DEDUP_MAX_BYTES` | `16777216` | 중복 제거 캐시가 보관하는 원본 바이트 총량 상한(만료 항목은 삽입 시 정리) |
| `IMAGE_MIRRORING_MAX_ATTEMPTS` | `5` | 작업당 최대 시도 수. 일시적 오류(타임아웃·`5xx`·`429`·서킷 열림·동시성 거부·저장소 오류)는 초과 전까지 백오프 후 `PENDING`으로 복귀 |
| `IMAGE_MIRRORING_RETRY_BASE_DELAY_SECONDS` / `IMAGE_MIRRORING_RETRY_MAX_DELAY_SECONDS` | `60` / `3600` | 재시도 지수 백오프의 첫 지연과 상한(초). 서킷 열림은 서킷 쿨다운 이상 대기 |
| `IMAGE_MIRRORING_LOCK_TIMEOUT_SECONDS` | `600` | `PROCESSING` 선점(`locked_at`) 만료 시간(초). 만료된 작업은 다시 선점해 처리 |
| `STORAGE_SUPABASE_CONNECT_TIMEOUT_MS` / `STORAGE_SUPABASE_READ_TIMEOUT_MS` | `3000` / `15000` | Supabase Storage 호출 연결·읽기 타임아웃(ms) |

### 장애 전환 시 미러링과 복귀 확인

운영에서는 Infra가 Spring 설정 `app.storage.worker-enabled`에 직접 바인딩되는 `APP_STORAGE_WORKERENABLED`를 홈서버에서 `true`, Cloud Run에서 `false`로 설정합니다. 일반 실행에는 위 표의 `IMAGE_MIRRORING_WORKER_ENABLED`도 사용할 수 있습니다. `IMAGE_MIRRORING_ENABLED`가 활성화된 상태에서는 두 origin 모두 미러링 대상 카드와 작업을 함께 저장합니다. 표시 순서와 장애 전환 시 지연 허용 범위는 [ADR 0020](adr/0020-home-image-mirror-worker.md)을 따릅니다.

첫 배포 전 운영 Flyway 버전과 기존 `product_cards` 데이터 유무를 확인합니다. 이번 상품 저장 릴리스는 V12까지의 스키마가 필요합니다. 쌍 배포는 [Infra ADR 0018](https://github.com/JECT-Study/Ziper-5th-Infra/blob/main/docs/adr/0018-home-first-paired-deployment-order.md)에 따라 Flyway 마이그레이션을 실행하는 홈을 먼저 배포·검증한 뒤 `SPRING_FLYWAY_ENABLED=false`인 Cloud Run 백업을 올려 Hibernate 스키마 검증을 통과시킵니다. 단, 비가역 스키마 변경이나 기존 데이터 백필이 필요한 경우 배포 전에 읽기 전용으로 운영 데이터를 먼저 확인합니다. [스키마 변경](database.md) · [쌍 배포 순서](https://github.com/JECT-Study/Ziper-5th-Infra/blob/main/docs/operations.md#비공개-백업과-운영-검증-준비)

첫 전환에서는 Cloud Run에서 외부 이미지가 있는 카드 한 장을 저장하고, 응답이 `PENDING`인지 확인합니다. 홈서버가 복귀하면 같은 카드의 `READY`와 서명된 이미지 표시를 확인합니다. 전환·복귀 UTC 시각, 배포 SHA, 작업 건수와 가장 오래된 대기 시각, 실패 코드별 건수를 실행 증거에 기록합니다. 다음 쿼리는 읽기 전용 세션에서 실행하고, 실패 조회 시작 시각은 실제 전환 시각으로 설정합니다.

```sql
SELECT status, count(*) AS jobs, min(created_at) AS oldest_created_at
FROM ziper.image_mirror_jobs
WHERE status IN ('PENDING', 'PROCESSING')
GROUP BY status;

SELECT last_error, count(*) AS jobs
FROM ziper.image_mirror_jobs
WHERE status = 'FAILED'
  AND updated_at >= :'window_start_utc'::timestamptz
GROUP BY last_error
ORDER BY jobs DESC;
```

홈 복귀 뒤에도 처리 가능 시각이 지난 대기 작업이 줄지 않으면 `next_attempt_at`과 `locked_at`을 확인해 백오프 중인 작업과 실행 정체를 구분합니다. `HTTP_403`·`HTTP_404`·`HTTP_410`은 원본 만료나 접근 차단의 단서로 사용합니다. 기록에는 원본 URL, 사용자 ID, 서명 값 대신 집계만 남깁니다.

## 상태 점검

| 경로 | 확인 대상 | 정상 | 비정상 |
| --- | --- | --- | --- |
| `/livez` | 앱 생존 상태, DB 제외 | 200 | 503 |
| `/readyz` | 요청 처리 준비 상태와 DB | 200 | 503 |

응답은 상세 DB 정보 없이 상태만 제공하며 `Cache-Control: no-store`를 반환합니다. DB 장애 중에도 `/livez`가 성공해야 합니다. 다른 Actuator 경로는 공개하지 않습니다. 로컬 Compose는 호스트 포트를 `127.0.0.1`에 바인딩합니다.

장애 전환과 비밀 관리는 [인프라 연결 계약](infrastructure.md)을 따릅니다. Worker·분 단위 probe·회로 FSM·배포 알림의 구현과 설정은 Infra 저장소가 소유합니다. 실제 배포·장애·복구의 성공 범위는 Infra PR #1에서 실행별로 확인합니다.

## Java 빌드와 실행 환경

Gradle 컴파일과 테스트의 toolchain은 Java 21입니다. Docker의 `build` 단계는 JDK 21을 사용하고 `runtime-base`는 JRE 25를 사용합니다. `source`와 `release`는 같은 실행 기반을 공유합니다. 컴파일용 JDK를 단독으로 올리면 Java 21 toolchain을 찾지 못하므로 빌드 JDK와 Gradle toolchain은 함께 검토합니다.

운영 컨테이너는 `read_only: true`와 기본 `noexec` 옵션의 `/tmp` `tmpfs`에서 실행되므로, `Dockerfile`은 `release`·`source` 이미지 빌드 시 JAR 안의 `BOOT-INF/lib/webp-imageio-*.jar`에서 대상 Linux 아키텍처의 `libwebp-imageio.so`를 미리 추출해 `/usr/lib/libwebp-imageio.so`에 배치하고 `ENTRYPOINT`에 `--enable-native-access=ALL-UNNAMED`를 지정합니다. `/app/app.jar` 바이트는 수정하지 않으며, 런타임에 `/tmp` 실행이 차단돼도 `webp-imageio`의 `NativeLoader`가 `java.library.path`(`/usr/lib`)에서 해당 공유 라이브러리를 로드합니다.

CI의 `container-smoke`는 기존 JAR를 사용하는 release 이미지를 운영과 같은 `read_only: true`·`/tmp` `tmpfs`·`cap_drop: [ALL]`·`no-new-privileges:true` 조건으로 실행해 실제 `POST /api/v1/files/images` WebP 썸네일 인코딩과 DB 중단·복구를 검증한 뒤 `source` 이미지도 빌드해 로컬 소스 빌드 경로를 확인합니다.

## Sentry

프로젝트는 [ziper-server](https://joonamin-project.sentry.io/settings/projects/ziper-server/)입니다. Education 조직 slug는 `joonamin-project`, 집어 전용 팀은 `ziper`, 이전 전후 프로젝트 ID는 `4512351718408192`입니다.

SDK 8.62.0과 Gradle 플러그인 6.25.0을 사용합니다. HTTP 오류와 트레이스를 수집하며, `SENTRY_ENABLED=true`와 유효한 `SENTRY_DSN`을 모두 설정해야 활성화됩니다. 로컬 기본값은 비활성입니다. 트레이스 샘플링 기본값은 `0.1`입니다. 배포 시 `SENTRY_ENVIRONMENT`를 환경 이름으로, `SENTRY_RELEASE`를 빌드한 Git SHA로 설정합니다.

기본 개인정보 전송, 요청 본문, 쿠키, 헤더와 쿼리 등 요청 메타데이터 수집을 제한합니다. 상태 점검 요청은 트레이스 수집에서 제외합니다. 업무 코드에서도 토큰, 개인정보와 비밀번호를 예외 메시지나 태그에 넣지 않습니다. 실제 이벤트와 소스 문맥 수신은 [초기화 검증 기록](verification.md)에서 확인할 수 있습니다.

### 소스 문맥 업로드

`bootJar`는 업로드 여부와 관계없이 소스 번들을 생성합니다. 업로드에는 `SENTRY_UPLOAD=true`와 `SENTRY_AUTH_TOKEN`이 모두 필요합니다. 토큰은 GitHub Actions secret에 저장하고 로컬 파일이나 로그에 남기지 않습니다.

수동 워크플로 `Upload Sentry source context`는 `develop`과 `main`에서만 실행됩니다. GitHub 환경 이름은 `sentry-source-upload`입니다. 같은 브랜치·SHA의 성공한 push CI를 확인하고 `tested-release`의 JAR·소스 번들을 내려받습니다. 재컴파일하지 않고 이미지 JAR 해시·bundle ID를 검증한 뒤 고정 Sentry CLI 3.8.2로 업로드합니다. 토큰은 업로드 단계에만 전달합니다. 결과 아티팩트 `ziper-server-<SHA>`에는 해당 JAR, 소스 번들, `SENTRY_RELEASE`와 검증한 `image.tar.gz`가 함께 들어갑니다.

배포와 소스 업로드 모두 같은 CI의 `tested-release` JAR를 재사용합니다. 소스를 다시 컴파일하면 bundle ID가 달라져 소스 문맥 연결이 깨질 수 있습니다. 이 수동 워크플로는 소스 업로드만 수행하며 배포하지 않습니다.

## 쿼리와 서비스 성능 추적

HTTP 트랜잭션 아래에 `@SentrySpan` 서비스·저장소와 JDBC 쿼리를 연결합니다. P6Spy가 실제 쿼리를 측정하고 `spy.properties`는 SQL 파일 로그를 비활성화합니다. 환경 변수의 PostgreSQL URL과 Flyway migrator 연결은 유지합니다.

| 설정 | 기본값 | 역할 |
| --- | --- | --- |
| `SENTRY_ENABLED` + `SENTRY_DSN` | false / 없음 | Sentry·JDBC 계측 활성화 |
| `SENTRY_TRACES_SAMPLE_RATE` | 0.1 | 일반 요청 sampling; 검증은 1.0 |
| `SENTRY_PROFILE_SESSION_SAMPLE_RATE` | 0.0 | JVM profiling opt-in; 단일 검증 프로세스는 1.0 |
| `profile-lifecycle` | TRACE | 선택된 trace의 span 활성 구간에서 profiler 실행 |
| `SENTRY_ENVIRONMENT`, `SENTRY_RELEASE` | 환경별 / local | 환경·검증한 소스 SHA 구분 |
| `APP_MONITORING_ORIGIN` | local | trace origin 태그 |

Profile session sampling은 요청마다가 아니라 SDK 초기화 때 한 번 결정합니다. async-profiler를 포함하며 macOS·Linux에서 사용합니다. 기본 배포와 일반 테스트의 profiling은 비활성이며 검증 환경에서 명시적으로 세션 비율을 올립니다. 헬스체크 trace 제외는 유지합니다.

Traces에서 `db.query` span의 SQL 템플릿과 소요 시간을 확인합니다. 바인딩 자리는 `?`로 표시합니다. 같은 prepared SQL의 반복 횟수와 누적 시간은 `db.query.fingerprint`로 비교할 수 있습니다. 주석·달러 인용 등 지원하지 않는 구문이나 4,096자를 넘는 문장은 `JDBC <fingerprint>`로 표시합니다. 인덱스 추가 전 [DB 문서](database.md#쿼리-시간-계측)에 따라 실행 계획을 별도로 확인합니다.

Issues에서 오류 이벤트의 `db.query` Breadcrumb을 보면 같은 HTTP 요청에서 오류가 발생하기 전까지의 SQL 템플릿, `duration_ms`, `status`를 확인할 수 있습니다. 트레이스 샘플링에서 빠진 요청도 오류 이벤트가 수집되면 이 기록을 볼 수 있습니다. SDK가 보관하는 최근 기록으로 범위가 제한됩니다. SQL 예외의 상세 메시지는 제거하고 예외 타입·스택과 유효한 `db.sqlstate`를 남깁니다. Sentry Logs 스트리밍과 요청 본문 수집은 계속 끕니다.

실제 Sentry 전송은 DSN을 비공개 환경 변수로 공급한 뒤 실행합니다. Docker와 PostgreSQL Testcontainers가 필요하며 검증용 API·서비스·SQL만 실행합니다.

```sh
./scripts/verify-sentry-performance.sh
```

명령은 trace·profile session 비율을 기본 1.0으로 선택하고 `verificationRun` 태그를 붙입니다. `SENTRY_PROFILE_SESSION_SAMPLE_RATE=0.0`이면 profiling을 생략합니다. 동일 테스트가 캐시되어 전송이 생략되지 않도록 `--rerun-tasks`를 사용합니다. 출력과 테스트 보고서의 trace/profiler ID로 Sentry 수신을 확인합니다. 일반 CI는 외부 전송 없이 기록용 transport로 검증합니다.

Sentry Traces에서 `span.op:db.query`를 description으로 묶어 호출 수·누적 시간·P95를 보고, 부모 서비스와 profile 호출 스택으로 원인을 좁힙니다. `span.op:service`로 서비스 구간도 비교합니다. 개선 전후는 같은 데이터·요청 조건·sampling으로 비교하며 fixture의 인위적 지연을 실제 업무 병목으로 해석하지 않습니다.

허용된 CORS 출처에서 `sentry-trace`, `baggage`를 받습니다. 프론트의 `tracePropagationTargets`도 실제 API origin으로 제한해야 합니다. 외부 HTTP 클라이언트는 Spring의 RestClient/RestTemplate/WebClient builder로 생성해 SDK customizer가 적용되게 합니다. 배포한 JAR과 같은 source bundle을 업로드하는 기존 계약도 유지합니다.

## 공개 오류와 로컬 API 문서

공개 오류는 `ProblemDetail`의 `status`, `detail`, `code`, `requestId`를 사용합니다. 서버가 생성한 요청 ID를 `X-Request-Id`로 반환하고 Sentry 이벤트와 연결합니다. JWT 401·403도 같은 팩토리를 사용합니다. 예상한 업무 4xx는 Sentry에 보내지 않고 예상하지 못한 5xx만 요청당 한 번 수집합니다. 원본 예외 메시지를 공개 응답에 넣지 않습니다. 입력 검증 실패도 정적인 400 안내만 반환하며 필드 오류 배열, 바인딩 경로와 거부한 값을 노출하지 않습니다. 클라이언트가 보낸 요청 ID는 신뢰하지 않고 서버에서 새 UUID를 생성합니다. 로그 MDC의 `requestId`를 요청 종료 시 복원·제거합니다.

Swagger는 기본값과 서버 환경에서 꺼집니다. 활성 프로필이 `local` 하나뿐이고 `APP_RUNTIME_MODE=local`, `SWAGGER_ENABLED=true`를 함께 명시한 경우만 사용합니다. 로컬에서도 기본값은 꺼짐이며 업무 API가 구현됐다는 의미는 아닙니다. `PORT` 기본값은 8080입니다. 런타임 가드는 서버 모드나 혼합 프로필에서 API 문서 활성화를 거부합니다. 로컬 Compose는 프로필과 실행 모드를 이미 명시하므로 다음과 같이 선택합니다.

```sh
SWAGGER_ENABLED=true docker compose up --build -d app
```

브라우저에서 `http://localhost:8080/swagger-ui.html`을 열고 JSON은 `/v3/api-docs`, YAML은 `/v3/api-docs.yaml`에서 확인합니다. JSON과 UI가 모두 활성화된 유효한 로컬 환경에서만 문서 GET·HEAD를 인증 없이 허용하며 업무 API의 JWT 인증은 유지합니다. 생성 범위는 `domain` 아래의 `controller` 패키지로 제한하며 Bearer JWT 보안 스키마를 제공하고 서버 환경에 문서를 공개하지 않습니다.

운영 서버(`prod`)에 Swagger를 여는 대신 클라이언트 팀과 API 명세를 공유할 때는 `./scripts/export-openapi.sh`로 단일 self-contained HTML(`ziper-api-docs.html`)을 생성해 공유합니다. [OpenAPI Docs 워크플로](../.github/workflows/openapi-docs.yml)는 `main` 브랜치에 병합될 때만 실행되며, API 버저닝 정책에 맞춰 직전 `main` 커밋 대비 엔드포인트 증감이 발생한 경우에만 `ziper-api-docs-html` 아티팩트를 생성하고 Discord 채널 `1537457718326067330`으로 첨부 전달합니다(`DISCORD_BOT_TOKEN` 또는 `DISCORD_OPENAPI_WEBHOOK_URL` 시크릿 사용).

배포 시 업로드된 JAR를 그대로 이미지에 복사하는 경로를 사용하고 재컴파일하지 않습니다. 일반 소스 빌드 이미지는 로컬 개발용이며 업로드한 소스 번들과 일치하는 배포물로 간주하지 않습니다. 다음 명령은 기존 JAR를 재컴파일하지 않고 패키징한 뒤 이미지 내부 JAR의 SHA256과 현재 JAR가 요구하는 Sentry debug ID에 대응하는 소스 번들을 대조합니다. 증분 빌드 디렉터리의 무관한 과거 번들은 무시하지만 현재 ID 누락·중복과 이미지 JAR 변조는 실패합니다.

```sh
docker build --target release --tag ziper-release:local .
python3 scripts/verify-release-artifact.py --image ziper-release:local
```

입력은 `build/libs/ziper-server.jar`와 `build/intermediates/sentry/java/source-bundle/*.zip`입니다. `--target source`는 로컬 소스 빌드 경로이며 기본 Docker target도 `source`입니다. CI의 `test`가 `tested-release`를 업로드하고 `container-smoke`가 내려받아 `ZIPER_PREBUILT_ARTIFACT=true`로 같은 JAR를 검사합니다. 로컬 smoke는 이 변수가 없으면 JAR를 한 번 빌드합니다. 수동 Sentry 워크플로는 한 번 빌드·업로드한 JAR를 release 이미지에 넣고 검증한 이미지를 보관하며 배포는 하지 않습니다.

## 애플리케이션 지표

`APP_MONITORING_METRICS_ENABLED=true`는 Sentry Application Metrics 전송을 켭니다. 기본값은 `false`이며 `SENTRY_ENABLED=true`와 유효한 HTTPS DSN이 필요합니다. `APP_MONITORING_ORIGIN`은 로컬에서 `local`, 홈서버에서 `home`으로 설정합니다. 현재 주기 수집은 Cloud Run을 지원하지 않습니다. 요청 기반 CPU 할당에서는 백그라운드 전송을 보장할 수 없으므로 배포 연동 때 별도로 설계합니다.

요청마다 `ziper.http.requests` counter와 `ziper.http.duration` distribution(밀리초), 5xx는 1이고 나머지는 0인 `ziper.http.failure` distribution을 기록합니다. `avg(ziper.http.failure)`는 수신된 요청의 5xx 비율입니다. 이 값은 트레이스 샘플링과 독립적이지만 SDK 큐 제한, 네트워크 장애, 서버 한도에 따라 유실될 수 있습니다. 과금·감사 집계로 사용하지 않습니다. 상태 점검, Actuator, Swagger 경로는 제외합니다. 경로는 Spring의 매칭 패턴이며 매칭되지 않은 요청은 `unmatched`로 묶습니다. 401과 업무 4xx도 지표에는 포함하고 예상한 4xx 오류 이벤트는 기존처럼 전송하지 않습니다.

자원 수집 간격은 60초입니다. 힙 사용량·최대량·비율, 프로세스 CPU, 살아 있는 스레드, GC 횟수·중단 시간, Hikari 활성·유휴·최대 연결·대기·타임아웃을 수집합니다. GC와 타임아웃은 첫 관측을 기준으로 이후 증가량만 전송하며, 카운터 초기화 시 기준을 다시 잡습니다. 누락되거나 유효하지 않은 값은 보내지 않습니다. 수집기의 메모리에는 이 일시적인 계측 기준만 보관합니다.

속성은 `origin`, 임의 실행 식별자 `instance`, HTTP `method`, `route`, `status`, DB `pool`과 SDK의 환경·릴리스·버전 정보로 제한합니다. 수집은 SDK의 비동기 큐를 사용하며 별도의 전송 재시도나 readiness 의존성을 추가하지 않습니다. 기존 오류 이벤트 필터와 별개로 메트릭 전송 필터가 사용자 정보 등 나머지 속성을 제거합니다. `sentry.metrics.enabled`는 SDK 8.59.0부터 직접 호출을 차단하지 않으므로 앱의 활성화 설정과 전송 필터를 사용합니다. [SDK 문서](https://docs.sentry.io/platforms/java/guides/spring-boot/metrics/)

### 외부 수신 검증

일반 검사에서는 외부 전송 테스트를 건너뜁니다. `SENTRY_DSN`을 비밀 환경 변수로 주입한 세션에서 다음 명령을 실행합니다. 테스트는 실제 PostgreSQL 17.6과 임시 HTTP 서버를 사용하며 테스트 전용 경로는 배포 JAR에 포함되지 않습니다.

```sh
SENTRY_LIVE_VERIFICATION=true ./gradlew test --tests '*SentryLiveVerificationTest' --rerun-tasks
```

환경은 `local-monitoring`으로 고정하고 트레이스를 100% 수집합니다. `SENTRY_RELEASE`에 검증 빌드 식별자를 지정합니다. 명령 성공은 HTTP 실행과 SDK flush 완료만 뜻합니다. Sentry 화면에서 오류 한 건, 요청 지표와 자원 지표, 트레이스를 별도로 확인해야 외부 수신 검증이 끝납니다.

테스트의 `Sentry verification run=<UUID>` 출력은 해당 실행의 오류 태그 `verificationRun`과 같습니다. 테스트 전용 fingerprint가 실행마다 새 이슈를 만들므로 새 오류 알림을 재검증할 수 있습니다. 이 콜백은 운영 JAR에 포함되지 않으며 기존 개인정보 필터를 먼저 적용합니다.

[Ziper Server 대시보드](https://joonamin-project.sentry.io/dashboard/10650540/)의 재현 정의는 `config/monitoring/sentry-dashboard.json`입니다. 환경은 대시보드의 Envs 필터, 실행 인스턴스는 `instance`로 구분합니다. 정의에는 비밀 값이 없으며 조직이나 프로젝트를 옮기면 프로젝트 ID를 함께 변경합니다.

### Discord와 운영 알림

대상은 [서버 알림 채널](https://discord.com/channels/1537397802366144524/1566809692779323402)입니다. Sentry 조직의 Integrations에서 Discord를 설치한 뒤 채널 ID `1566809692779323402`를 지정합니다. Sentry 조직 관리자와 Discord 서버 관리 권한이 필요합니다. 실제 메시지 수신을 확인한 뒤 연결 완료로 기록합니다. [공식 설치 안내](https://docs.sentry.io/integrations/notification-incidents/discord/)

2026-11-03 현재 계정에는 대상 Discord 서버의 관리 권한이 없어 설치하지 못했습니다. 기존 Discord 연결은 다른 서버이므로 대상 채널에 사용할 수 없습니다. Discord 서버 관리자에게 설치 작업 동안 현재 사용자에게 **서버 관리(Manage Server)** 권한을 부여하도록 요청합니다. 권한을 받은 사용자가 [Discord 연동 설정](https://joonamin-project.sentry.io/settings/integrations/discord/)에서 **Add Installation**을 누르고 서버 `1537397802366144524`를 선택해 승인합니다. 봇에 대상 채널을 보고 메시지를 보낼 권한을 준 뒤 임시 사용자 권한을 회수할 수 있습니다. 이 절차를 위해 다른 사람을 Sentry 조직 Owner로 초대하지 않습니다.

설치 후 `ziper-server`만 선택한 알림에 Discord 서버와 채널을 지정합니다. 테스트 알림과 새 오류에 의한 실제 메시지를 각각 확인하고 검증용 규칙을 제거합니다. 현재 운영 알림과 검증용 Discord 알림은 생성하지 않았습니다.

2026-11-02 집어 프로젝트를 Developer 구독의 `ject-5th-team6`에서 기존 Education 조직으로 이전했습니다. 교육 혜택은 계정 연결 표시가 아니라 대상 조직의 구독 화면에서 확인합니다. 조직의 만료일, 메트릭·Uptime 한도와 추가 과금 제한을 함께 확인합니다.

운영 활성화 시 환경 필터는 `prod`로 제한합니다. 새 오류·재발 오류의 동일 이슈 재알림은 30분 간격으로 제한합니다. 자원 경고 초깃값은 인스턴스별 힙 비율 0.85 초과 5분 지속, DB 풀 대기 연결 0 초과 5분 지속입니다. 요청량·5xx 비율·p50/p95 지연·GC·CPU·DB 풀은 대시보드에서 먼저 관측합니다. 운영값은 첫 배포 후 실제 부하에 맞춰 조정합니다. 로컬 검증용 알림 규칙은 수신 확인 후 제거합니다.

첫 배포 때 Uptime 모니터 하나를 최종 API 주소의 `/readyz`에 연결합니다. 간격 1분, 제한 시간 10초, 연속 실패 3회, 연속 성공 1회를 초깃값으로 사용합니다. 공개 URL과 장애 전환, Discord 장애·복구 수신은 배포 후 검증 대상입니다.

### 프로젝트별 접근

[ADR 0005](adr/0005-monitoring-project-access.md)에 따라 조직의 Open Membership은 끄고 기본 역할은 Member로 유지합니다. 기존 tocktock의 `client`와 `server`는 `fakedev` 팀, 집어의 `ziper-server`는 `ziper` 팀에만 연결합니다. 초대할 때 조직 역할 Member와 담당 팀만 명시합니다. 집어 담당자에게 `fakedev` 팀이나 조직 전체 접근이 가능한 Owner·Manager 역할을 부여하지 않습니다.

이 설정은 프로젝트 데이터 접근을 분리하며 이슈 조작까지 금지하는 읽기 전용 설정은 아닙니다. 현재 추가 초대 명단은 전달되지 않았습니다. 실제 초대 구성원이 로그인했을 때 담당 프로젝트만 접근할 수 있는지도 별도로 확인합니다.

## 설정·비밀 키 추가와 제거

앱 설정은 `application.yml`의 `${KEY}` placeholder로 읽습니다. 로컬은 환경 변수로, 운영의 홈과 Cloud Run은 Secret Manager 고정 버전에서 만든 properties 파일로 같은 키를 공급합니다([ADR 0013](adr/0013-secret-manager-single-source.md)). 새 키를 추가할 때 수정할 위치는 다음과 같습니다.

| 위치 | 수정 내용 |
| --- | --- |
| `src/main/resources/application.yml` | `${KEY}` 또는 `${KEY:기본값}` 참조. 운영에서 반드시 필요한 비밀은 기본값을 두지 않거나 시작 검증을 추가 |
| `.env.example` | 로컬 예시 값 또는 빈 값. 비밀은 `REPLACE_WITH_...` 형태로 두고 실제 값을 넣지 않음 |
| `scripts/local-setup.sh` | 로컬에서 무작위로 만들 수 있는 비밀이면 생성 규칙 추가 |
| `compose.yml`의 `app.environment` | 로컬 Compose는 나열한 변수만 앱에 전달하므로 `KEY: ${KEY:-}` 추가 |
| `src/test/resources/application-test.yml` | 테스트에 필요한 값이면 고정 테스트 값 추가 |
| Secret Manager(Infra 절차) | `MIGRATION_*`는 `ziper-home-migration-properties`, 나머지는 `ziper-runtime-properties`에 새 버전 추가 |
| Infra `config/production.json` | `secretVersions`를 새 버전으로 갱신 |
| `.github/workflows/deploy-production.yml` | `uses`와 `infra_sha`를 그 Infra main SHA로 함께 갱신한 뒤 main에서 배포 |

운영 값 반영 명령·순서와 이전 버전 비활성화는 [Infra 운영 문서](https://github.com/JECT-Study/Ziper-5th-Infra/blob/main/docs/operations.md#운영-비밀-교체와-최초-이관)를 따릅니다. 기본값 없는 키는 운영 값을 먼저 반영한 뒤 그 키를 쓰는 앱을 배포합니다. 키를 제거할 때는 참조를 없앤 앱을 먼저 배포한 뒤 값을 뺍니다. GitHub Secrets, Cloudflare Worker Secrets와 홈 Tunnel 토큰은 Secret Manager 범위 밖입니다.

## 첫 홈서버 운영 배포

[ADR 0006](adr/0006-initial-production-deployment.md)의 첫 배포는 Windows 홈서버의 Ubuntu WSL에서 수행합니다. 당시에는 `/opt/ziper/private`에 런타임 환경 파일, DB 루트 CA와 전용 Tunnel 토큰을 두었습니다. 이 절은 첫 배포 이력이며, 런타임 비밀 공급은 [ADR 0013](adr/0013-secret-manager-single-source.md)의 Secret Manager 고정 버전 방식으로 대체되었습니다. `deployment/home/`은 첫 배포 당시의 사본이고 현재 운영 계약은 Infra 저장소가 소유합니다. 실제 비밀 값은 저장소에 넣지 않습니다. 공개 주소는 `https://api-ziper.joonamin.dev`이며 별도 `ziper-production` Compose 프로젝트만 관리합니다.

작업자가 검증한 release 이미지를 전달하고 `ziper-server:<전체 SHA>`로 로드합니다. `/opt/ziper/releases/<전체 SHA>/`에는 `compose.yml`, `deploy.sh`와 검사한 이미지 ID 파일 `image-id`를 둡니다. 스크립트가 이미지 ID를 다시 대조하며 JAR를 다시 빌드하지 않습니다.

```sh
bash /opt/ziper/releases/<전체-SHA>/deploy.sh <전체-SHA>
python3 scripts/verify-public-health.py --url https://api-ziper.joonamin.dev --output build/reports/public-health.json
```

공개 검사는 10초 간격으로 세 차례 실행하며 두 probe의 직접 200 응답, `{"status":"UP"}`, `Cache-Control: no-store`와 세션 미생성을 요구합니다. HTTP 리다이렉트와 캐시된 응답도 거부합니다. 이 성공은 Sentry Uptime의 외부 점검 성공을 대신하지 않습니다. Uptime에는 같은 호스트의 `/readyz`를 등록하고 실제 체크·장애·복구를 별도로 확인합니다.

원격 SSH 세션에서는 Docker Desktop의 대화형 credential store를 사용하지 않습니다. 배포 스크립트가 전용 `DOCKER_CONFIG=/opt/ziper/docker-client`를 사용하며 그 안의 `config.json`은 `{"auths":{}}`입니다. 기존 Docker 클라이언트 설정과 다른 프로젝트의 로그인은 변경하지 않습니다.

## 운영 E2E 응답 식별

기존 probe 응답(`/livez`, `/readyz`, Actuator probe)에 `X-Ziper-Origin`과 `X-Ziper-Release`를 추가합니다. origin은 `home|cloudrun|local`만, release는 소문자 40자리 소스 SHA 또는 로컬 표식만 출력합니다. 다른 값은 헤더에 넣지 않습니다. 새 업무 API·비밀 값·인스턴스 주소는 노출하지 않습니다.

예약 전환·배포·E2E 정책과 실제 운영 증거는 [Infra 저장소](https://github.com/JECT-Study/Ziper-5th-Infra/pull/1)에서 관리합니다. 헤더 존재만으로 동일 이미지 배포를 증명하지 않으며 배포 manifest·이미지 digest·제공업체 revision과 대조합니다. 실제 운영 검증은 아직 수행하지 않았습니다.

2026-11-06 운영 Actuator는 Accept 미지정 시 `application/vnd.spring-boot.actuator.v3+json`을 반환했습니다. 공개 배포 검사는 `Accept: application/json`을 명시하고 `application/json`만 허용합니다. 협상을 무시한 vendor JSON과 HTML은 실패합니다. 기존 User-Agent, 200, 직접 응답, no-store, 세션 쿠키 미생성, 캐시 HIT·STALE·UPDATING 거부, 본문 4096바이트 한도와 정확한 UP 상태 검사를 유지합니다.

`verify-public-health.py`의 기본 모드는 기존처럼 첫 오류에서 실패하며 `--checks`는 정상 검사 쌍의 횟수입니다. `--startup-timeout`을 양수로 지정한 경우만 제한된 준비 시간 동안 재시도합니다. Infra workflow는 `--checks 3 --interval 10 --timeout 10 --startup-timeout 180 --retry-interval 5`를 전달합니다. `/livez`와 `/readyz`가 모두 통과한 검사 쌍 3회가 연속으로 필요합니다. 일시적 실패는 연속 횟수와 성공 표본을 초기화합니다.

재시도 대상은 HTTP 502·503·504·520·521·522·523·524·530, 연결 거부·중단·재설정·도달 불가·시간 초과, 일시적 DNS 오류 EAI_AGAIN입니다. 401·403을 포함한 나머지 HTTP 상태, TLS 검증 오류, 영구 DNS 오류, 리다이렉트와 200 응답의 계약 위반은 즉시 실패합니다. 응답 본문에서 Cloudflare 원인을 추정하거나 오류 코드를 추출하지 않습니다.

요청 하나는 POSIX runner의 타이머로 DNS·TLS·헤더·본문 읽기를 합쳐 최대 10초로 제한하며 남은 전체 시간보다 짧게 조정합니다. 실패 후 5초, 정상 검사 쌍 뒤 10초를 기다리되 모두 180초에 포함합니다. 한도에 도달하면 정상 횟수와 관계없이 실패하고 배포 명령은 재실행하지 않습니다. CI의 Linux와 로컬 macOS가 대상이며 POSIX 타이머가 없는 환경에서는 차단합니다.

`--output` JSON과 stdout에는 경로별 시도 번호, HTTP 상태 또는 미수신 시 null, 성공·실패, 재시도 여부, 정적 오류 이유, 경과 시간과 요청 제한을 기록합니다. 최종 종료 이유와 연속 정상 횟수도 구분합니다. 비밀·전체 응답 본문·원본 네트워크 예외는 출력하지 않습니다. 전체 한도는 검사 시작부터 측정하며 CLI 인자 처리와 결과 파일 저장 시간은 제외합니다.

Linux Infra workflow는 검사 명령 전체를 `timeout --signal=KILL 180s`로 제한합니다. Python의 신호 처리가 지연되는 네이티브 호출에도 상한을 적용하기 위한 외부 제한입니다. JSON은 요청 전후 `.next` 파일을 원자적으로 교체해 갱신합니다. 강제 종료 시 마지막 요청이 `requesting`, 최종 이유가 `running`인 기록을 남길 수 있으며 Actions의 비정상 종료와 함께 실패로 해석합니다.
