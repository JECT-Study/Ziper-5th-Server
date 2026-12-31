# 데이터베이스 운영 기준

로컬 DB healthcheck는 `127.0.0.1` TCP로 확인합니다. 새 볼륨의 역할 초기화 중 소켓만 여는 임시 서버는 준비 완료로 처리하지 않고, 초기화 후 최종 서버가 기동되면 앱을 시작합니다.

로컬 Compose와 Testcontainers는 PostgreSQL 17.6을 사용합니다. 운영 후보인 Supabase에서도 PostgreSQL 17 계열을 확인해야 합니다. 동일한 주 버전만으로 확장 기능, 권한, 네트워크나 TLS 동작까지 같아지지는 않습니다.

| 용도 | 로컬 역할 | 권한 |
| --- | --- | --- |
| 초기 프로비저닝 | `ziper_admin` | 로컬 관리자 |
| Flyway | `ziper_migrator` | `ziper` 스키마의 DDL |
| 애플리케이션 | `ziper_app` | 업무 데이터 DML, DDL 없음 |

로컬 데이터베이스와 스키마 이름은 모두 `ziper`입니다. 앱 시작 시 Flyway가 별도 마이그레이션 자격 증명으로 실행됩니다. 런타임 계정에 DDL 권한을 추가해 마이그레이션 실패를 우회하지 않습니다. `flyway_schema_history`는 마이그레이션 전용이며 런타임 계정에는 조회·변경 권한을 주지 않습니다. 새 테이블의 기본 권한에서도 이 경계를 유지합니다. 이미 적용한 `V1`은 checksum 보존을 위해 수정하지 않고 `V2__protect_flyway_history.sql`에서 런타임의 history 권한을 회수합니다. PostgreSQL 이미지의 초기화 스크립트는 새 볼륨에서만 실행되므로 `.env`의 비밀번호를 바꿔도 기존 역할 비밀번호는 바뀌지 않습니다.

`V3`의 `users.password_hash`는 이메일·비밀번호 로그인을 사용하는 회원에게만 값을 저장하며 OAuth 전용 회원은 `NULL`을 허용합니다. `users.nickname`은 최대 10자이며 필수·고유 값입니다. `users.oauth_connect`는 한 OAuth 연결을 여러 회원이 공유하지 못하도록 고유 제약을 두고, OAuth를 사용하지 않는 회원은 `NULL`을 허용합니다. `users.marketing_agreed`는 선택 동의 플래그로, 명시적인 동의가 없으면 `false`입니다. `users.marketing_agreed_at`은 요청한 대로 필수이며 행 생성 시각을 기본값으로 기록합니다. 따라서 동의하지 않은 회원에게도 시각이 저장되고, 이 값만으로 실제 동의 시점을 판단할 수 없습니다. 이 마이그레이션은 로그인·회원가입 API를 구현하지 않습니다.

이미 적용한 `V3`는 checksum 보존을 위해 수정하지 않으며, `V4__allow_nullable_user_email.sql`에서 개인·비비즈 Kakao OAuth 앱처럼 이메일(`account_email`)을 제공하지 않는 소셜 로그인 가입을 수용하기 위해 `ziper.users.email`의 `NOT NULL` 제약을 해제합니다. PostgreSQL 17.6의 `UNIQUE` 제약은 기본 `NULLS DISTINCT`로 동작하므로 이메일이 `NULL`인 OAuth 회원이 여럿 존재해도 충돌하지 않으며, 비어 있지 않은 실제 이메일 간 중복만 차단합니다. 빈 문자열 저장과 식별 수단 누락을 방지하기 위해 `ck_users_email_not_blank`(`email IS NULL OR btrim(email) <> ''`)와 `ck_users_login_identity`(`email IS NOT NULL OR oauth_connect IS NOT NULL`) `CHECK` 제약을 함께 적용합니다. 이메일 가입 경로와 `auth_codes` 흐름은 기존과 동일하게 이메일 값을 전달합니다.

가입 전에는 회원 행을 만들지 않고 이메일 인증번호를 `auth_codes`에 보관합니다. `user_id`는 두지 않습니다. 서버가 생성한 `flow_id`는 첫 발급과 재전송을 한 인증 흐름으로 묶습니다. `failed_attempts`는 각 번호의 잘못된 입력 횟수 기록입니다. 재전송 시 새 행을 추가합니다. 오입력 제한은 `email_verification_failures`가 이메일 단위로 판정합니다. 이 테이블은 이메일별 실패 횟수(1~5), 마지막 실패 시각, 5회 도달 시 30분 잠금 해제 시각을 보관하며 인증 성공 시 행을 지웁니다. 잠금 해제 시각이나 마지막 실패 후 30분이 지난 행은 횟수 0으로 판정합니다([ADR 0012](adr/0012-email-verification-lockout.md)). 검증에는 해당 흐름의 최신 번호만 허용합니다. 이메일 입력 화면에서 새로 시작하면 새 `flow_id`를 발급합니다.

`requested_at`과 이메일·요청자 키 인덱스는 발급 빈도 제한에 사용합니다. 요청자 키는 HTTP 연결의 `remoteAddr`를 별도 HMAC 키로 변환해 저장하며 원본 IP는 저장하지 않습니다. 같은 이메일은 3분 간격, 같은 연결 출처는 시간당 20회로 제한합니다. 이메일당 시간당 발송 한도는 두지 않습니다. 프록시가 여러 사용자를 같은 주소로 전달하면 출처별 한도를 공유할 수 있습니다. 번호 원문은 저장하지 않고 HMAC 해시만 보관합니다. 발급·재전송·확인과 이메일 단위 실패 횟수 집계·잠금을 구현했습니다. 이메일 가입은 흐름의 최신 행에 `consumed_at`을 기록하고 회원(`password_hash` 포함)·기본 보드·세션을 같은 트랜잭션에서 생성합니다([ADR 0016](adr/0016-email-password-signup.md)). 필수 약관 동의는 `V7__record_signup_agreements.sql`의 `terms_agreed_at`과 `privacy_agreed_at`에 기록합니다. V7은 기존 이메일 가입 계정의 생성 시각을 기록하며, 기존 소셜 계정의 동의 기록은 비워 둡니다. 소셜 가입용 `ziper.oauth_signup_tickets`는 가입 토큰 해시, 검증된 소셜 식별자·이메일, 만료 시각을 저장합니다. 가입 트랜잭션에서 사용한 행을 삭제하고, 만료된 행은 티켓 발급과 무관하게 `OAuthSignupTicketCleaner`가 1분 간격으로 100건씩 `FOR UPDATE SKIP LOCKED` 배치 삭제해 여러 인스턴스가 동시에 실행해도 안전하며, 발급 때도 한 번 더 정리합니다. 사용되지 않는 티켓의 소셜 식별자·이메일은 만료 후 정리 작업이 실행되는 시점에 삭제되므로 Cloud Run 최소 인스턴스 0 환경에서의 실행 보장은 JEC-93에서 별도로 결정합니다. `ziper.sessions.previous_token_hash`(V7)는 회전 직전 Refresh Token 해시 하나만 보관해, 같은 쿠키로 겹친 로그아웃이 회전된 세션을 폐기할 수 있게 합니다. 재발급은 이전 해시를 받지 않습니다. [ADR 0018](adr/0018-web-refresh-and-signup-consent.md)을 따릅니다.

`V16__create_email_login_failures.sql`의 `ziper.email_login_failures`는 이메일 로그인 비밀번호 오입력을 `(email, requester_key)` 단위로 보관합니다. `email`은 로케일 비의존 `COLLATE "C"` 기준 소문자·공백 제거 값만 허용하고 `requester_key`는 클라이언트 IP를 `JWT_SECRET_BASE64` 키로 HMAC한 64자 hex이며 원본 IP는 저장하지 않습니다. `failed_attempts`는 1~5, `locked_until`은 5회일 때만 값을 가지며 로그인 성공 시 행을 지웁니다. 잠금이 끝났거나 마지막 실패 후 30분이 지난 행은 `last_failed_at` 인덱스를 사용하는 `EmailLoginFailureCleaner`가 1분마다 `FOR UPDATE SKIP LOCKED` 100건 배치로 삭제합니다([ADR 0026](adr/0026-email-login-lockout.md)).

`V17__create_password_failures.sql`의 `ziper.password_failures`는 회원별 현재 비밀번호 오입력 횟수(1~5), 마지막 실패 시각, 5회 도달 시 30분 잠금 해제 시각을 보관합니다. 회원 삭제 시 함께 지워지고 현재 비밀번호 확인에 성공하면 행을 지웁니다. 잠금 해제 시각이나 마지막 실패 후 30분이 지난 행은 횟수 0으로 판정합니다. 현재는 비밀번호 변경에만 적용합니다([ADR 0027](adr/0027-password-failure-lockout.md)).

`V6__create_product_and_tag_tables.sql`은 상품·보드 매핑·해시태그·파일·재발견 이벤트 스키마를 추가합니다([ADR 0015](adr/0015-product-card-and-rediscovery-schema.md), [백엔드 PRD](prd.md)). `product_boards`에는 `WHERE is_deleted = FALSE` 부분 고유 인덱스를 두어 동일 사용자 내 활성 보드 이름 중복을 막습니다. `product_cards`는 사용자별 동일 `product_url`을 단일 행(`UNIQUE (user_id, product_url)`)으로 관리하고 `product_board_card`로 여러 보드에 다대다 연결합니다. V13 이후 상품 전체 삭제 시 보드 연결 행은 소프트 삭제 상태로 보존하며, 일반 보드 조회는 활성 카드와 활성 연결만 집계합니다.

`V13__soft_delete_product_board_card.sql`은 보드 연결에 `is_deleted`·`deleted_at`을 추가합니다([ADR 0022](adr/0022-soft-delete-board-card-links.md)). 기존 연결은 활성 상태로 유지합니다. 보드 내 상품 제거와 보드 자체 삭제는 연결 행을 소프트 삭제하고, 다른 활성 보드 연결이 없는 카드만 휴지통으로 이동합니다. 보드·홈 조회, 재발견 큐의 보드 저장 빈도·`savedBoardCount` 집계와 고아 판정은 `product_board_card.is_deleted = FALSE`만 사용합니다. 휴지통 복구는 현재 활성 보드 중 선택한 보드의 삭제 연결을 재활성화하거나 새 연결을 만들며, 카드의 다른 활성 연결은 소프트 삭제합니다. 상품 카드 영구 삭제는 DB `ON DELETE CASCADE`로 활성·삭제된 연결을 함께 제거합니다.

`tags`는 기본 계절 태그 4종(`봄`, `여름`, `가을`, `겨울`)을 시드하고 `product_card_tags`로 카드당 0개 이상의 다중 태그를 매핑합니다. 상품 이미지는 외부 OG URL(`image_url`), 업로드·리사이징 파일(`files` 테이블 참조 `image_file_id`), 파싱 실패 시 대체 아이콘(`fallback_icon`: `TOP`, `PANTS`, `SKIRT`, `ACCESSORY`, `BEAUTY`)을 함께 지원합니다. `files.owner_user_id`(`V10`)는 업로더(직접 업로드) 또는 카드 소유자(미러링)이며 탈퇴 시 `NULL`로 남겨 고아 파일 정리(`JEC-10`)가 추적하게 합니다. 외부 이미지 미러링 작업은 `image_mirror_jobs`(`V10`)가 `PENDING` → `PROCESSING` → `READY`/`FAILED`/`CANCELED`로 관리하며, `next_attempt_at`으로 백오프하고 `locked_at`이 만료된 `PROCESSING`은 재선점합니다. 재선점·재시도가 멱등이도록 저장 키는 `thumbnails/mirror/{jobId}.webp`입니다. 재발견 주기는 `product_cards`의 `rediscovery_stage`(0=7일, 1=30일, 2=90일), `last_interacted_at`, `next_rediscovery_at`, `link_status`(`V11`에서 `is_link_valid` 대체)로 관리하며 상세 조회·원본 이동·스와이프 이력은 `user_card_events`에 기록합니다. 최초 주기는 `ProductCard.INITIAL_REDISCOVERY_INTERVAL`이 정하고 애플리케이션이 `next_rediscovery_at`을 항상 직접 저장합니다. `V6`의 컬럼 기본값 14일은 애플리케이션 쓰기에 쓰이지 않아 그대로 둡니다. `V8__add_user_id_to_tags.sql`은 `tags.user_id`로 커스텀 태그 소유자를 두고 기본 태그는 소유자 없이 유지합니다. V6에서 허용하던 기존 커스텀 태그는 제약 적용 전에 `product_card_tags`→`product_cards.user_id`로 소유자를 이관하고, 여러 사용자가 쓰는 태그는 사용자별 태그로 분리·재연결하며, 어떤 카드에도 연결되지 않은 커스텀 태그는 삭제합니다.

`V12__extend_product_cards_for_registration.sql`(`JEC-54`)은 `product_cards`에 `shop`, `shared_url`, `metadata_source`(`CLIENT`/`MANUAL`), `image_status`(`NONE`/`PENDING`/`READY`/`FAILED`)를 추가하고 `price NOT NULL`·`price >= 0`, 이미지 필수 CHECK(`image_url`·`image_file_id`·`fallback_icon` 중 하나 이상)를 강제합니다. 이 마이그레이션은 등록 API가 아직 배포되지 않아 운영 `product_cards`가 비어 있다는 전제로 기존 행의 `price NULL`을 `0`으로, 이미지가 하나도 없는 행의 `fallback_icon`을 `TOP`으로 채웁니다. 기존 행의 `image_status`는 외부 이미지를 미러링한 파일이 있으면 `READY`, 그 밖에는 `NONE`입니다. 이미지 필수 CHECK 때문에 `fk_product_cards_image_file_id`는 V6의 `ON DELETE SET NULL`에서 `ON DELETE RESTRICT`로 다시 정의했습니다. 카드가 참조 중인 파일의 삭제는 거부되므로 파일을 지우기 전에 카드 이미지를 먼저 교체·해제해야 합니다. 카드 등록은 같은 트랜잭션에서 `board:{userId}` → `product-card:{userId}` → `link:{uuid}` → `link-id:{id}` advisory lock을 이 순서로만 잡아 보드 삭제·링크 상태 전파와 직렬화하며([개발 규칙](development.md)), 역순으로 잡지 않습니다. 미러링 작업이 끝나면 카드는 `READY`가 되고, 영구 실패하면 카드가 삭제되지 않았고 `image_url`이 작업 원본과 같을 때만 `FAILED`가 됩니다(원본 `image_url`은 유지).

`V14__include_sold_out_in_rediscovery_queue.sql`(`JEC-80`)은 재발견 큐 부분 인덱스 `idx_product_cards_rediscovery_queue`를 다시 만들어 조건을 `is_deleted = FALSE AND status = 'PLANNED' AND link_status <> 'REMOVED'`로 바꿉니다. 1차 MVP에서는 품절(`SOLD_OUT`) 상품을 재발견에서 제외하지 않기 때문입니다. 재발견 대상 조건은 `RediscoveryQueryRepository`만 알며, 홈 재발견 대기 수(`countCandidates`)와 재발견 큐 조회(`findCandidates`)가 이 부분 조건과 같은 내부 조건을 함께 씁니다. 조건을 바꿀 때 인덱스도 함께 바꿉니다. 인덱스 재생성만 하며 데이터는 바꾸지 않습니다. 번호 `V13`은 휴지통 작업(`JEC-83`, PR #93)이 사용하며 develop에 먼저 병합됐으므로 V13 → V14 순서로 적용됩니다.

`V15__create_user_withdrawal_tables.sql`(`JEC-74`, [ADR 0025](adr/0025-user-withdrawal-hard-delete.md))은 회원 탈퇴를 즉시 영구 삭제로 처리하기 위한 두 테이블을 추가합니다. `withdrawn_identities(identifier_hash, blocked_until)`는 탈퇴한 이메일(소문자)과 `제공자:소셜 ID`의 HMAC-SHA256 해시만 24시간 재가입 제한 기간과 함께 보관하고, 만료 행은 다음 탈퇴 처리 때 정리합니다. `withdrawal_reasons(reason, reason_detail, withdrawn_at)`는 회원 ID 없이 사유 코드(`RARELY_USED`·`HARD_TO_USE`·`INCONVENIENT_SAVING`·`OTHER`)와 `OTHER`일 때만 1~100자 직접 입력을 저장하는 익명 통계입니다. 탈퇴 시 `users` 행 삭제는 기존 `ON DELETE CASCADE`로 세션·보드·상품 카드·태그·이벤트·미러링 작업·링크 보고를 함께 지우고 `files.owner_user_id`는 `NULL`로 남기며, `users.oauth_connect`가 가리키던 `oauth_users` 행은 같은 트랜잭션에서 별도로 삭제합니다. 새 테이블은 V1 기본 권한에 따라 런타임 역할이 DML만 할 수 있습니다.

## 로컬 시드 실행

```sh
./scripts/local-seed.sh
```

이 스크립트는 인수를 받지 않고 고정된 로컬 Compose DB에만 접속합니다. `db/seed/local.sql`은 실제 도메인이 생기기 전까지 비어 있습니다. 도메인 구현 후에는 수동 실행을 위한 멱등 upsert만 추가합니다. 운영 데이터나 개인정보를 복제하지 않습니다. 시드를 부팅, Docker 이미지 빌드, Flyway에 연결하지 않습니다.

## 쿼리 시간 계측

쿼리 시간 계측은 Sentry 활성화 시 런타임 Hikari 내부의 P6Spy driver·URL prefix로 수행합니다. 환경 변수의 PostgreSQL URL·자격과 `spring.datasource.hikari`의 풀 설정을 유지합니다. Flyway는 기존 migrator 연결을 사용하며 Sentry 비활성 시에는 Boot 기본 DataSource 구성을 사용합니다. 실제 역할 분리와 풀 설정은 `TracingIntegrationTest`로 확인합니다.

`spy.properties`는 SQL 파일 로그를 비활성화합니다. Sentry의 JDBC span은 바인딩 자리를 `?`로 표시하고 시간·상태·부모 span과 fingerprint를 보존합니다. 반복 횟수와 누적 시간이 큰 쿼리의 JOIN·WHERE·ORDER BY 열을 확인하고, 대표 데이터가 있는 검증 DB에서 실행 계획과 기존 인덱스를 대조합니다. Sentry는 PostgreSQL 실행 계획을 수집하지 않습니다. 로컬 Compose는 `SENTRY_PROFILE_SESSION_SAMPLE_RATE`도 앱에 전달하며 기본 0.0에서는 profiler를 시작하지 않습니다.

## Supabase 연결 준비

Supabase 프로젝트는 아직 없으며 `db/supabase/bootstrap.sql`도 실행하지 않았습니다. 파일은 DBA가 새 프로젝트 권한을 검토한 뒤 실행할 템플릿입니다. 실제 비밀번호는 파일에 넣지 말고 안전하게 `psql` 변수 `runtime_password`, `migration_password`로 전달합니다. 재실행 전에 기존 역할과 스키마를 확인합니다. 관리형 DB의 비슈퍼유저는 `CREATEROLE`만으로 새 migrator 역할에 `SET ROLE`할 수 있다고 가정하지 않습니다. 템플릿은 트랜잭션 안에서 migrator에 대한 임시 `SET` 멤버십을 부여하고 DBA가 전용 스키마를 생성한 뒤 `SET LOCAL ROLE`로 ACL을 설정합니다. 이후 현재 관리자가 부여한 임시 멤버십만 회수하고 커밋합니다. migrator에 DB 전체 스키마 생성 권한을 주지 않습니다. Supabase 관리 역할을 수정하지 않습니다.

1. 프로젝트의 PostgreSQL 버전과 서버 CA 인증서를 확인합니다.
2. DBA가 템플릿으로 `ziper_app`, `ziper_migrator`와 전용 `ziper` 스키마를 만듭니다.
3. 대시보드에서 Direct 또는 Session pooler 연결 문자열을 복사합니다.
4. 런타임과 마이그레이션 연결 정보를 각각 환경 변수에 설정합니다.

Direct 연결은 IPv6 도달 가능 여부를 확인합니다. IPv4 환경에서는 Session pooler의 5432 포트를 검토합니다. 사용자 이름은 대시보드 형식을 따르며 사용자 정의 역할은 보통 `ziper_app.<projectref>`, 마이그레이션 역할은 `ziper_migrator.<projectref>` 형태입니다. Transaction pooler 6543은 기본값으로 사용하지 않습니다.

`DB_JDBC_URL`, `DB_USERNAME`, `DB_PASSWORD`는 런타임용입니다. `MIGRATION_JDBC_URL`, `MIGRATION_USERNAME`, `MIGRATION_PASSWORD`는 Flyway용으로 별도 설정합니다. 운영 JDBC URL에는 `sslmode=verify-full`과 `sslrootcert`로 서버 CA 경로를 지정해 인증서와 호스트를 검증합니다. 비밀번호나 CA 경로가 포함된 실제 연결 정보를 커밋하지 않습니다.

`ziper`는 Supabase Data API에 공개할 스키마가 아닙니다. 서버의 JWT는 JDBC를 통해 PostgreSQL RLS 신원으로 자동 전달되지 않습니다. 사용자별 접근 제어는 서버 업무 로직에서 설계하고 별도로 검증해야 합니다.
