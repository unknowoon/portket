"""collector CLI entrypoint.

usage: python -m collector --market=KRX --date=YYYY-MM-DD

설계: argparse → provider.fetch → normalize → emit.
부수효과는 provider(fetch) 와 emit(stdout) 두 곳에만 모인다.

**스냅샷 의미론**: fdr 는 *현재 시점* 의 KRX 상장 종목을 돌려준다. ``--date`` 는
"이 스냅샷에 부여하는 라벨" 이지 "이 날짜의 과거 데이터" 를 뜻하지 않는다.
같은 ``--date`` 입력 = 같은 *라벨* 보장 (idempotent label).
같은 *데이터* 보장은 시간 흐름에 따라 약해진다 — 라벨이 오늘과 너무 멀면 경고.
"""
from __future__ import annotations

import argparse
import logging
import sys
from datetime import date, datetime
from zoneinfo import ZoneInfo

from .emit import emit_jsonlines
from .normalize import normalize_krx, normalize_us
from .providers import krx, us

log = logging.getLogger("collector")

KRX_MIN_ROWS = 500

US_MIN_ROWS: dict[str, int | None] = {
    "NASDAQ": 3501,
    "NYSE": 2489,
    "AMEX": 285,
}

# --date 가 오늘과 이만큼 떨어지면 경고. fdr 스냅샷 의미론 환기용.
STALE_DATE_WARN_DAYS = 7

KRX_TZ = ZoneInfo("Asia/Seoul")


def _parse_args(argv: list[str]) -> argparse.Namespace:
    p = argparse.ArgumentParser(prog="collector", description="종목 카탈로그 수집기")
    p.add_argument(
        "--market",
        required=True,
        choices=["KRX", "NASDAQ", "NYSE", "AMEX"],
        help="수집 시장",
    )
    p.add_argument(
        "--date",
        required=True,
        help="기준일자 YYYY-MM-DD. fdr 스냅샷에 부여하는 라벨 (멱등성 키).",
    )
    return p.parse_args(argv)


def _setup_logging() -> None:
    # stderr 로만 로그. stdout 은 데이터 채널이므로 오염 금지 (Pipes & Filters).
    logging.basicConfig(
        level=logging.INFO,
        stream=sys.stderr,
        format="%(asctime)s %(levelname)s %(name)s %(message)s",
    )


def _today_kst() -> date:
    """Asia/Seoul 의 오늘. container OS TZ 와 무관한 결정론적 의미."""
    return datetime.now(KRX_TZ).date()


def _warn_if_stale_date(biz_date: str, *, today: date | None = None) -> None:
    """``--date`` 가 KST 오늘 ± STALE_DATE_WARN_DAYS 밖이면 경고 로그. 실패는 아님."""
    requested = date.fromisoformat(biz_date)
    now = today if today is not None else _today_kst()
    drift = abs((requested - now).days)
    if drift > STALE_DATE_WARN_DAYS:
        log.warning(
            "--date=%s differs from today KST (%s) by %d days. "
            "Output is CURRENT snapshot labeled with --date, not historical data.",
            biz_date, now.isoformat(), drift,
        )


def main(argv: list[str] | None = None) -> int:
    _setup_logging()
    args = _parse_args(argv if argv is not None else sys.argv[1:])

    try:
        date.fromisoformat(args.date)
    except ValueError:
        log.error("invalid --date (must be YYYY-MM-DD)")
        return 2

    _warn_if_stale_date(args.date)
    log.info("collect start market=%s date=%s", args.market, args.date)

    threshold: int
    if args.market == "KRX":
        threshold = KRX_MIN_ROWS
    else:  # US 거래소 셋
        us_threshold = US_MIN_ROWS.get(args.market)
        if us_threshold is None:
            log.error(
                "%s sanity threshold not set. Measure the expected row count and "
                "update US_MIN_ROWS in collector/src/collector/__main__.py.",
                args.market,
            )
            return 2
        threshold = us_threshold

    try:
        if args.market == "KRX":
            raw = krx.fetch_krx()
            records = (normalize_krx(row, args.date) for row in raw)
        else:
            raw = us.fetch_us(args.market)
            records = (normalize_us(row, args.date, args.market) for row in raw)
        count = emit_jsonlines(records)
    except Exception:
        log.error("collect failed market=%s date=%s", args.market, args.date)
        return 1

    # silent-success 방지 — 빈/부분 스크래핑은 ERROR 로 승격.
    # 부분 데이터가 stdout 으로 흘러나간 상태이지만, 하류 inbox 머지는 같은
    # (source, biz_date, ticker) 키로 idempotent 이므로 다음 RERUN 이 자연 보정.
    if count < threshold:
        log.error(
            "%s returned %d rows (< sanity threshold %d). "
            "Suspected scraping breakage or empty market data. Marking job as ERROR.",
            args.market, count, threshold,
        )
        return 1

    log.info("collect end market=%s date=%s count=%d", args.market, args.date, count)
    return 0


if __name__ == "__main__":
    sys.exit(main())
