# KorConverter bot

> 영타를 한글로 변환해주는 기존 KorConverter bot 의 Spring boot 버전입니다.
> 
> ex) dkssudgktpdy => 안녕하세요

## 프로젝트 구성

- jdk 25
- Spring boot 4.0.x

port 와 adapter 로 구성된 Hexagonal 아키텍처

- boot
- common
- hexagonal
    - adapter
        - bot -- 디스코드 봇과 연결되어 메시지를 수,발신을 담당
        - jpa -- database 연결 담당
    - application
        - inputPort -- adapter 로 부터 이벤트 수신
        - outputPort -- adapter 로 이벤트 발신
        - useCase -- inputPort 구현체
    - domain
        - 키보드 인덱스 변환을 담당하는 핵심로직

## 개발 환경 설정

clone 직후 1회 실행 (선택이지만 권장):

```bash
# 재포맷 커밋을 git blame 에서 건너뛴다
git config blame.ignoreRevsFile .git-blame-ignore-revs
```

### 코드 포맷팅

Spotless + [palantir-java-format](https://github.com/palantir/palantir-java-format)
(4-space 들여쓰기, 120 column). 근거는 `docs/decisions/0003-palantir-java-format.md` 참조.

```bash
./gradlew spotlessApply   # 포맷 적용
./gradlew spotlessCheck   # 검증 (lefthook pre-commit 이 자동 실행)
```

IntelliJ 에서 Cmd+Opt+L 을 쓰려면 **Palantir Java Format** 플러그인을 설치하고
`Settings > palantir-java-format` 에서 활성화한다. 미설치 시 IDE 포맷이 Spotless 결과와
어긋나 커밋 훅에서 되돌려진다. 최종 판정은 언제나 `./gradlew spotlessApply` 다.

## 프로젝트 실행

애플리케이션 설정(`application.yml`)과 로깅 설정(`logback-spring.xml`)은 `:boot` 아티팩트에 기본 내장되어 있으며, 운영 옵션은 `bot.*` / `BOT_*` 네임스페이스로 통일되어 있습니다(`docs/decisions/0006-bot-config-namespace-and-embedded-bridge.md`, `docs/decisions/0007-openobserve-otlp-observability-pipeline.md` 참조).

### 로컬 실행 (Gradle / IDE)

1. 레포 루트에 `./config/application.yml` 파일 생성(Git 무시 대상) 또는 아래 필수 환경 변수 지정:
    ```yaml
    bot:
      token: "<Discord Bot Token>"
      datasource:
        url: "jdbc:postgresql://localhost:5432/kor_converter"
        username: "<DB Username>"
        password: "<DB Password>"
    ```
   동일한 값을 OS 환경 변수(`BOT_TOKEN`, `BOT_DATASOURCE_URL`, `BOT_DATASOURCE_USERNAME`, `BOT_DATASOURCE_PASSWORD`)로 주입할 수도 있습니다. 필요 시 `BOT_OTLP_*`, `BOT_TRACING_SAMPLING_PROBABILITY`, `BOT_LOGGING_*` 옵션을 추가합니다.

2. 별도 VM 옵션(`-Dspring.config.location`, `-Dlogging.config`) 없이 실행:
    ```bash
    ./gradlew :boot:bootRun
    ```
   `:boot:bootRun`의 작업 디렉터리는 레포 루트에 고정되어 있어 `./config/application.yml`이 자동으로 로드됩니다.

### Docker Compose 실행 (Docker Compose v2.24+)

> 현재 CI/CD가 레지스트리 없이 Jib tar 아티팩트를 서버로 전송하는 구조이므로, 로컬에서 이미지를 직접 빌드하려면 `./gradlew :boot:jibDockerBuild --no-configuration-cache`를 사용합니다.

1. `deploy/docker-compose.yml`은 외부 설정/로그 볼륨 마운트 없는 무상태(stateless) 구성입니다.
2. `deploy/docker-compose.yml`과 같은 디렉터리에 `.env` 파일 생성(없어도 Compose는 실패하지 않으며, 호스트 환경 변수로 대체 가능):
    ```dotenv
    BOT_TOKEN=
    BOT_DATASOURCE_URL=jdbc:postgresql://<host>:<port>/<db>
    BOT_DATASOURCE_USERNAME=
    BOT_DATASOURCE_PASSWORD=
    ```
3. 컨테이너 실행:
    ```bash
    docker compose -f deploy/docker-compose.yml up -d
    ```
4. 로컬 개발에서 OpenObserve 관측성 스택(UI `http://localhost:5080`)을 함께 실행하려면 모니터링 오버라이드를 병합합니다:
    ```bash
    docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.monitoring.yml up -d
    ```