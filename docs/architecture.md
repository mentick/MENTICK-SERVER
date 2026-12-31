# 아키텍처

레포 하나에 Spring Boot 멀티모듈로 구성하고, 실행 앱은 **api**와 **realtime** 두 개입니다.
두 앱을 나눠서 api를 다시 배포해도 녹음 중인 WebSocket 연결이 끊기지 않게 했습니다.

```mermaid
flowchart TB
    Browser[웹 브라우저]

    subgraph Repo[MENTICK-SERVER]
        API[api · 8080<br/>REST 서버]
        RT[realtime · 8081<br/>녹음 WebSocket]
        Core[core<br/>두 앱이 같이 쓰는 로직]
        Adapters[adapters<br/>외부 엔진 연결]
        Storage[storage<br/>엔티티 · 레포지토리]
        Common[common<br/>공통 응답 · 에러 · 인터페이스]
    end

    Browser -- REST · SSE --> API
    Browser -- WebSocket --> RT
    API --> Core
    RT --> Core
    Core --> Storage
    Core --> Common
    API --> Adapters
    API --> Storage
    RT --> Adapters
    RT --> Storage
    Adapters --> Common
    Storage --> Common

    Adapters --> Soniox[Soniox<br/>한국어 받아쓰기]
    Adapters --> OpenAI[OpenAI<br/>요약 · 할 일]
    Adapters --> S3[(S3<br/>녹음 파일)]
    Adapters --> Google[Google<br/>간편 로그인]
    Storage --> DB[(PostgreSQL<br/>RDS)]
```

## 모듈

| 모듈 | 역할 |
| --- | --- |
| `api` | REST 서버. 로그인, 노트, 받아쓰기 원문, 요약, 할 일. 녹음 종료 후 작업(전체 요약, 할 일 추출) 워커. Flyway 마이그레이션 실행 |
| `realtime` | 녹음 WebSocket 서버. Soniox 실시간 받아쓰기 중계, 확정 문장 저장, 3분마다 누적 요약, 녹음 파일 S3 업로드 |
| `adapters` | 외부 엔진 구현 (Soniox, OpenAI, S3, Google, PostgreSQL 작업 큐). 앱별로 `mentick.adapters.*.enabled`로 켜고 끔 |
| `core` | 두 앱이 같이 쓰는 서비스 로직 (녹음 종료 등) |
| `storage` | 두 앱이 같이 쓰는 JPA 엔티티·레포지토리 |
| `common` | 공통 응답·에러, 외부 엔진 인터페이스 (`SttEngine`, `LlmClient`, `AudioStorage`, `AuthProvider`, `JobQueue`) |

api와 realtime은 `common`의 인터페이스를 보고 개발하고, 실제 외부 연결은 `adapters`가 맡습니다.

## 녹음 흐름

1. 브라우저가 realtime에 WebSocket으로 오디오를 보냅니다.
2. realtime이 Soniox로 한국어 받아쓰기를 받아 화면에 실시간으로 보내고, 확정된 문장을 DB에 저장합니다.
3. 녹음 중에는 3분마다 realtime이 OpenAI로 누적 요약을 갱신해 화면에 보냅니다.
4. 녹음이 끝나면 PostgreSQL 작업 큐에 전체 요약·할 일 작업을 넣고, api 워커가 처리합니다. 진행 상황은 SSE로 보냅니다.

## 인프라

EC2 한 대에 api·realtime 컨테이너를 띄우고, DB는 RDS(PostgreSQL), 녹음 파일은 S3에 저장합니다.

## 기술 스택

Java 21 · Spring Boot 4.2.1 · Gradle · Spring Data JPA · Flyway · PostgreSQL 16 · Spring WebSocket · Swagger(springdoc) · Docker · GitHub Actions

## 로컬 실행

```bash
docker compose up -d   # 로컬 PostgreSQL
./gradlew build
```

- `ApiApplication` 실행 → http://localhost:8080/swagger-ui
- `RealtimeApplication` 실행 → http://localhost:8081/actuator/health
- 환경 변수는 `.env.example`을 참고합니다.

## 개발 규칙

- 엔티티·레포지토리는 `storage`, 컨트롤러·DTO·서비스는 `api/domain`에 만듭니다. `api`와 `realtime`이 같이 쓰는 서비스 로직만 `core`에 만듭니다.
- 마이그레이션은 `api/src/main/resources/db/migration`에 `V2__설명.sql`처럼 번호를 이어 갑니다. 만들기 전에 번호를 팀에 공유합니다.
- 어댑터 구현체에는 `@ConditionalOnProperty(prefix = "mentick.adapters.xxx", name = "enabled", havingValue = "true")`를 붙입니다.
