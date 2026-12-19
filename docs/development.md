# 구조와 개발 규칙

문서 정책은 `db/` 변경에 DB 문서 검토를, `.githooks/` 변경에 개발 규칙 검토를 요구합니다. catch 억제 테스트는 실제 파일의 정규 경로 패턴으로 20줄 제한의 거부 사유까지 확인합니다.

Groovy Gradle을 사용하는 단일 모듈 프로젝트입니다. 기본 패키지는 `com.ject.ziper`입니다.

업무 기능은 `domain/<feature>` 아래에 `controller`, `service`, `repository`, `entity`, `dto` 패키지로 나눕니다. 실제 기능이 생길 때 필요한 패키지만 만듭니다. 공통 관심사는 `global` 아래 `config`, `security`, `persistence`, `error`, `observability`에 둡니다. 현재 구현된 공통 코드는 트랜잭션 범위 PostgreSQL advisory lock(`persistence`의 `AdvisoryLockRepository`), 보안(JWT·OAuth 토큰 검증 및 `RestClientAuthorizationCodeTokenResponseClient` 기반 무상태 인가 코드 교환 경계), 오류 처리, 관측 기능과 로컬 OpenAPI 설정입니다. 휴지통 조회·복구·영구 삭제는 `domain/trash`가 맡고, DB 조회 후 저장소 이미지 URL을 서명해 응답하는 경계는 `TrashQueryFacade`에 둡니다.

상품 카드·보드·링크 쓰기가 함께 쓰는 advisory lock 키는 `board:{userId}` → `product-card:{userId}` → `link:{uuid}` → `link-id:{id}` 순서로만 잡습니다. 카드 등록은 보드 삭제와 같은 `board:`로 활성 보드 검증·연결을 직렬화하고, `ProductLinkService.resolveOrCreateLink`는 상태 갱신과 같은 `link-id:`를 잡은 채 최신 링크 상태를 반환합니다. 링크 잠금을 잡은 뒤에는 `board:`·`product-card:`를 잡지 않아 교착을 피합니다. 재발견 스와이프 액션(`RediscoveryActionService`)도 `board:` → `product-card:` 순서로 잠근 뒤, 구매 완료는 `PurchasedProductService`, 삭제는 `ProductCardDetailService`를 같은 트랜잭션에서 호출해 상세 화면과 동작을 일치시키고 유지만 재발견 주기를 직접 늘립니다. 회원 탈퇴(`UserWithdrawalService`)는 `board:{userId}` → `product-card:{userId}` → `oauth:{provider}:{providerId}` → `email:{email}` 순서로 잡아 상품·보드 쓰기와 같은 계정의 소셜 로그인·가입 진입을 직렬화한 뒤 회원 행을 삭제합니다. 탈퇴 후 24시간 재가입 제한 검사는 `domain/user`의 `RejoinRestrictionService`가 맡고 이메일 인증번호 발급·이메일 가입·소셜 신규 가입 경로가 호출하며, 식별자 해시는 `global/security`의 `WithdrawnIdentityHasher`가 만듭니다([ADR 0025](adr/0025-user-withdrawal-hard-delete.md)). 스토리지 서명처럼 외부 호출이 필요한 응답 조립은 DB 트랜잭션 밖에서 합니다. `ProductCardRegistrationFacade`는 서비스 호출 뒤 서명하고, `PurchasedProductService`는 읽기 전용 트랜잭션으로 목록을 조회한 뒤 서명합니다.

구매 완료 전환은 사용자별 `board:` → `product-card:` 잠금과 카드 행 잠금 아래 활성 보드 연결 수를 먼저 계산한 뒤 모든 연결을 소프트 삭제하고 상태를 `PURCHASED`로 바꿉니다. 구매 완료 목록의 개별·다중 삭제는 선택한 카드가 모두 본인 소유의 활성 `PURCHASED` 상태인지 검증한 뒤 같은 트랜잭션에서 카드 자체를 소프트 삭제합니다. 일반 보드의 고아 처리는 활성 보드의 활성 연결이 없는 구매 예정 카드에 적용하고 구매 완료 카드는 목록 삭제 시에만 휴지통으로 이동합니다. 구매 완료 목록은 `product_cards`를 기준으로 읽기 전용 트랜잭션에서 페이지를 읽고, `PurchasedProductService`에서 트랜잭션 종료 후 외부 이미지 URL을 서명합니다.

이메일 인증의 HTTP 계약·DB 발급 기록·요청 제한·번호 확인과 이메일 회원 가입(`EmailSignupService`)은 `domain/auth`가 맡습니다. 가입 후 토큰·세션 발급은 OAuth 로그인과 같은 `AuthService.startSession`을 사용하고 비밀번호 해시는 `global/security`의 `PasswordEncoder` 빈을, 비밀번호 복잡도와 BCrypt 입력 길이 규칙은 `global/security`의 `PasswordPolicy`를 공통으로 사용합니다. 비밀번호 변경의 현재 비밀번호 오입력 잠금은 `domain/user`의 `UserPasswordService`가 `password_failures`로 판정합니다([ADR 0027](adr/0027-password-failure-lockout.md)). `global/security`의 `EmailCodeHmac`은 별도 키로 번호와 요청자 식별자를 해시하며 비밀이나 번호 원문을 로그에 남기지 않습니다.

이메일 로그인(`EmailLoginService`)은 `TransactionTemplate`으로 실패 기록을 커밋한 뒤 오류를 던지고 `login-failure:` advisory lock으로 같은 이메일·IP의 동시 요청을 직렬화합니다. 요청 IP 판별은 서블릿에 의존하므로 서비스가 아닌 `global/security`의 `ClientIpResolver`가 맡고 컨트롤러가 결과 문자열만 서비스에 전달합니다.

컨트롤러는 HTTP 입출력을 처리하고 서비스는 업무 규칙과 트랜잭션을 담당합니다. JWT의 `sub`에 담긴 회원 ID 형식은 `global/security`의 `JwtUserId`에서 공통으로 검증합니다. 엔티티를 API 응답으로 직접 노출하지 않습니다. 웹과 모바일 클라이언트가 같은 API를 사용할 예정입니다.

## Java 스타일

[NAVER Java 코딩 컨벤션](https://github.com/naver/hackday-conventions-java/blob/master/src/java-rules.adoc)을 기준으로 하드 탭을 사용하며 표시 폭은 4입니다. `.editorconfig`를 적용합니다. Spotless는 Eclipse 4.32와 프로젝트에서 직접 작성한 최소 XML 설정을 사용합니다. 외부 포매터 XML 전체를 복제한 설정이 아닙니다. Checkstyle 경고도 실패로 처리합니다.

```sh
./scripts/check.sh
```

자동 포맷은 변경 범위를 확인한 뒤 실행합니다. 이번 초기화 작업에서는 모든 구현·문서·통합 수정이 끝난 후 조정 담당자만 최종 포맷을 한 번 실행합니다. 다른 작업자는 포매터나 `spotlessApply`를 실행하지 않습니다.

Checkstyle API 계약 테스트는 `testImplementation`으로 검사기를 사용합니다. 이 의존성에서만 `slf4j-simple`을 제외해 테스트 애플리케이션의 Logback과 충돌하지 않도록 합니다. Gradle Checkstyle 작업은 별도 의존성 구성을 사용합니다.

## 자동 검사 범위

`check.sh`는 `scripts/test-harness-policy.py`, `scripts/check-harness-policy.py --repo .`, `scripts/test-pr-policy.py`를 실행한 뒤 Gradle `check`를 실행합니다. 커밋 훅과 푸시 훅도 문서 정책 검사를 포함합니다. 훅은 `./scripts/local-setup.sh` 외에도 Gradle `compileJava`가 의존하는 `installGitHooks` 태스크가 `core.hooksPath`를 `.githooks`로 설정해 설치합니다. 첫 Gradle 빌드나 IDE 가져오기에서 실행되며 `.git`이 없는 Docker 빌드에서는 건너뜁니다. 훅은 우회할 수 있고 로컬 설정이므로 CI와 리뷰를 함께 사용합니다.

Checkstyle의 `MatchXpath` 규칙 `BusinessCatch`는 `com.ject.ziper.domain` 아래 `service`, `controller`와 그 하위 패키지의 실제 `catch` 구문을 금지합니다. 문자열·주석의 단어는 대상이 아니며, 정리용 `try/finally`와 `try-with-resources`는 허용합니다. 전역 오류 처리와 외부 I/O 경계의 예외 처리는 이 규칙의 대상이 아닙니다. 예외가 필요하면 `config/checkstyle/business-catch-suppressions.xml`에 정확한 파일과 한정된 줄 범위만 등록하고 PR에 이유를 기록해 소유자 승인을 받습니다. 기본 허용 목록은 비어 있습니다.

Checkstyle의 `MatchXpath` 규칙 `FullyQualifiedName`은 운영·테스트 코드에서 `import`, `package` 선언 밖의 패키지 한정 이름(`java.util.Locale.ROOT`, `@org.springframework.stereotype.Service` 등)을 금지합니다. 타입과 정적 멤버는 항상 `import` 또는 `import static`으로 가져옵니다. 소문자로 시작하는 이름 뒤에 대문자로 시작하는 이름이 이어지는 점 표기를 위반으로 판단하므로 인스턴스로 정적 상수에 접근하는 코드도 함께 거부됩니다. 문자열·주석은 대상이 아니며 허용 목록에 등록할 수 없습니다.

ArchUnit은 실제 운영 클래스에서 컨트롤러의 저장소 의존, 업무 서비스의 Servlet·Spring Web 의존, 세션 의존·요청 세션 API 호출, 업무 패키지의 사용자 정의 `RuntimeException`을 검사합니다. 예상한 업무 4xx에는 공통 `BusinessException`을 사용합니다. 실제 업무 클래스(`domain/user`)와 함께 별도 정상·위반 fixture 계약 테스트로 규칙의 탐지 동작도 확인합니다. 이 검사는 모든 메모리 상태나 모든 동적 호출의 안전성을 보장하지 않습니다.

## 변경 검증

테스트는 관찰 가능한 동작을 확인합니다. 테스트 메서드 이름은 `주어진상황_행동하면_기대결과`처럼 given·when·then 세 부분을 `_`로만 구분해 한국어로 씁니다. 각 부분 안에서는 `_`를 쓰지 않으며 `JWT`, `BusinessCatch` 같은 고유 식별자는 섞어 쓸 수 있습니다. Checkstyle 규칙 `TestMethodName`이 JUnit 테스트 애너테이션이 붙은 메서드의 형식을 검사하고, 이 메서드에는 일반 메서드의 `MethodName` 규칙을 적용하지 않습니다. PostgreSQL 기능은 실제 PostgreSQL 17.6으로 검증합니다. DB 스키마 변경은 Flyway 마이그레이션으로 기록합니다. Hibernate는 스키마를 검증하며 자동 생성하거나 수정하지 않습니다. OSIV는 꺼져 있습니다.

공개 API의 오류는 Spring `ProblemDetail` 형식을 사용합니다. 4xx와 5xx 응답에 SQL, 스택 트레이스, 비밀 값이나 내부 예외 메시지를 노출하지 않습니다.

## 공통 계약

공개 health 검사기의 POSIX 요청 deadline은 `ETIMEDOUT` 코드가 있는 예외를 사용합니다. Python 3.9의 socket 읽기가 예외 인수를 검사하므로 인수 없는 `TimeoutError`로 시간 제한을 구현하지 않습니다. 본문 읽기 deadline 회귀 검사로 재시도 가능한 공개 오류 분류를 확인합니다.

### 서비스 성능 계측

기존 Sentry Spring Boot Starter가 HTTP 트랜잭션의 소유자입니다. 별도 `Sentry.init`이나 OpenTelemetry agent를 중복 설치하지 않습니다. Spring AOP와 JDBC 계측은 SDK 8.62.0 BOM에 맞춥니다.

주요 Spring Bean 메서드에 `io.sentry.spring.jakarta.tracing.SentrySpan`을 붙여 기존 HTTP 트랜잭션의 하위 구간으로 측정합니다. `operation`은 service·repository·function 같은 고정 구분, `description`은 클래스·메서드 등 고정 이름을 사용합니다. 사용자 ID·요청 인수·토큰을 이름이나 속성에 넣지 않습니다. AOP 프록시를 거치지 않는 같은 객체 내부 호출은 자동 측정되지 않습니다. 요청 밖의 배치 작업만 별도 `@SentryTransaction`의 대상입니다. 비동기 executor 도입 시에는 Sentry context 전파를 함께 검증합니다.

`TracingDataSourceConfiguration`은 Sentry 활성화 시 Hikari 내부 드라이버만 P6Spy로 구성합니다. 풀과 Flyway의 역할·연결 설정을 유지합니다. 고객 입력은 항상 prepared statement로 바인딩하고 SQL 식별자나 주석에 넣지 않습니다. JDBC span과 `QueryBreadcrumbListener`는 `QueryTemplate`으로 같은 형식을 표시합니다. P6Spy의 `getSql()`만 사용하고 값이 치환된 `getSqlWithValues()`는 사용하지 않습니다. SQL 예외를 감싼 메시지에도 바인딩 값이 포함될 수 있어 Sentry 전송 전에 예외 체인의 메시지를 제거합니다.

`TracingIntegrationTest`는 실제 HTTP·PostgreSQL에서 서비스→저장소→쿼리의 관계, 반복 쿼리 시간, 실패 상태, 개인정보 제거, CORS와 probe 제외를 검사합니다. `TracingFixtures`는 테스트 소스에만 있으며 운영 JAR에는 포함되지 않습니다. `scripts/verify-sentry-performance.sh`는 같은 경로를 실제 Sentry에 전송하는 opt-in 명령입니다. [관측 경계 결정](adr/0008-service-and-query-tracing.md)을 따릅니다.

### 오류 계약

[ADR 0001](adr/0001-runtime-contract.md)의 오류 계약을 따릅니다. `BusinessException`은 예상한 업무 4xx 전용입니다. 업무 계층에서 기술 예외를 잡아 무시하거나 이 예외로 감싸지 않습니다. 공개 `detail`은 정적인 한국어 오류 카탈로그에서 선택합니다. `code`와 서버가 생성한 `requestId`를 포함하고 JWT 401·403에도 같은 팩토리를 적용합니다. 예상 4xx는 Sentry에서 제외하고 예상하지 못한 5xx는 요청당 한 번 수집합니다.

JSON 요청 본문은 `global/config`의 `JacksonConfiguration`이 공통으로 엄격하게 읽습니다. 모든 JSON 문자열 값에서 NUL(`\u0000`)을 포함한 C0 제어 문자(U+0000~U+001F)를 거부하되, 메모의 여러 줄 입력과 PostgreSQL `text`가 받아들이는 탭·줄바꿈(LF)·캐리지 리턴은 허용합니다. 정수 필드(`int`·`Integer`·`long`·`Long`)는 실수(`29000.9`, `1e3`)·문자열(`"29000"`)·불리언·빈 문자열·빈 배열 강제 변환을 거부합니다. 거부는 역직렬화 실패로 이어져 기존 전역 처리기가 `INVALID_REQUEST` 400 ProblemDetail로 응답하므로 업무 코드에서 따로 검사하거나 DB 오류를 잡지 않습니다. JSON 객체의 필드 이름과 외부 API 응답의 문자열 의미 검증은 이 규칙의 대상이 아닙니다.

### ADR 작성 기준

되돌리기 어렵거나 변경 범위와 의도를 분명히 남겨야 하는 결정은 구현과 같은 PR에서 `docs/adr/`에 ADR로 기록하고 [문서 지도](context-map.md)의 결정 이력에 연결합니다. 다음 중 하나라도 해당하면 ADR을 작성합니다.

1. DB 스키마의 파괴적 변경(컬럼·테이블 삭제, 타입 변경)이나 되돌리기 어려운 마이그레이션
2. 새 외부 시스템·인프라 도입(메시지 큐, 캐시, 외부 API, 저장소 등)
3. 인증·인가 방식 변경
4. 패키지 구조나 계층 경계 변경
5. 트랜잭션·재시도·멱등성 같은 일관성 모델 변경

해당하지 않는 기능 구현 상세는 ADR이 아니라 PR에 기록합니다. 기준에 해당하는지 애매하면 ADR을 쓰거나 PR에서 사용자에게 확인합니다.

작성 방법입니다.

- 파일 이름은 `docs/adr/NNNN-<주제>.md`이며 `NNNN`은 기존 ADR의 다음 번호입니다.
- 첫 줄은 `# NNNN 제목`, 다음 줄에 `- 상태:`와 `- 날짜:`를 적습니다. 상태는 `제안`, `채택`, `대체됨(NNNN)`, `폐기` 중 하나로 쓰고 아직 검증하지 않은 부분은 상태에 함께 밝힙니다.
- 본문은 `## 배경`, `## 결정`, `## 대안`, `## 영향과 한계` 순서로 씁니다. `대안`에는 검토했지만 채택하지 않은 선택지와 이유를 적습니다.
- 결정이 바뀌면 기존 ADR을 지우거나 고치지 않고 새 ADR을 쓰고, 기존 ADR의 상태를 `대체됨`으로 바꿔 새 ADR에 연결합니다.

기능 구현 상세는 PR에 기록하고 기능별 영구 문서를 중복 생성하지 않습니다. 기능 PR은 사용자 이야기의 E2E 동작 증거를 포함합니다. 구조·인증·데이터·일관성·장애 전환·아티팩트 결정이 달라지면 ADR과 [문서 지도](context-map.md)를 함께 갱신합니다.

외부 Sentry 지표와 opt-in 전송 검증은 [운영 문서](operations.md#애플리케이션-지표)를 따릅니다. 공개 HTTPS 상태 검증 도구 `scripts/verify-public-health.py`는 `/livez`·`/readyz`의 직접 200 응답, 상태 전용 JSON, 캐시 금지와 세션 미생성을 확인합니다. `scripts/test-public-health.py`가 실제 로컬 HTTP fixture에서 정상 응답과 리다이렉트·오류·캐시·정보 노출 응답의 거부를 검사하며 `check.sh`에 포함됩니다. 이 테스트는 운영 TLS와 Sentry의 외부 점검을 대신하지 않습니다.

공개 배포 검증기의 `--expected-release`와 `--expected-origin`은 함께 지정한다. 각각 40자리 소문자 SHA와 home 또는 cloudrun을 받으며 두 probe의 검증된 응답 헤더가 모두 일치해야 한다. 이전 릴리스·누락·불일치는 재시도하지 않는다. `scripts/test-public-health.py`는 실제 HTTP fixture로 헤더·content negotiation·응답 계약을 검사하고 가상 시계로 준비 한도와 연속 성공 초기화를 확인한다.

로컬 OAuth 리뷰 데모 도구 `scripts/oauth-e2e-demo.py`는 기본 `--mode mock`에서 외부 개발자 계정이나 비밀 키 없이 로컬 임시 RSA JWKS 및 Mock IdP(Apple·Naver·Kakao)와 원클릭 테스트 UI(`http://localhost:5173`)를 제공해 실제 `POST /api/v1/auth/oauth/{provider}`, `/oauth/{provider}/code`, `/oauth/signup`, `/reissue`, `/logout` 흐름을 검증할 수 있게 합니다. 신규 소셜 계정은 데모에 표시되는 필수 약관에 체크한 뒤 가입을 완료합니다. `--mode env`는 서버 프로세스의 환경 변수나 `.env`·`.env.oauth-demo`(Git 제외 파일)에만 `client_id`·`client_secret`·`.p8`를 보관해 브라우저에 비밀을 노출하지 않고 실 OAuth E2E 데모를 실행합니다. 실 OAuth 콘솔 연동 시 Kakao·Naver 콘솔에는 `http://localhost:5173` 도메인과 `http://localhost:5173/callback/{kakao|naver}` Redirect URI를 등록하며, `127.0.0.1:5173`으로 접속한 경우 UI 상단 배너로 `http://localhost:5173` 전환을 안내합니다. `scripts/test-oauth-e2e-demo.py`가 키 생성·표준 `.env` 폴백·Mock IdP 왕복·비밀 미노출·프록시 경로 제한을 검사하며 `check.sh`에 포함됩니다.

정적 OpenAPI 문서 내보내기 스크립트 `scripts/export-openapi.sh`는 `OPENAPI_EXPORT_DIR` 환경 변수(기본값 `build/openapi`)를 지정해 `OpenApiSpecExportTest`를 실행한 뒤 `scripts/openapi_docs.py build-html`로 외부 자산 없이 단독 실행되는 `ziper-api-docs.html`을 생성합니다. 이 테스트는 일반 `check.sh` 및 CI `test`에서는 건너뛰며, 명시적으로 실행할 때만 `local` 프로파일·`app.runtime-mode=local`·`app.mail.enabled=true` 조건에서 `openapi.json`, `openapi.yaml`과 Swagger UI 정적 자산 및 `ziper-api-docs.html`을 출력 디렉터리에 생성합니다. `scripts/test-openapi-docs.py`가 엔드포인트 증감 비교, 단일 HTML 번들링 및 스크립트 이스케이프, Discord 멀티파트 전송 계약을 검사하며 `check.sh`에 포함됩니다.
