# 배포와 장애 전환 연결 계약

실제 인프라 코드·설정·정책과 운영 검증 증거는 [Ziper-5th-Infra](https://github.com/JECT-Study/Ziper-5th-Infra)가 소유합니다. 이 문서는 Server가 제공하고 소비하는 계약만 다룹니다. 과거의 인프라 초안은 [ADR 0004](adr/0004-deployment-and-failover.md)에 이력으로 남깁니다. 구현 유무나 운영 성공 여부는 초안이 아니라 Infra의 실제 코드와 실행별 증거로 판단합니다.

## 책임과 연결 위치

웹 인증 쿠키 기능의 배포에는 `https://api.ziper.cc` API 호스트와 `CORS_ALLOWED_ORIGINS`에 등록된 `https://app.ziper.cc`가 필요합니다. API 도메인과 Secret Manager 버전 고정은 Infra 저장소에서 관리합니다. [인증 운영 설정](operations.md#jwt-인증)을 따릅니다.

| 대상 | 기준 |
| --- | --- |
| 분 단위 health 표본·슬라이딩 윈도우·FSM | [Infra ADR 0001](https://github.com/JECT-Study/Ziper-5th-Infra/blob/main/docs/adr/0001-home-circuit-breaker.md) |
| 03–06시 예약 운영과 E2E 판정 | [Infra ADR 0002](https://github.com/JECT-Study/Ziper-5th-Infra/blob/main/docs/adr/0002-scheduled-operation-and-e2e.md) |
| GHCR digest pull·이미지 식별·되돌리기 | [Infra ADR 0007](https://github.com/JECT-Study/Ziper-5th-Infra/blob/main/docs/adr/0007-ghcr-home-delivery.md) |
| 비공개 Cloud Run·WIF·비밀 파일·복구 lease | [Infra ADR 0008](https://github.com/JECT-Study/Ziper-5th-Infra/blob/main/docs/adr/0008-private-cloud-run-and-production-e2e.md) |
| 배포 준비·비밀 등록·운영 절차 | [Infra 운영 문서](https://github.com/JECT-Study/Ziper-5th-Infra/blob/main/docs/operations.md) |
| 실제 통과·실패·미실행 범위 | [Infra PR #1](https://github.com/JECT-Study/Ziper-5th-Infra/pull/1) |

이 저장소의 `.github/workflows/deploy-production.yml`은 [ADR 0007](adr/0007-manual-production-entrypoint.md)의 수동 진입점입니다. `uses`와 `infra_sha`를 같은 실제 Infra main SHA로 고정하고 두 저장소의 해당 main CI 성공을 요구합니다. 배포는 다음 명령으로 main에서 수동 시작하며 과거 SHA를 선택하는 입력은 구현하지 않았습니다.

```sh
gh workflow run deploy-production.yml --repo JECT-Study/Ziper-5th-Server --ref main
```

## 앱이 보장하는 계약

로컬 Compose는 `SENTRY_PROFILE_SESSION_SAMPLE_RATE`를 앱으로 전달하며 기본 0.0입니다. 운영에서 profiling을 선택하면 해당 런타임 환경에도 명시해야 합니다. 기존 PostgreSQL URL·Flyway 자격은 바꾸지 않습니다. 성능 계측과 실제 수신 검증은 [운영](operations.md#쿼리와-서비스-성능-추적)을 따릅니다.

로컬 Compose는 이메일 인증 기능 스위치·발신 주소·별도 HMAC 키·SMTP 접속 변수를 앱으로 전달하며 기본값은 비활성입니다. 운영 환경의 SMTP 계정과 비밀 공급은 배포 전에 Infra 정책에 맞춰 별도로 설정하고 검증해야 합니다. 이미지나 저장소에 앱 비밀번호를 포함하지 않습니다.

로컬 Compose는 `CLIENT_IP_*` 변수를 앱으로 전달하며 기본값은 클라이언트 IP 헤더를 신뢰하지 않는 Fail-Closed입니다. 운영에서 이메일 로그인 제한이 실제 사용자 IP를 구분하려면 Infra Worker가 `X-Real-IP` 등 위조 가능한 헤더를 제거하고 Same/Cross-Zone 구성에 맞는 헤더와 공유 비밀(`X-Ziper-Edge-Secret`)을 주입하며 Secret Manager에 해당 설정을 반영해야 합니다. 이 작업은 [JEC-97](https://linear.app/ject5-team6/issue/JEC-97)에서 추적하며 완료 전에는 운영 동작을 검증하지 않았습니다. 설정 의미는 [운영](operations.md#클라이언트-ip-판별)과 [ADR 0026](adr/0026-email-login-lockout.md)를 따릅니다.

앱은 무상태이며 두 origin에서 같은 검증 이미지와 JWT 발급자·대상·키를 사용합니다. `/livez`는 DB를 제외한 생존 상태를, `/readyz`는 DB를 포함한 요청 준비 상태를 반환합니다. 공개 상태 계약과 180초 제한 준비 검사는 [운영](operations.md#상태-점검)을 따릅니다. 사용자 요청 실패를 회로 표본으로 합산하거나 결과가 불명확한 쓰기를 다른 origin에 재전송하지 않는 정책은 Infra에서 구현합니다.

민감 설정은 이미지와 artifact에 포함하지 않습니다. 운영 비밀의 단일 원본은 Secret Manager의 고정 버전입니다([ADR 0013](adr/0013-secret-manager-single-source.md)). Cloud Run은 전용 runtime SA로 파일을 마운트하고, 홈은 Infra deploy job이 WIF로 읽어 전달한 같은 버전의 파일을 마운트합니다. 두 origin 모두 `SPRING_CONFIG_IMPORT`로 properties 파일을 읽으며 홈만 마이그레이션 계정 파일을 추가로 읽습니다. 사용자 정의 Secret Manager `ConfigDataLoader`는 구현하지 않았습니다. CI는 WIF를 사용하며 Worker의 전용 Cloud Run invoker 키와 구분합니다. 운영 DB와 스키마의 책임은 [DB 문서](database.md)를 따릅니다. 공통 DB 장애는 origin 전환으로 해결되지 않습니다.

상품 이미지 미러링 작업은 양쪽 origin이 같은 DB에 등록합니다. Infra의 홈 Compose와 Cloud Run revision 설정으로 실행 주체를 홈서버로 지정합니다. 적용 순서와 적체 확인은 [운영 문서](operations.md#장애-전환-시-미러링과-복귀-확인), 결정 근거는 [ADR 0020](adr/0020-home-image-mirror-worker.md)을 따릅니다.

## 모니터링과 검증 범위

앱의 Sentry 설정·지표·공개 probe·프로젝트별 접근은 [운영 문서](operations.md)를 따릅니다. Discord 배포 알림, Worker의 회로 경로, 실제 두 origin의 readiness와 복구 결과는 Infra PR #1에서 각각 판정합니다. 배포 알림 수신을 Sentry 오류 알림 수신으로, 공개 HTTP 200을 Sentry Uptime 모니터 성공으로 간주하지 않습니다.

비용 정책과 native spend cap의 현재 상태는 Infra의 운영 문서와 증거를 따릅니다. min0/max1이나 무료 한도가 추가 과금 0원을 보장하지는 않습니다. 운영 결과를 로컬 테스트·계획·현재 설정만으로 완료 처리하지 않습니다.
