#!/usr/bin/env bash
# Test against a disposable PostgreSQL server bound only to loopback.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
if [[ $# -gt 1 || ( $# -eq 1 && "$1" != --check-generated && "$1" != --tutorial ) ]]; then
    echo "Usage: $0 [--tutorial | --check-generated]" >&2
    exit 2
fi
cid=
generated=
cleanup() {
    if [[ -n "$generated" ]]; then rm -rf -- "$generated"; fi
    if [[ -n "$cid" ]]; then docker rm -f "$cid" >/dev/null 2>&1 || true; fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
export SPRING_DATASOURCE_USERNAME=portket_test
SPRING_DATASOURCE_PASSWORD="$(openssl rand -hex 20)"
export SPRING_DATASOURCE_PASSWORD
cid=$(docker run --rm -d -e POSTGRES_USER="$SPRING_DATASOURCE_USERNAME" \
    -e POSTGRES_PASSWORD="$SPRING_DATASOURCE_PASSWORD" -e POSTGRES_DB=portket_test \
    -p 127.0.0.1::5432 --tmpfs /var/lib/postgresql/data:rw,nosuid,size=600m postgres:16-bookworm)
port=$(docker port "$cid" 5432/tcp | sed -n 's/^127\.0\.0\.1://p')
[[ "$port" =~ ^[0-9]+$ ]] || exit 1
for _ in {1..60}; do
    if docker exec "$cid" pg_isready -h 127.0.0.1 -U portket_test -d portket_test >/dev/null; then break; fi
    sleep 1
done
docker exec "$cid" pg_isready -h 127.0.0.1 -U portket_test -d portket_test
export SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:$port/portket_test"
export SPRING_PROFILES_ACTIVE=test SPRING_JPA_SHOW_SQL=false
export SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=3 SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=0
export APP_SCHEDULING_ENABLED=false PRICE_SCHEDULER_ENABLED=false PUBLIC_QUOTES_ENABLED=false
if [[ "${1:-}" == --tutorial ]]; then
    # Select cases by class and method so the package name can change.
    ./gradlew --no-daemon --max-workers=2 test --rerun-tasks \
        --tests '*TransactionReplayIntegrationTest.backdatedBuyReplaysChronologically' \
        --tests '*TransactionReplayIntegrationTest.sameDayUsesAscendingId' \
        --tests '*TransactionReplayIntegrationTest.historicalOversellRollsBackEveryWrite' \
        --tests '*TransactionReplayIntegrationTest.deletePreservesOtherPortfolioAndReplaysBalance' \
        --tests '*TransactionReplayIntegrationTest.unsafeDeleteChangesNothing' \
        --tests '*PortfolioSummaryIntegrationTest.summarizesHoldingsAcrossPortfolios' \
        --tests '*PortfolioSummaryIntegrationTest.usdAssetsConvertedToKrw_realRate1300' \
        --tests '*ValuationCompletenessTest.missingPriceBlocksTotalAndDecision' \
        --tests '*ValuationCompletenessTest.missingFxIsNotZero' \
        --tests '*ValuationCompletenessTest.zeroQuantityDoesNotMakeValuationIncomplete'
    echo "Tutorial report: build/reports/tests/test/index.html"
    exit 0
fi
./gradlew --no-daemon --max-workers=2 test bootJar --rerun-tasks

if [[ "${1:-}" == --check-generated ]]; then
    # Only generate in a separate copy. Never replace the checked-in sources or spec.
    generated=$(mktemp -d)
    cp -R build.gradle settings.gradle gradle gradlew src "$generated/"
    (
        cd "$generated"
        export JOOQ_JDBC_URL="$SPRING_DATASOURCE_URL" DB_USERNAME="$SPRING_DATASOURCE_USERNAME"
        export DB_PASSWORD="$SPRING_DATASOURCE_PASSWORD"
        ./gradlew --no-daemon --max-workers=2 generateJooq -PjooqGenerate=true
        WRITE_OPENAPI=true ./gradlew --no-daemon --max-workers=2 test --tests '*OpenApiSpecExport*' --rerun-tasks
    )
    diff -qr src/main/generated-jooq "$generated/src/main/generated-jooq"
    cmp docs/openapi.json "$generated/docs/openapi.json"
    echo "Generated jOOQ and OpenAPI match the source tree."
fi
