# 0008 서비스·쿼리 추적과 성능 데이터 경계
- 상태: 채택. 2026-12-19에 SQL 표시 방식과 오류 Breadcrumb 정책 개정. 개정 내용의 운영 배포 및 외부 수신은 미검증.
- 날짜: 2026-11-07

## 배경

2026-11-07에는 서비스와 SQL의 소요 시간을 비교하기 위해 쿼리별 fingerprint를 도입했다. 같은 쿼리의 반복은 식별할 수 있었지만 어느 테이블의 필터와 정렬이 느린지 확인하려면 코드를 역추적해야 했다. 2026-12-19 개정에서는 인덱스 검토에 필요한 SQL 구조를 보여 주고 고객 입력은 보호한다.

## 결정

기존 Sentry Spring Boot Starter를 단일 초기화·HTTP 계측 소유자로 유지한다. 같은 BOM의 JDBC·async-profiler 모듈과 Spring AOP를 추가한다. 주요 Spring Bean 메서드에 선택적으로 `@SentrySpan`을 적용하며 실제 쿼리는 P6Spy로 측정한다.

Sentry 활성화 시 런타임 Hikari 풀의 드라이버·내부 URL prefix만 바꾸고 원래 `DataSourceProperties`와 풀 속성 바인딩을 사용한다. 환경 변수 URL·Flyway 자격을 유지하며 비활성일 때는 Boot 기본 DataSource 구성을 따른다.

Sentry JDBC가 생성한 `db.query` span의 설명에 바인딩 전 SQL 템플릿을 표시한다. P6Spy의 `getSql()`에서 바인딩 자리는 `?`로 남는다. 일반 문자열·숫자·불리언 리터럴도 `?`로 치환한다. 지원하는 문장은 SELECT, WITH, INSERT, UPDATE, DELETE, MERGE다. 주석, 달러 인용, 큰따옴표, 역슬래시, 세미콜론, 닫히지 않은 문자열이 있거나 4,096자를 넘는 등 지원 범위를 벗어나면 기존 `JDBC <fingerprint>`만 표시한다. SQL에 고객 입력을 직접 결합하지 않는다.

기존 prepared SQL의 SHA-256 앞 16자리인 `db.query.fingerprint`와 시간·식별자·부모·상태를 유지한다. DB 이름과 추가 태그는 제거한다. SDK 8.62.0의 직렬화 span 복사 API는 경계 어댑터에 모으고 SDK 변경 시 envelope 계약 테스트로 확인한다. `database-query-data=false`만으로 JDBC 설명이 제거된다고 가정하지 않는다.

HTTP 요청 중 P6Spy 실행 완료 시 같은 SQL 템플릿과 수행 시간·성공 여부를 `db.query` Breadcrumb에 기록한다. 오류 이벤트는 트레이스 샘플링 여부와 관계없이 해당 요청의 최근 기록을 포함한다. 트레이스에서는 중복되는 쿼리 Breadcrumb을 제거한다. PostgreSQL이 오류 메시지에 바인딩 값을 포함할 수 있으므로 SQL 예외와 이를 감싼 예외의 메시지를 Sentry 오류 이벤트에서 제거한다. 예외 타입·스택과 유효한 SQLSTATE는 보존한다. HTTP 요청 본문·쿼리 문자열·헤더·쿠키 수집과 Sentry Logs 스트리밍은 계속 비활성화한다.

HTTP sampling은 기본 0.1, profile session sampling은 0.0이며 profiling은 opt-in이다. TRACE lifecycle로 활성 span 구간을 수집한다. 허용된 CORS 출처에서 sentry-trace·baggage를 받으며 기존 동일 빌드의 source bundle 업로드 계약을 유지한다.

## 대안

- OpenTelemetry agent 전체 적용: 기존 Starter와 계측 소유권·중복 span·배포 옵션을 함께 이전해야 하므로 도입하지 않는다.
- 모든 서비스 자동 AOP: 관측량과 프록시 영향을 줄이기 위해 의미 있는 구간의 명시적 annotation을 선택한다.
- 값이 치환된 SQL 전송·P6Spy 파일 로그는 고객 정보가 섞일 수 있어 사용하지 않는다.
- DataSource 프록시 교체: 기존 Hikari 메타데이터·풀 관측을 유지하기 위해 풀 내부의 driver를 계측한다.

## 영향과 한계

실제 PostgreSQL·HTTP·AOP 경로에서 서비스→저장소→DB span을 검증한다. 외부 Sentry 검증은 opt-in 명령이며 일반 CI는 기록용 transport를 사용한다. 검증용 API와 부하는 테스트 소스에만 둔다.

테이블·열 이름과 쿼리 구조가 Sentry 프로젝트에 노출된다. 트레이스의 반복 횟수와 수행 시간만으로 인덱스 효과를 확정할 수 없으므로 PostgreSQL 실행 계획을 별도로 검토한다. 프로파일은 샘플링 기반이며 모든 함수의 정확한 실행 시간을 기록하지 않는다. 같은 객체 내부 호출·비동기 전파는 별도 검증이 필요하다. 로컬 결과는 운영 배포·실제 업무 병목·개선 효과를 증명하지 않는다.
