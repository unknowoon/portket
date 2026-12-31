# Portket - 주머니 속 포트폴리오

여러 계좌에 같은 주식을 보유한 상태에서 한 계좌의 거래를 지우면 어느 잔고가 달라질까요? Portket은 포트폴리오별 보유 내역과 전체 잔고를 함께 계산하는 Java 백엔드입니다. 가상의 거래로 평균단가를 계산하고, 시세나 환율이 빠졌을 때 총자산과 비중을 어떻게 표시할지 실습합니다.

[첫 실습](#첫-실습) · [거래 원장](docs/ledger.md) · [자산 평가](docs/valuation.md) · [로컬 API 실행](#로컬에서-api-실행하기) · [기존 실습 DB](#기존-로컬-db를-이어서-쓸-때)

## 첫 실습

**거래 세 건으로 평균단가를 계산해 봅시다.** 아래 표는 입력한 순서입니다. 마지막에 둘째 날의 매수를 뒤늦게 기록했습니다. 금액은 각 거래의 총액입니다.

| 기록 순서 | 거래일 | 거래 | 총액 |
| ---: | --- | --- | ---: |
| 1 | 첫날 | 10주 매수 | 1,000 |
| 2 | 셋째 날 | 5주 매도 | 600 |
| 3 | 둘째 날 | 10주 매수 | 2,000 |

세 거래를 모두 같은 날짜로 바꿔도 15주가 남습니다. 평균단가도 같을까요?

JDK 17, Docker, Bash, OpenSSL이 필요합니다. Docker를 실행한 뒤 저장소 루트에서 다음 명령을 실행하세요. 첫 실행에는 Gradle, 의존성과 PostgreSQL 16 이미지를 내려받습니다. 외부 계정이나 시세 API 키는 필요 없습니다.

```sh
./scripts/verify-local.sh --tutorial
```

[검증 스크립트](scripts/verify-local.sh)는 임시 DB를 열고 거래와 평가에 관한 테스트 10개만 실행합니다. 실행이 끝나면 컨테이너와 테스트 데이터가 사라집니다. 결과는 `build/reports/tests/test/index.html`에 남습니다. 보고서에서 ‘거래 원장 재계산의 실제 HTTP·PostgreSQL 회귀’를 엽니다. IntelliJ에서는 아래 메서드 이름을 검색해 입력과 검증식을 함께 볼 수 있습니다.

| [거래 재계산 테스트](src/test/java/com/portket/integration/TransactionReplayIntegrationTest.java) | 계산 과정 | 통과 조건 |
| --- | --- | --- |
| `backdatedBuyReplaysChronologically` | 첫날과 둘째 날 매수한 20주의 원가는 3,000입니다. 셋째 날 5주를 팔아도 남은 주식의 평균단가는 같습니다. | 15주, 평균 **150** |
| `sameDayUsesAscendingId` | 모두 같은 날짜라면 기록 순서대로 처리합니다. 5주를 판 뒤 남은 원가 500에 새 매수액 2,000을 더하고 15주로 나눕니다. | 15주, 평균 **166.67** |
| `historicalOversellRollsBackEveryWrite` | 별도 사례에서 첫 매수보다 이른 날짜에 1주를 팔았다고 기록합니다. | HTTP 400, 기존 원장과 잔고 보존 |

날짜가 계산을 바꾸는 이유는 [거래를 늦게 기록하면 평균단가가 왜 달라질까?](docs/ledger.md)에서, 계산 자체를 보류하는 경우는 [환율이 없을 때 총자산을 얼마로 보여 줘야 할까?](docs/valuation.md)에서 살펴봅니다.

## 코드 살펴보기

Java 17, Spring Boot 3.3과 PostgreSQL 16으로 동작합니다. 거래는 사용자가 기록하고 리밸런싱은 조정안을 제시합니다. 증권사로 주문을 보내지 않습니다. 새 DB에는 보유 자산과 시세 이력이 비어 있습니다. 실습 테스트가 만든 데이터는 개발 로그인 계정에 남지 않습니다.

| 살펴볼 내용 | 시작 위치 |
| --- | --- |
| 거래 입력, 보유 자산, 투자 목표와 리밸런싱 | [애플리케이션 코드](src/main/java/com/portket/app) |
| HTTP 요청과 응답 | [OpenAPI 명세](docs/openapi.json) |
| 데이터 구조와 스키마 변경 | [Flyway 마이그레이션](src/main/resources/db/migration) |
| 종목 목록과 종가 처리 | [Spring Batch](src/main/java/com/portket/app/batch)와 [Python 수집기](collector/src/collector) |
| 동작 예시와 회귀 테스트 | [Java 테스트](src/test/java/com/portket)와 [Python 테스트](collector/tests) |

## 전체 테스트와 빌드

```sh
./scripts/verify-local.sh
```

격리된 PostgreSQL에 마이그레이션을 적용하고 Java 테스트와 JAR 빌드를 실행합니다. 기본 테스트에서도 앱의 API 문서를 정규화해 [저장된 OpenAPI 명세](docs/openapi.json)와 비교합니다. `./scripts/verify-local.sh --check-generated`를 실행하면 임시 복사본에서 jOOQ 코드와 OpenAPI 명세를 다시 생성해 저장된 파일과 대조합니다.

수집기 테스트에는 Python 3.11 이상이 필요합니다.

```sh
python3 -m venv .venv
.venv/bin/python -m pip install -e './collector[test]'
.venv/bin/python -m pytest -q collector/tests
```

## 로컬에서 API 실행하기

Docker Compose와 curl이 필요합니다. 저장소 루트에서 Bash를 열고, 로컬 실습용 DB와 가상 데이터만 사용하세요. 5432와 8080 포트가 비어 있어야 합니다. 이전 실습 DB가 있다면 [기존 DB 안내](#기존-로컬-db를-이어서-쓸-때)를 먼저 확인하세요.

첫 실행에서만 `.env`를 만듭니다. 다시 실행할 때는 같은 폴더와 파일을 사용하세요. 아래 명령은 `.env`의 세 설정만 읽고 서브셸이 끝나면 원래 셸 환경으로 돌아갑니다.

```bash
(
  set -eu
  umask 077
  if [ ! -e .env ]; then
    db_password=$(openssl rand -hex 24)
    jwt_secret=$(openssl rand -hex 48)
    (set -C
     printf 'DB_USERNAME=portket\nDB_PASSWORD=%s\nJWT_SECRET=%s\n' \
       "$db_password" "$jwt_secret" > .env)
  fi
  unset DB_USERNAME DB_PASSWORD JWT_SECRET
  while IFS='=' read -r key value; do
    case "$key" in
      DB_USERNAME|DB_PASSWORD|JWT_SECRET) export "$key=$value" ;;
    esac
  done < .env
  : "${DB_USERNAME:?}" "${DB_PASSWORD:?}" "${JWT_SECRET:?}"
  docker compose up -d --wait db
  export SPRING_PROFILES_ACTIVE=dev SERVER_ADDRESS=127.0.0.1 SERVER_PORT=8080
  export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/portket
  SPRING_DATASOURCE_USERNAME=$DB_USERNAME
  SPRING_DATASOURCE_PASSWORD=$DB_PASSWORD
  export SPRING_DATASOURCE_USERNAME SPRING_DATASOURCE_PASSWORD
  ./gradlew --no-daemon bootRun
)
```

앱이 뜨면 다른 터미널에서 상태 확인, 개발용 로그인, 사용자 조회, 로그아웃을 순서대로 실행합니다. 상태는 `UP`이고 조회 결과에는 실습 계정이 표시됩니다. 쿠키는 명령이 끝나면 삭제합니다.

```bash
(
  set -eu
  base=http://127.0.0.1:8080
  cookie_file=$(mktemp)
  trap 'rm -f "$cookie_file"' EXIT
  curl -fsS "$base/actuator/health"
  curl -fsS -o /dev/null -c "$cookie_file" -X POST "$base/api/auth/dev-login"
  curl -fsS -b "$cookie_file" "$base/api/users/me"
  curl -fsS -o /dev/null -b "$cookie_file" -X POST "$base/api/auth/logout"
)
```

[Swagger UI](http://127.0.0.1:8080/swagger-ui.html)에서 요청과 응답 형식을 살펴볼 수 있습니다. 개발용 로그인은 `dev` 프로필에서만 제공됩니다. 기본 설정에서는 예약 수집과 자동 배치가 꺼져 있습니다. 외부 시세 조회나 종목 수집을 직접 실행하면 각 제공자의 네트워크와 이용 조건이 적용됩니다.

종료할 때는 앱을 실행한 터미널에서 Ctrl+C를 누르고 `docker compose down`을 실행합니다. DB 볼륨은 유지됩니다. `.env`와 실제 자료는 커밋하지 마세요.

## 스키마와 API 변경

### 기존 로컬 DB를 이어서 쓸 때

새 DB나 Flyway 검증을 이미 통과한 DB는 별도 조치가 필요 없습니다. 기존 DB에서 V1의 첫 주석이 달라져 체크섬 검증에 실패했다면 다음 순서로 확인하세요.

1. 앱을 멈추고 원본 DB를 백업한 뒤 다른 로컬 DB에 복원합니다.
2. V1의 이전 파일과 현재 파일을 비교하고, 복원한 사본에 같은 마이그레이션 경로로 `flyway validate`를 실행합니다. 첫 주석 외에 파일 차이가 없고 V1 체크섬 오류만 나와야 합니다. 파일을 확인할 수 없거나 다른 차이·오류가 있으면 원본을 보존하고 새 DB에서 실습하세요.
3. **복원한 사본에서만** `flyway repair`를 실행합니다. 다시 `flyway validate`를 통과하고 앱에서 거래와 잔고가 일치하는지 확인한 뒤 검증한 사본을 사용합니다.

### 생성물 갱신

비어 있는 별도의 로컬 검증 DB에 Flyway 마이그레이션을 적용한 뒤 생성물을 갱신합니다. jOOQ는 `JOOQ_JDBC_URL`, `DB_USERNAME`, `DB_PASSWORD`를 읽습니다. OpenAPI 통합 테스트에는 해당 DB의 `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`를 지정합니다.

```sh
./gradlew generateJooq -PjooqGenerate=true
WRITE_OPENAPI=true ./gradlew test --tests '*OpenApiSpecExport*' --rerun-tasks
```
