# 초기화 검증 기록

아래는 기존 초기화 단계의 2026-11-01 검증 기록입니다. 후속 변경의 재실행 결과나 현재 전체 코드의 검증 증거가 아닙니다. 당시 로컬 환경에서 Java 21과 실제 PostgreSQL 17.6을 사용했습니다.

| 검사 | 확인 내용 |
| --- | --- |
| JUnit 15개 | JWT 서명·필수 claim·만료·CORS·세션 미생성, 안전한 오류 응답, Sentry 중복 방지·개인정보 필터 |
| PostgreSQL | 두 번의 앱 시작과 Flyway 재실행, 런타임 CRUD 허용과 DDL 거부 |
| 실제 HTTP | 상태만 반환하는 probe, DB 장애 중 readiness 503·liveness 200, 복구 후 readiness 200 |
| Docker Compose smoke | 격리된 프로젝트에서 이미지 빌드·기동·DB 중단·복구·정리 |
| 소스 업로드 | `bootJar`의 업로드 옵션으로 일치하는 JVM 소스 번들 업로드 |
| CodeRabbit 설정 | 공식 JSON schema에 대한 구성 검증 |

Sentry에는 실제 앱의 HTTP 요청으로 `IllegalStateException: Ziper Sentry setup verification 2026-11-01`을 발생시켰습니다. [확인된 이슈](https://ject-5th-team6.sentry.io/issues/JECT-5TH-TEAM6-API-SERVER-1)에 요청당 한 건씩 총 두 건이 기록됐고, 소스 업로드 후 재검증 이벤트에서 예외가 발생한 파일·메서드·12번 줄과 주변 소스가 표시되는 것을 확인했습니다. 검증용 컨트롤러는 제거했으며 최종 배포물에 포함하지 않습니다.

실제 Supabase 프로젝트 연결은 프로젝트 생성 후 확인해야 합니다. CodeRabbit 저장소 연결은 조직 소유자와 사용자가 추후 진행합니다. 배포와 Worker 구현은 포함하지 않았습니다.

최종 포맷은 모든 코드·문서·통합 수정이 끝난 뒤 코디네이터가 한 번만 실행하고, 이후 검사와 GitHub CI로 확인합니다. 브랜치 보호는 PR의 CI 검사 이름이 등록된 뒤 적용합니다.

## 2026-11-01 후속 통합 검증 — 최종 포맷 전

조정 담당자가 통합된 코드에서 다음 검사를 실행했습니다. 위의 초기화 15개 테스트 기록과는 별도 실행입니다.

| 검사 | 실제 결과와 범위 |
| --- | --- |
| `./gradlew test checkstyleMain checkstyleTest bootJar` | JUnit 21개, 실패·오류·건너뜀 0; Java 검사와 JAR 생성 성공 |
| PostgreSQL 17.6 | 런타임 history 조회·DML 거부, 업무 CRUD 허용·DDL 거부; 비슈퍼유저 CREATEROLE 관리자의 실제 bootstrap 템플릿 실행과 임시 SET 권한 회수 검증 |
| 공개 오류·보안·로컬 OpenAPI | 정적 한국어 오류·생성 요청 ID·JWT 401/403 공통 형식, 입력 검증 민감 정보 비노출, 로컬 UI·정적 자원·JSON·YAML 및 빈 업무 명세 검증 |
| Sentry 전송 테스트 | 실제 Boot 컨텍스트의 MockMvc 요청에서 예상하지 못한 5xx가 Sentry 테스트 전송기에 한 번 기록되고 응답 요청 ID와 이벤트 태그 일치; 외부 Sentry 수신 확인을 뜻하지 않음 |
| `python3 scripts/test-pr-policy.py` | 7개 테스트 그룹 성공 |
| `python3 scripts/test-release-artifact.py` | 1개 그룹의 정상·변조·현재 ID 누락·중복·다른 ID만 존재하는 사례 및 과거 번들 공존 허용 사례 성공 |
| `actionlint`, `git diff --check` | 성공 |
| 실제 Boot 출력 | 로그의 `requestId=` 상관관계 형식 확인 |
| `ZIPER_PREBUILT_ARTIFACT=true scripts/smoke-test.sh` | 현재 JAR 그대로 release 이미지 구성, 이미지 JAR SHA256·현재 소스 번들 ID 일치; 실제 HTTP liveness·readiness 200, DB 중단 시 readiness 503·liveness 200, 복구 후 readiness 200, 컨테이너·볼륨 정리 성공 |

실제 호스팅된 Supabase 연결, Worker·GCP 배포·IAM 적용은 검사하지 않았습니다. 최종 전체 포맷과 이후 검사 결과는 아직 실행 완료로 기록하지 않으며 PR의 최종 검증 증거로 남깁니다.

## 2026-11-01 하네스 강화 검증

후속 하네스 구현을 통합한 뒤 조정 담당자가 `./gradlew spotlessApply`를 한 번 실행하고 아래 검사를 수행했습니다. 이전 초기화 단계의 실행과 별도 기록입니다.

| 검사 | 실제 결과와 범위 |
| --- | --- |
| `./scripts/check.sh bootJar` | 문서 정책 1개 그룹(정상·위반 11개 사례), PR 정책 9개 그룹, JUnit 33개 성공; 실패·오류·건너뜀 0; Spotless·Checkstyle·JAR 생성 성공 |
| AST·ArchUnit 계약 | 업무 catch 거부, 주석·문자열·자원 정리 허용, 정확한 파일·줄 억제, 인라인 억제 거부; 저장소·웹·세션·업무 예외의 정상·위반 fixture 확인 |
| `python3 scripts/test-release-artifact.py` | 정상·변조·누락·중복·과거 번들 공존 사례 성공 |
| `actionlint`, `git diff --check` | 성공 |
| GitHub API 조회 | `@hj-k66` Write 권한, `develop`·`main` 코드 소유자 필수 승인·승인 1명·오래된 승인 무효화·관리자 적용 확인 |

기본 브랜치에는 CODEOWNERS가 아직 없으므로 소유자 지정은 첫 병합 이후 적용됩니다. 새 `harness` CI의 성공과 필수 검사 등록은 별도 확인 대상입니다. 이번 실행에서는 release 컨테이너 smoke나 외부 Sentry 수신, 호스팅 Supabase·클라우드 배포를 재검증하지 않았습니다.

## 2026-11-01 CodeRabbit 연결 확인

GitHub API로 커밋 `80678a5`의 check run과 PR #1 댓글을 조회했습니다. `coderabbitai` 앱의 `CodeRabbit` check run이 `skipped`로 완료됐고 `coderabbitai[bot]`이 "Draft PR not reviewed" 댓글을 남겼습니다. 앱 연결은 확인했지만 초안 PR이라 실제 리뷰 결과는 아직 확인하지 않았습니다.

## 2026-11-02 Sentry 애플리케이션 지표 연결

- `./scripts/check.sh bootJar` 성공. JUnit 44개 중 43개 성공, 외부 전송 opt-in 테스트 1개 건너뜀. 문서 정책, 검사기 자체 테스트, Spotless, Checkstyle과 아키텍처 검사도 통과했습니다.
- 실제 임시 HTTP 서버와 PostgreSQL 17.6에서 200·401·409·500 요청을 기록했습니다. 트레이스 샘플링 0에서도 요청별 count·duration·5xx 비율 표본을 수집하고, 5xx 오류 이벤트는 한 건만 기록했습니다. 상태 점검·Actuator·Swagger는 메트릭에서 제외했습니다. 메트릭 속성 필터·비활성화·설정 검증과 GC 카운터의 구간 증가량·초 단위 변환도 검사했습니다.
- `SENTRY_LIVE_VERIFICATION=true`로 테스트 전용 HTTP fixture와 실제 PostgreSQL에서 외부 SDK 전송을 초기 구현과 후속 5xx 비율 추가 후 각각 실행했습니다. [검증 오류](https://ject-5th-team6.sentry.io/issues/7824899803/) 한 건을 실제 Sentry에서 확인했습니다. 구독 사용량 화면은 이전 오류 2건·스팬 2개에서 오류 3건·스팬 6개로 바뀌었으며 메트릭 수신도 표시됐습니다. 테스트 전용 경로는 운영 소스에 없습니다.
- [Ziper Server 대시보드](https://ject-5th-team6.sentry.io/dashboard/10650059/)에 12개 패널을 저장했습니다. HTTP 지연과 JVM 힙·DB 풀 패널의 실제 수신 데이터를 확인했습니다. 후속 실행에서 요청 4개의 5xx 비율이 0.25로 표시되고 GC 증가량 패널에도 실행 식별자가 나타나는 것을 확인했습니다. 패널 생성만으로 수신 검증을 대신하지 않습니다. 재현용 정의는 `config/monitoring/sentry-dashboard.json`입니다.
- 실제 조직 구독은 Developer였습니다. 로그인 계정의 다른 조직에 Sponsored Team 혜택이 적용된 상태이며, `ject-5th-team6`의 Discord 설치는 플랜 제한으로 잠겨 있습니다. Discord 수신, 운영 알림 규칙 활성화, 공개 Uptime 점검과 Cloud Run 지표 전송은 완료하지 않았습니다. 교육 혜택의 복수 조직 적용·이전 정책은 공식 지원 AI의 자동 응답을 받았으나 사람 상담원의 확인을 추가 요청한 상태입니다.

최종 JAR의 `ZIPER_PREBUILT_ARTIFACT=true scripts/smoke-test.sh`도 성공했습니다. 이미지 내부 JAR 해시·Sentry debug ID 검증, DB 중단 중 readiness 실패·liveness 성공, 복구 후 readiness 성공과 컨테이너·볼륨 정리를 확인했습니다.

## 2026-11-03 Education 조직 이전과 실제 수신 검증

- `ject-5th-team6-api-server`를 기존 Sponsored Team 조직 `joonamin-project`로 이전하고 `ziper-server`로 변경했습니다. 프로젝트 ID `4512351718408192`와 수집 키는 유지됐으며 새 조직의 DSN 호스트를 무시된 로컬 `.env`에 반영했습니다. 삭제·재생성은 하지 않았습니다. 로컬 설정의 Sentry와 애플리케이션 지표는 활성화했고 `origin=local`로 지정했습니다.
- 이전 조직의 프로젝트 목록은 비어 있고 [이전 검증 이슈](https://joonamin-project.sentry.io/issues/7824899803/)는 새 조직의 `ziper-server`에서 기존 이벤트 3건을 유지한 것을 API로 확인했습니다.
- 실제 API 조회에서 `client`·`server`는 `fakedev` 팀, `ziper-server`는 `ziper` 팀에만 연결된 것을 확인했습니다. 조직 `openMembership=false`, 기본 역할 `member`도 확인했습니다. 추가 초대는 없으며 실제 Member 로그인에 의한 접근 거부 검증은 명단 전달 후 수행합니다.
- `./scripts/check.sh` 성공. JUnit 44개 중 43개 성공, 외부 전송 테스트 1개 건너뜀. 이후 외부 전송 테스트를 별도로 실행해 1개 성공, 실패·오류·건너뜀 0을 확인했습니다. 실제 PostgreSQL 17.6과 임시 HTTP 서버를 사용했습니다.
- 외부 검증 실행 `7e1288a4-13f7-4079-9bfa-3d49ebf38a4d`, 릴리스 `ziper-migration-20261103`, 환경 `local-monitoring`에 대해 [새 조직의 검증 오류](https://joonamin-project.sentry.io/issues/7825019863/)가 한 건 수신됐습니다. 해당 릴리스의 실제 `http.server` 스팬 4건도 조회했습니다.
- 같은 릴리스로 범위를 제한한 Sentry Application Metrics 조회에서 요청 수 4, 5xx 비율 0.25와 지연 분포 표본 4개를 확인했습니다. 힙 사용량·최대량·비율, CPU, 스레드, GC 횟수·시간, DB 활성·유휴·최대·대기·타임아웃 12종도 수신됐습니다. GC와 타임아웃의 이번 증가량은 0이었습니다. 표본이 적으므로 지연의 성능 판정에는 사용하지 않았습니다.
- [새 대시보드](https://joonamin-project.sentry.io/dashboard/10650540/)의 12개 패널과 실제 자원 지표를 확인했습니다. 이전 조직의 대시보드를 삭제하지 않았습니다.
- 새 조직의 `org:ci` 토큰으로 `SENTRY_UPLOAD=true` 소스 번들 업로드가 성공했습니다. 마지막 대조에서 현재 JAR의 소스 번들 `0df50053-7825-4c68-9609-42fb0bc9a28e`도 추가 업로드하고 대상 프로젝트 목록에서 같은 debug ID를 확인했습니다. 테스트 전용 예외 발생 파일은 배포 소스 번들 대상이 아니므로 이번 외부 테스트의 해당 프레임에는 소스 문맥이 없습니다. 업로드 성공을 그 프레임의 소스 표시 확인으로 간주하지 않습니다.
- GitHub 환경 `sentry-source-upload`, 환경 secret 메타데이터와 `main`·`develop` 배포 브랜치 정책을 확인했습니다. 로컬 `build.gradle`은 새 조직·프로젝트를 가리킵니다. 원격 워크플로 실행과 배포는 하지 않았으며 병합 후 별도 확인이 필요합니다.
- Discord 설치 목록에는 다른 서버 `1561280572100313188`만 연결돼 있습니다. 사용자는 대상 서버 `1537397802366144524`의 관리 권한이 없다고 확인했습니다. 따라서 지정 채널의 테스트 알림·실제 오류 알림 수신, 운영 알림 규칙과 공개 Uptime 검증은 완료하지 않았습니다. 서버 관리자가 설치 권한을 제공한 뒤 [운영 절차](operations.md#discord와-운영-알림)에 따라 이어서 확인합니다.

마지막 전체 검사에서 `build/resources/main/db/migration/`에 원본과 내용이 같은 ` 2.sql` 복사본 두 개가 남아 Flyway 중복 버전 오류가 났습니다. 소스에는 중복이 없었습니다. 생성 폴더의 복사본만 제거한 뒤 `./scripts/check.sh`를 재실행해 위의 43개 성공 결과를 확인했습니다. 현재 JAR에는 정상 마이그레이션 두 개만 있고 테스트 fixture 클래스는 없습니다.

현재 JAR로 `ZIPER_PREBUILT_ARTIFACT=true scripts/smoke-test.sh`를 다시 실행해 성공했습니다. 재컴파일 없이 이미지 내부 JAR 해시와 소스 번들 ID를 대조하고, 실제 HTTP 준비·생존 상태, DB 중단 중 readiness 실패·liveness 성공, DB 복구와 컨테이너·볼륨 정리를 확인했습니다.

## 2026-11-05 운영 연동 준비 검증

- 최신 원격 `develop`의 `23cd451`을 기준으로 별도 작업 디렉터리를 만들었습니다. 기존 작업공간의 미커밋 변경은 보존했습니다. 원격 `main`은 초기 README만 있는 상태로 확인했으며 브랜치 보호는 변경하지 않았습니다.
- `./scripts/check.sh bootJar` 성공. JUnit 44개 중 43개 성공, 외부 전송 opt-in 1개 건너뜀. 공개 상태 검사기 테스트 3개도 통과했고, 실제 HTTP fixture의 리다이렉트·오류·캐시·정보 노출 응답과 CLI의 자격 증명 반사 출력 거부를 확인했습니다.
- `ZIPER_PREBUILT_ARTIFACT=true scripts/smoke-test.sh` 성공. Java 21로 빌드한 JAR를 Java 25 런타임 이미지에 그대로 넣고 해시·소스 번들 ID, DB 중단 중 readiness 503·liveness 200, DB 복구와 정리를 확인했습니다. 운영 Compose 구문 검사와 `bash -n deployment/home/deploy.sh`도 성공했습니다.
- 실제 Supabase `Zip-er` 프로젝트는 PostgreSQL 17.11, Singapore 리전입니다. 기존 집어 역할과 스키마가 없는 것을 확인한 뒤 bootstrap을 한 번 실행했습니다. `ziper_app`·`ziper_migrator`의 로그인 허용과 역할 생성·DB 생성·RLS 우회 권한 비활성, `ziper` 스키마의 migrator 소유를 읽어 확인했습니다.
- 실제 Session pooler 5432에 런타임 역할로 접속했습니다. 공식 루트 CA와 `sslmode=verify-full`로 TLS 검증이 성공했고 스키마 USAGE 허용·스키마 CREATE 거부·DB CREATE 거부를 확인했습니다. 비밀 값은 저장소 밖에만 보관했습니다.
- 전용 `ziper-production` Cloudflare Tunnel과 `api-ziper.joonamin.dev` → `http://app:8080` 경로를 만들었습니다. Docker Desktop의 비대화형 credential store 오류는 프로젝트 전용 Docker 클라이언트 설정으로 해결했습니다. 기존 tocktock 컨테이너와 Tunnel 설정은 변경하지 않았습니다.

이 시점에는 공개 앱의 UP 응답과 Sentry Uptime 수신을 아직 완료로 기록하지 않습니다. 실제 운영 기동과 외부 점검 결과는 후속 실행 기록으로 남깁니다.

## 2026-11-07 서비스·쿼리 추적과 JVM 프로파일 수신

원격 `main`의 `bba59ca`에서 분리한 작업 디렉터리로 검증했습니다. 기존 작업공간의 변경과 운영 컨테이너는 수정하지 않았습니다. 업무 API가 없는 현재 소스에서 테스트 전용 HTTP·서비스·저장소와 실제 PostgreSQL 17.6을 사용한 결과입니다.

| 검사 | 실제 결과와 범위 |
| --- | --- |
| `./scripts/check.sh` | JUnit 48개 중 46개 성공, 외부 전송 opt-in 2개 건너뜀. 문서 정책·검사기 자체 테스트·Spotless·Checkstyle·ArchUnit 통과 |
| 트레이스 통합 검사 | 실제 HTTP에서 부모 서비스→저장소→쿼리, 같은 prepared SQL의 동일 fingerprint, 실패 SQL의 오류 상태, 민감값 제거, Hikari 설정·Flyway 역할 분리, 허용·차단 CORS와 probe 제외 확인 |
| `./gradlew bootJar`와 release 검사 | 빌드·아티팩트 검사 성공. JDBC·profiler 모듈 포함, 테스트 fixture 클래스 미포함 확인 |
| `ZIPER_PREBUILT_ARTIFACT=true ./scripts/smoke-test.sh` | 검증한 JAR 그대로 이미지 구성, 해시·bundle ID 대조, 실제 HTTP, DB 중단 시 readiness 503·liveness 200, 복구와 정리 성공 |
| `./scripts/verify-sentry-performance.sh` | 별도 외부 전송 테스트 1개 성공. native profiler 실행을 검사하고 실제 Sentry의 trace·continuous profile을 API로 재조회 |
| 소스 업로드 워크플로 | `actionlint`·셸 구문 검사 통과. 실제 GitHub API로 같은 SHA·브랜치의 성공한 push CI 선택과 환경 secret 이름 존재 확인. 보호된 main/develop 업로드 실행은 미수행 |

최종 외부 실행은 2026-11-07 16:37 KST, 환경 `local-performance`, 릴리스 `ziper-performance-20261107-b8ae239a`, `verificationRun=b8ae239a-7696-4962-99a5-f543225ac983`입니다. [실제 trace](https://joonamin-project.sentry.io/explore/traces/trace/bd7c98c68d80486eb240d418c907aa7b)에서 HTTP 약 148ms, 서비스 약 114ms, SQL 약 52ms·51ms, 함수 구간 약 5ms의 7개 span과 오류 0개를 확인했습니다. 쿼리는 인위적인 50ms 지연을 넣은 fixture이므로 실제 업무 병목이나 개선 효과를 뜻하지 않습니다.

[실제 continuous profile](https://joonamin-project.sentry.io/explore/profiling/profile/ziper-server/flamegraph/?profilerId=46cb9399f0124c0fa5c9e530169d4180&start=2026-11-07T07%3A36%3A00Z&end=2026-11-07T07%3A41%3A00Z)의 chunk `a3393e25c4b94bcabd353b9b6d0f6aa8`에서 31개 스레드의 표본 관측 466개와 애플리케이션 `process`·`lookup`의 파일·줄을 확인했습니다. 이 수는 요청 수가 아니며 프로파일은 함수별 정확한 실행 시간 대신 샘플링된 호출 스택을 제공합니다. 테스트 소스는 운영 소스 번들에 포함되지 않으므로 주변 소스 표시까지 검증했다고 간주하지 않습니다.

첫 전체 검사에서는 로컬 HTTP 응답 파싱·연결 오류로 4개 테스트가 실패했습니다. 코드 변경 없이 관련 두 테스트 클래스를 함께 실행한 검사와 전체 재실행은 통과했습니다. 최초 오류의 원인은 확정하지 않았습니다. 별도 `--no-daemon` 빌드는 다른 세션이 보유한 Gradle journal lock 때문에 중단되어, 공유 프로세스를 종료하지 않고 기존 daemon 및 CI와 같은 prebuilt smoke 경로로 검증했습니다.

운영 배포와 새 CI 아티팩트의 보호된 소스 업로드는 실행하지 않았습니다. SQL 원문은 전송하지 않으며 fingerprint별 호출 횟수·시간과 부모 서비스로 분석합니다. 프로파일링 기본값은 0.0으로 유지하고 검증 프로세스에서만 1.0으로 선택했습니다.

## 2026-11-14 JEC-43 이메일 인증번호 발송·확인

`upstream/develop`의 `4277b7f`에서 새 `feat/JEC-43-email-code-flow` 브랜치를 만들었습니다. TDD 첫 실행은 Mail 의존성이 없어 테스트 컴파일에 실패했습니다. 구현 후 PostgreSQL 17.6 Testcontainers와 Mock `JavaMailSender`를 사용한 이메일 인증 통합 테스트 8개가 통과했습니다. 발급 해시·3분 만료, 재전송 간격, 재전송 후 실패 횟수 누적과 5회 차단, DB 기준 실패 횟수·남은 시간 조회, 최신 번호 확인, 이메일·출처별 시간당 제한, SMTP 실패 후 DB 기록 유지를 검사했습니다. 별도 MockMvc 테스트에서 로컬 OpenAPI에 네 경로가 공개 인증으로 표시되는 것도 확인했습니다.

Windows에서 `gradlew.bat check --console=plain`의 Spotless·Checkstyle·ArchUnit·전체 Java 테스트가 통과했습니다. 문서 정책 검사와 PR 정책 테스트 10개, Compose 설정 검사, `git diff --check`, 로컬 설정 셸 구문 검사가 통과했습니다. Windows에서 POSIX 기능이 없어 실패하는 검사기 자체 테스트 1개와 공개 상태 검사기 테스트 19개는 WSL Ubuntu에서 각각 통과했습니다. WSL에는 Java가 없어 `scripts/check.sh`를 한 번에 실행하지는 못했고, 그 구성 검사를 두 환경에서 나누어 실행했습니다.

2026-11-14 로컬 Compose에서 연결된 본인 메일함으로 발급 API를 한 번 호출해 `201`과 새 Gmail 수신 메일을 확인했습니다. 해당 `flowId`의 로컬 PostgreSQL 행은 1개이며 만료 간격은 180초, 번호는 64자리 해시로 저장됐습니다. 최신 소스로 앱 이미지를 다시 빌드한 뒤 상태 조회 API의 `200`, 실패 0회, 남은 시도 5회도 확인했습니다. 첫 상태 조회의 `401`은 재빌드 전 실행 이미지에서 발생했습니다. 메일 연결 도구가 본문의 인증번호를 가려 실제 수신 번호 입력과 `verified_at` 갱신까지는 검증하지 못했습니다. 앞서 노출된 앱 비밀번호를 유효한 배포 자격으로 간주하지 않으며 운영 비밀 공급과 배포도 미검증입니다. 회원 가입과 인증 행 소비는 이번 범위에 없습니다.

## 2026-11-16 Mailgun SMTP 이메일 인증 발송·수신

- `joonamin.dev` 도메인의 Mailgun DNS(SPF·DKIM·MX) 검증과 `noreply@joonamin.dev` SMTP 발신 계정 구성을 마쳤습니다.
- 로컬 Docker Compose(`ziper-local-app-1` + PostgreSQL 17.6, 커밋 `b97778e` 기준)에 `EMAIL_MAIL_ENABLED=true`, `EMAIL_FROM=noreply@joonamin.dev`, `MAIL_HOST=smtp.mailgun.org`, `MAIL_PORT=587`, `MAIL_USERNAME=noreply@joonamin.dev`를 적용해 기동(`Started ZiperApplication in 3.287 seconds`, `V5__create_email_verification_failures` 마이그레이션 포함)과 `/livez` `200`, `/readyz` `200`을 확인했습니다.
- `POST /api/v1/auth/email/verifications` 호출로 `201 Created`(`flowId=22e1e65f-a6a6-47b5-b242-6b20a2252812`) 응답과 `noreply@joonamin.dev` 발신 메일이 Mailgun 및 Cloudflare Email Routing을 거쳐 Gmail 수신함까지 도착함을 확인했습니다. 검증 후 테스트용 `ziper-local-app-1` 컨테이너는 중지·정리했습니다.
- GCP Secret Manager(`ziper-production` 프로젝트 `ziper-runtime-properties`)에 Mailgun SMTP 키를 포함한 버전 `3` 및 OAuth 키를 통합한 버전 `4`를 등록했습니다(비밀 값 미출력 확인). 운영 적용은 `Ziper-5th-Infra` `config/production.json`의 `secretVersions` 갱신 및 `main` 쌍 배포 이후 별도로 검증해야 하며, 운영 배포 전 대화에 노출됐던 초기 `MAIL_PASSWORD`의 회전이 필요합니다.

## 2026-11-28 JECT-79 구매 완료 전환·목록 (독립 PR)

- `develop` 기준으로 PostgreSQL 17.6 Testcontainers의 구매 완료 통합 테스트 4개와 OpenAPI 테스트 1개가 통과했습니다. 다중 보드 연결 보존, 일반 보드 목록 제외, 구매 완료 목록 단일 노출, 원본 상품 URL·쇼핑몰·이름·가격·이미지·대표 태그, 저장소 서명 이미지 우선, 최초 등록 최신순과 4종 정렬의 커서 페이지네이션, 타인·삭제 카드 거부를 확인했습니다.
- Windows `gradlew.bat check`는 443개 중 3개 실패·3개 건너뜀으로 종료했습니다. 실패는 구매 완료 범위 밖의 `AuthIntegrationTest` 만료 토큰 시간 경계 1개와 `ImageMirrorIntegrationTest` 2개입니다. `spotlessCheck`, `checkstyleMain`, `checkstyleTest`는 통과했습니다. Windows의 `test-harness-policy.py`는 심볼릭 링크 생성 권한 부족으로 실패했고, `check-harness-policy.py --repo .`와 `test-pr-policy.py` 10개 테스트는 통과했습니다.

## 2026-11-29 JECT-79 구매 완료 연결 해제·목록 삭제

- PostgreSQL 17.6 Testcontainers의 `PurchasedProductIntegrationTest` 8개가 통과했습니다. 다중 보드 연결 소프트 삭제, 구매 완료 목록 단일 노출, 개별·다중 휴지통 이동, 잘못된 혼합 선택의 전체 거절, 구매 완료 뒤 기존 보드 삭제 시 카드 보존을 확인했습니다.
- Windows `gradlew.bat check`와 WSL `bash scripts/check.sh`가 통과했습니다. 첫 Windows 실행에서 새 테스트 메서드 이름 2개의 Checkstyle 오류가 나와 이름을 수정한 뒤 전체 검사를 재실행했습니다. WSL 검사는 문서 정책·검사기 자체 테스트·Java 스타일·테스트를 포함합니다.
- JECT-83 브랜치의 V13 마이그레이션과 이 PR의 V13 파일이 같은 Git blob(`dc2f76ae`)임을 확인했습니다. 두 PR의 실제 병합 및 배포는 검증하지 않았습니다.
## 2026-11-28 JECT-83 휴지통 상품 목록 조회

- `feat/JECT-83-trash`에서 PostgreSQL 17.6 Testcontainers 통합 테스트 5개가 통과했습니다. 인증 필요, 빈 목록, 본인·미만료 카드 필터, 삭제 시각과 ID 정렬, 30일 D-Day 계산, 이미지 URL 우선순위와 DB 트랜잭션 밖 서명을 확인했습니다.
- 로컬 OpenAPI 내보내기 테스트가 통과했고 `GET /api/v1/trash/products`와 응답 항목의 `cardId`, `shop`, `productTitle`, `price`, `imageUrl`, `daysRemaining`을 생성된 JSON에서 확인했습니다.
- WSL에서 `scripts/check.sh`의 문서 정책과 Python 검사군은 모두 통과했습니다. WSL Gradle은 Windows 형식의 Java 경로를 Spotless 입력으로 받아 중단됐습니다. Windows Gradle `check`의 컴파일·Spotless·Checkstyle은 통과했고 전체 Java 테스트 443개 중 3개가 인증 1개·이미지 미러링 2개에서 실패했으며 3개는 건너뛰었습니다. 실패한 두 테스트 클래스를 분리 실행해도 같은 3개가 실패했습니다. 변경 전 커밋 `7cc32a2`의 별도 worktree에서도 같은 3개가 실패했습니다. 따라서 전체 Java 검사 성공으로 기록하지 않습니다.
- 2026-11-28 02:26 UTC에 Windows 시각을 Docker `postgres:17.6` 컨테이너 실행 전후로 감싸 측정했습니다. Windows는 02:26:53.630~54.426, 컨테이너는 02:26:57.540으로 컨테이너 시계가 약 3~4초 앞섰습니다. 인증 테스트는 DB `CURRENT_TIMESTAMP - 1초`로 만료시킨 티켓을 Java 현재 시각과 비교하므로 아직 유효하다고 판단할 수 있습니다. 이미지 미러링 테스트도 DB 시각으로 설정한 작업 기한을 Java 현재 시각과 비교하므로 작업을 아직 선점하지 못하는 결과와 일치합니다. 시계 차이는 이번 변경 전에도 같은 실패가 난 원인으로 판단하며, Docker 시계 동기화 후 재검증은 하지 않았습니다.

## 2026-11-28 보드 내 상품 연결 해제

- `DELETE /api/v1/boards/{boardId}/products/{productId}` 통합 테스트에서 두 보드에 연결된 동일 카드를 순서대로 제거하면 첫 삭제 후 다른 보드에 남고 휴지통은 비어 있으며, 마지막 연결 해제 후 휴지통에 한 번만 나타나는 것을 확인했습니다. 미연결·타인 보드·재삭제 404와 미인증 401도 확인했습니다. 같은 테스트 클래스의 기존 보드 삭제 사례도 통과했습니다.
- Windows Gradle `spotlessCheck`, `checkstyleMain`, `checkstyleTest`가 통과했습니다. 로컬 OpenAPI 테스트에서 새 DELETE 경로와 보드 한정 삭제 설명을 확인했습니다. 전체 Java 테스트는 이번 변경에 대해 재실행하지 않았습니다.

## 2026-11-28 휴지통 상품 즉시 영구 삭제

- PostgreSQL 17.6 Testcontainers 통합 테스트 3개가 통과했습니다. 삭제된 본인 카드의 `204`, 활성·타인·미존재 카드의 `404`, 미인증 `401`, 만료된 삭제 카드의 수동 삭제, 재삭제 `404`, 카드와 보드·태그·이벤트·이미지 작업 연결 행의 DB 삭제 및 휴지통 목록 반영을 확인했습니다.
- 로컬 OpenAPI 테스트에서 `DELETE /api/v1/trash/products/{productId}`와 `204` 명세를 확인했습니다. Windows Gradle `spotlessCheck`, `checkstyleMain`, `checkstyleTest`가 통과했습니다. 전체 Java 테스트는 이번 변경에 대해 재실행하지 않았습니다.

## 2026-11-28 보드 연결 소프트 삭제와 휴지통 지정 복구

- PostgreSQL 17.6 Testcontainers에서 보드 상품 제거·보드 자체 삭제·휴지통 복구·상품 상세 수정·전체 삭제·보드 목록·홈 요약·영구 삭제 관련 통합 테스트 클래스를 실행해 통과했습니다. 두 보드에서 순서대로 연결을 해제하면 마지막 해제 후 카드가 휴지통에 한 번 나타나고, 연결 행은 삭제 상태로 남습니다. 상품 전체 삭제도 연결과 카드를 소프트 삭제합니다. 이후 복구 후보를 과거 연결 보드만 반환하도록 수정했고, 삭제 보드를 선택했을 때 보드와 연결이 함께 활성화되는지, 이름 중복 시 요청 전체를 거절하는지 추가 통합 테스트로 확인했습니다. 선택한 보드의 연결만 활성화하고 카드 상태를 `PLANNED`·최초 14일 주기로 초기화합니다. 만료·타인 카드는 복구되지 않습니다.
- 로컬 OpenAPI 테스트에서 복구 보드 목록 GET과 지정 복구 POST의 경로·`204` 응답을 확인했습니다. Windows Gradle `spotlessCheck`, `checkstyleMain`, `checkstyleTest`가 통과했습니다. WSL `scripts/check.sh`의 Python 검사군(1·10·19·6·3개)은 통과했으나 Gradle `installGitHooks`에서 `git` 프로세스를 시작하지 못해 중단됐습니다. 전체 Java 테스트는 이번 변경에 대해 재실행하지 않았습니다.
- 과거 연결 보드 복구 규칙으로 수정한 뒤 보드 명령·조회, 홈 조회, 상품 상세, 휴지통 목록·복구·영구 삭제의 관련 통합 테스트를 다시 실행해 통과했습니다. 이어 Windows 전체 Java 테스트 456개 중 3개 실패·3개 건너뜀을 확인했습니다. 실패는 변경 전 기준선에서도 재현된 인증 만료 티켓 1개와 이미지 미러링 작업 시각 2개이며, 이번 변경 경로의 테스트 실패는 없었습니다. 전체 검사 성공으로 기록하지 않습니다.
- 이후 PRD 문구에 맞춰 복구 후보를 과거 연결 보드가 아닌 현재 소유한 활성 보드 전체로 다시 변경했습니다. 삭제된 보드는 복구 대상에서 제외하고, 과거 연결이 없는 활성 보드도 선택할 수 있게 했습니다. 앞선 과거 보드 복구 검증은 최종 계약의 증거로 사용하지 않습니다.
- 최종 활성 보드 선택 계약으로 `TrashRestoreIntegrationTest`와 `TrashProductCommandOpenApiTest`를 다시 실행해 통과했고, Windows Gradle `spotlessCheck`·`checkstyleMain`·`checkstyleTest`도 통과했습니다. 전체 Java 테스트 456개 결과는 이 최종 수정 이전 실행이므로 최종 코드의 전체 검사 결과로 간주하지 않습니다.

## 2026-11-28 휴지통 상품 다중 즉시 영구 삭제

- `DELETE /api/v1/trash/products`에 `productIds` 배열을 받는 일괄 삭제를 추가했습니다. PostgreSQL 17.6 Testcontainers 통합 테스트에서 여러 카드와 삭제 연결의 영구 삭제, 선택하지 않은 카드 보존, 중복 ID 허용, 빈 배열 400, 타인·활성 카드 혼합 요청 404와 전부 보존, 미인증 401을 확인했습니다. 기존 단일 삭제 테스트도 함께 통과했습니다.
- 로컬 OpenAPI 테스트에서 다중 DELETE 요청 본문과 `204` 명세를 확인했습니다. Windows Gradle `spotlessCheck`·`checkstyleMain`·`checkstyleTest`, 문서 정책 검사, `git diff --check`가 통과했습니다. 전체 Java 테스트는 이 변경 후 재실행하지 않았습니다.
- 단일·다중 삭제를 `DELETE /api/v1/trash/products` 한 경로로 통합하고 기존 `/{productId}` DELETE 경로를 제거했습니다. 이전 단일 경로 검증은 최종 계약의 증거가 아닙니다. 보안 설정의 `anyRequest().authenticated()`와 미인증 요청 테스트로 JWT 필수 경계를 확인했습니다.
- 최종 단일·다중 통합 계약으로 `TrashProductCommandIntegrationTest`, `TrashProductCommandOpenApiTest`, `TrashRestoreIntegrationTest`와 Windows Gradle `spotlessCheck`·`checkstyleMain`·`checkstyleTest`가 통과했습니다. OpenAPI에서 단일 삭제 경로가 제거되고 배열 요청 본문을 사용하는 한 DELETE 경로만 남은 것을 확인했습니다.

## 2026-11-29 JEC-80 재발견 스와이프 큐 조회

`origin/develop`의 `7cc32a2`에서 `feat/JECT-80-rediscovery-queue` 브랜치를 만들었습니다. 이 세션의 Linux 컨테이너에는 Docker가 없어 `PostgresTestSupport`의 PostgreSQL 17.6 Testcontainers를 띄울 수 없었습니다. 그래서 같은 역할 생성 스크립트(`db/init/001-roles.sh`)로 초기화한 로컬 **PostgreSQL 16** 클러스터를 띄우고, `PostgresTestSupport`의 접속 대상만 임시로 바꿔 실행했습니다. 이 임시 변경은 커밋하지 않고 되돌렸습니다. PostgreSQL 17.6 기준 통합 테스트 증거가 아닙니다.

| 검사 | 결과 |
| --- | --- |
| `RediscoveryQueryIntegrationTest` 8개, `RediscoveryQueryOpenApiTest` 1개 | 통과. 미인증 401, 대상 0건, 품절 포함·`REMOVED`·구매 완료·휴지통·미도래·타인 카드 제외, 홈 `rediscoveryCount`와 큐 `totalCount` 일치, 최근 30일 보드 저장 빈도 정렬(동률 시 최근 저장 보드, 다중 보드 카드는 최상위 보드 기준, 30일 이전·휴지통 카드·삭제 보드 연결 미집계), 응답 필드(메모·태그·링크 상태·경과일·단계), 상세 조회 뒤 14일 리셋으로 큐와 홈 대기 수에서 제외, V14 부분 인덱스 조건 |
| `HomeQueryIntegrationTest`·`HomeQueryOpenApiTest`·`HomeSignedUrlIntegrationTest`, `ProductCardDetail*` | 통과. 홈 재발견 대기 수 테스트를 품절 포함 정책(3건)으로 갱신 |
| 전체 `./gradlew test` | 446개 중 437개 통과, 3개 건너뜀, 6개 실패. 실패 6개는 모두 테스트 안에서 자체 Docker 컨테이너를 띄우는 마이그레이션·부트스트랩·probe 테스트(`SupabaseBootstrap`, `ProductLinkMigration`, `TagMigration`, `ProductCardV12Migration`, `Persistence`, `Probe`)의 Docker 환경 없음 오류 |
| `spotlessCheck`, `checkstyleMain`, `checkstyleTest` | 통과 |
| `scripts/test-harness-policy.py`, `scripts/check-harness-policy.py --repo .`, `scripts/test-pr-policy.py`, `git diff --check` | 통과 |

첫 테스트 실행에서 Java 텍스트 블록이 줄 끝 공백을 지워 `AND` 뒤 공유 조건이 붙어 버리는(`ANDpc`) SQL 오류를 발견했고, `\s` 이스케이프로 고친 뒤 위 결과를 얻었습니다. Gradle HTML 테스트 보고서는 기본 로캘에서 한글 파일 이름을 쓰지 못해 `LANG=C.UTF-8`로 실행했습니다. `./scripts/check.sh` 한 번에 전체를 실행하지는 않았고, PostgreSQL 17.6 Testcontainers 실행과 CI 결과는 PR에서 확인해야 합니다. 실제 앱 기동과 클라이언트 E2E는 수행하지 않았습니다.

같은 날 후속으로 재발견 대상 판정 규칙을 재발견 도메인에만 두도록 바꿨습니다. 홈 서비스는 `RediscoveryQueryRepository.countCandidates`로 개수만 받고, 대상 상태 조건 상수는 재발견 저장소 내부(`private`)로 옮겼습니다. 같은 로컬 PostgreSQL 16 임시 구성으로 `RediscoveryQuery*`·`HomeQuery*`·`HomeSignedUrlIntegrationTest`와 ArchUnit 규칙 테스트 33개, `spotlessCheck`·`checkstyleMain`·`checkstyleTest`가 통과했습니다. 전체 테스트는 다시 실행하지 않았습니다.

같은 날 이 세션 컨테이너에 이미 들어 있던 Docker 29.10.0 데몬(`dockerd`, overlayfs·cgroup v1)을 직접 띄워 `postgres:17.6` 이미지를 받을 수 있음을 확인했습니다. 그 뒤 `PostgresTestSupport`를 바꾸지 않은 상태로 `./scripts/check.sh`를 실행해 종료 코드 0을 얻었습니다. 문서 정책·검사기 자체 테스트·PR 정책 테스트, Spotless·Checkstyle·ArchUnit과 PostgreSQL 17.6 Testcontainers 기반 전체 Java 테스트 447개 중 444개 통과, 3개 건너뜀(외부 전송 opt-in), 실패 0개입니다. 위의 PostgreSQL 16 대체 실행과 Docker 의존 테스트 6개 실패 기록은 이 실행으로 대체 확인됐습니다. 실제 앱 기동과 클라이언트 E2E는 여전히 수행하지 않았습니다.

## 2026-11-29 JEC-82 재발견 세션 완료 리포트 집계

`origin/develop`의 `7cc32a2`에서 `feat/JECT-82-rediscovery-report` 브랜치를 만들었습니다. 세션 컨테이너의 Docker 29.10.0 데몬을 띄워 `PostgresTestSupport`를 바꾸지 않은 상태로 실행했습니다.

| 검사 | 결과 |
| --- | --- |
| `RediscoveryReportIntegrationTest` 9개, `RediscoveryReportOpenApiTest` 1개 | 통과. 미인증 401, 구매 1·유지 2·삭제 2 세션의 개수와 정리한 위시 금액(39,000원 + 27,500원 = 66,500원), 삭제 없음 0원, 빈 목록 0건, 집계 후 카드 상태·재발견 주기·이벤트 미변경, 카드 ID 중복·허용하지 않은 액션·`action` 누락·`cardId` 0·`items` 누락·1,001개 초과 400, 타인 카드·없는 카드 404, 응답 스키마 5개 필드 |
| `./scripts/check.sh` | 종료 코드 0. 문서 정책·검사기 자체 테스트·PR 정책 테스트, Spotless·Checkstyle·ArchUnit과 PostgreSQL 17.6 Testcontainers 기반 전체 Java 테스트 448개 중 445개 통과, 3개 건너뜀(외부 전송 opt-in), 실패 0개 |

이 브랜치는 `JEC-80`(PR #96)과 별도로 `develop`에서 만들었으므로 재발견 큐 API와 함께 실행한 검사는 아닙니다. 실제 앱 기동과 클라이언트 E2E는 수행하지 않았습니다.

## 2026-12-03 JEC-80 재발견 빈도 집계의 보드 연결 소프트 삭제 반영

PR #93(`JECT-83`)이 `product_board_card.is_deleted`(V13)를 추가한 뒤 `origin/develop`(`823dea6`)을 `feat/JECT-80-rediscovery-queue`에 병합하고, 재발견 큐의 보드 저장 빈도 집계와 `savedBoardCount`에 `pbc.is_deleted = FALSE`를 추가했습니다.

| 검사 | 결과 |
| --- | --- |
| `RediscoveryQueryIntegrationTest` 신규 1개 | 보드 상품 제거 API로 최근 연결 4건을 소프트 삭제한 보드가 빈도에서 빠지고 `savedBoardCount`도 활성 연결만 세는지 확인했습니다. 조건을 넣기 전 코드에서는 정렬 순서가 뒤바뀌어 실패하고, 넣은 뒤 통과했습니다. |
| `./scripts/check.sh --rerun-tasks` | 이 세션 컨테이너의 Docker로 PostgreSQL 17.6 Testcontainers를 실행해 종료 코드 0. 문서 정책·검사기 자체 테스트·PR 정책 테스트, Spotless·Checkstyle·ArchUnit, 전체 Java 테스트 468개 중 464개 통과, 4개 건너뜀(외부 전송 opt-in), 실패 0개 |

실제 앱 기동과 클라이언트 E2E는 수행하지 않았습니다.

## 2026-12-05 JEC-82 재발견 큐(PR #96) 병합 후 재검증

`feat/JECT-82-rediscovery-report`에 PR #96(`JEC-80`)이 병합된 `origin/develop`을 합친 뒤 `./scripts/check.sh --rerun-tasks`를 실행했습니다. 종료 코드 0, 전체 Java 테스트 489개 중 486개 통과, 3개 건너뜀(외부 전송 opt-in), 실패 0개입니다. 재발견 큐와 완료 리포트 테스트를 함께 실행한 결과입니다. 실제 앱 기동과 클라이언트 E2E는 수행하지 않았습니다.

## 2026-12-05 JEC-72 마이페이지 내 정보 조회·닉네임 변경

`origin/develop`의 `3c7a6b7`에서 `feat/JECT-72-nickname` 브랜치를 만들었습니다. 세션 컨테이너의 Docker 데몬으로 PostgreSQL 17.6 Testcontainers를 사용했고 `PostgresTestSupport`는 바꾸지 않았습니다.

| 검사 | 결과 |
| --- | --- |
| `MyProfileIntegrationTest` 14개, `MyProfileOpenApiTest` 1개 | 통과. 미인증 401, 이메일 가입 회원의 `EMAIL`·`hasPassword`·약관 동의 시각·`Cache-Control: no-store`, 이메일 미제공 카카오 회원의 `email = null`·`KAKAO`·`hasPassword = false`·마케팅 미동의 시각 `null`, 닉네임 변경 저장과 내 정보·중복 확인 API 반영(이전 닉네임은 다시 사용 가능), 같은 닉네임 멱등 200, 다른 회원 닉네임 409와 기존 값 유지, 형식 오류 5종·닉네임 누락 400, 탈퇴 회원 401, 두 회원이 같은 닉네임으로 동시에 변경하면 한 명만 200·나머지 409 |
| `./scripts/check.sh` | 종료 코드 0. 문서 정책·검사기 자체 테스트·PR 정책 테스트, Spotless·Checkstyle·ArchUnit과 전체 Java 테스트 484개 중 481개 통과, 3개 건너뜀(외부 전송 opt-in), 실패 0개 |

소셜 가입의 자동 닉네임 생성(`NicknameGenerator`)은 `nickname:` 잠금을 잡지 않으므로, 같은 `Ziper`+5자리 닉네임을 동시에 요청하는 극히 드문 경합은 DB `UNIQUE` 제약이 막고 이 경우 500이 될 수 있습니다. 실제 앱 기동과 클라이언트 E2E는 수행하지 않았습니다.

## 2026-12-05 JEC-74 회원 탈퇴 즉시 영구 삭제와 24시간 재가입 제한

`origin/develop`의 `d459902`에서 `feat/JEC-74-user-withdrawal` 브랜치를 만들었습니다. 세션 컨테이너의 Docker 데몬으로 PostgreSQL 17.6 Testcontainers를 사용했고 `PostgresTestSupport`는 바꾸지 않았습니다.

| 검사 | 결과 |
| --- | --- |
| `UserWithdrawalIntegrationTest` 8개, `UserWithdrawalOpenApiTest` 1개 | 통과. 미인증 401, 데이터가 있는 이메일 회원 탈퇴 시 회원·보드·카드·보드 연결·커스텀 태그·세션 삭제와 다른 회원 데이터 보존, `files.owner_user_id` `NULL`, 익명 사유 행에 회원 식별 컬럼 없음, 재가입 제한 해시 1건(64자 hex, 원문 미포함)과 약 24시간 만료, 탈퇴 후 기존 Access Token·Refresh Token·재요청 401, `OTHER` 직접 입력 공백 제거 저장과 정확히 100자 허용, 사유 누락·알 수 없는 사유·`OTHER` 입력 누락·공백만·101자 400과 회원 유지, 소셜 회원 탈퇴 시 `oauth_users` 삭제와 이메일·소셜 해시 2건, 탈퇴 이메일의 인증번호 요청이 대소문자와 무관하게 `403 REJOIN_RESTRICTED`이고 다른 이메일·만료 후에는 201 |
| `AuthIntegrationTest`에 1개 추가 | 통과. 테스트용 카카오 서버로 가입한 회원이 탈퇴하면 Refresh Token 재발급 401, 같은 카카오 계정 로그인 `403 REJOIN_RESTRICTED`, 제한 만료 후에는 가입 절차(`SIGNUP_REQUIRED`)로 진행 |
| `./scripts/check.sh` | 종료 코드 0. 문서 정책·검사기 자체 테스트·PR 정책 테스트, Spotless·Checkstyle·ArchUnit과 전체 Java 테스트 499개 중 496개 통과, 3개 건너뜀(외부 전송 opt-in), 실패 0개 |

소셜 플랫폼 연동 해제(unlink), R2 객체 즉시 삭제, 웹 Refresh 쿠키 만료는 구현하지 않았습니다. 실제 앱 기동과 클라이언트 E2E는 수행하지 않았습니다.

같은 날 PR #104(`JECT-72` 마이페이지)가 병합된 `origin/develop`(`643bef1`)을 이 브랜치에 병합하고 `docs/verification.md`의 두 섹션 충돌만 해소한 뒤 `./scripts/check.sh`를 다시 실행해 종료 코드 0을 얻었습니다. 전체 Java 테스트 514개 중 511개 통과, 3개 건너뜀(외부 전송 opt-in), 실패 0개입니다.

## 2026-12-11 JEC-81 재발견 스와이프 액션

`origin/develop`의 `69dee1e`에서 `feat/JEC-81-rediscovery-action` 브랜치를 만들었습니다. 프론트(`Ziper-5th-Client`)가 이미 호출하는 `POST /api/v1/rediscovery/cards/{cardId}/actions` 계약(`RediscoveryActionRequest`·`RediscoveryActionResponse`)에 맞췄습니다. 세션 컨테이너의 Docker 데몬으로 PostgreSQL 17.6 Testcontainers를 사용했고 `PostgresTestSupport`는 바꾸지 않았습니다.

| 검사 | 결과 |
| --- | --- |
| `RediscoveryActionIntegrationTest` 9개, `RediscoveryActionOpenApiTest` 1개 | 통과. 미인증 401, 유지 시 단계 0→1(30일)·1→2(90일)·2→2(90일)과 `nextRediscoveryDays`·보드 연결 유지·큐 제외, 두 보드 카드의 구매 완료 시 `PURCHASED`·활성 연결 0·구매 완료 목록 노출·큐 제외, 삭제 시 휴지통 이동·활성 연결 0·휴지통 목록 노출·큐 제외, 세 액션의 `affectedBoardCount = 2`와 `REDISCOVERY_*` 이벤트 1건, 타인·없는·휴지통 카드 404와 무변경, 구매 완료 카드 409와 무변경, 허용하지 않은 액션·액션 누락 400, OpenAPI 경로·요청 enum·응답 4개 필드 |
| `./scripts/check.sh` | 종료 코드 0. 문서 정책·검사기 자체 테스트·PR 정책 테스트, Spotless·Checkstyle·ArchUnit과 전체 Java 테스트 618개 중 615개 통과, 3개 건너뜀(외부 전송 opt-in), 실패 0개 |

실제 앱 기동과 프론트 연동 E2E는 수행하지 않았습니다.
