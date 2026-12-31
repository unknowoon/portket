"""US provider — FinanceDataReader 의 ``StockListing("NASDAQ"|"NYSE"|"AMEX")`` 호출.

IO 경계 모듈. 외부 네트워크 호출이 일어나는 유일한 지점.
KRX provider 와 동형 — fdr 라이브러리만 공유하고 코드 경로는 분리.
"""
from __future__ import annotations

import logging
from typing import Any, Iterator, Mapping

log = logging.getLogger(__name__)

US_MARKETS: tuple[str, ...] = ("NASDAQ", "NYSE", "AMEX")


def fetch_us(market: str) -> Iterator[Mapping[str, Any]]:
    """미국 거래소(NASDAQ/NYSE/AMEX) 상장 종목 마스터를 fdr 로 fetch.

    Args:
        market: ``NASDAQ`` | ``NYSE`` | ``AMEX`` — fdr ``StockListing`` 인자 그대로.

    Yields:
        row dict — fdr DataFrame 의 한 행을 dict 로 변환한 것.
        NaN 값은 ``None`` 으로 정규화.

    Raises:
        ValueError: ``market`` 이 US_MARKETS 셋 외 값일 때.
    """
    if market not in US_MARKETS:
        raise ValueError(
            f"unsupported US market: {market!r} (expected one of {US_MARKETS})"
        )

    import FinanceDataReader as fdr
    import pandas as pd

    log.info("us fetch start market=%s", market)
    df: pd.DataFrame = fdr.StockListing(market)
    log.info("us fetch end market=%s rows=%d", market, len(df))

    for _, row in df.iterrows():
        yield {k: (None if pd.isna(v) else v) for k, v in row.to_dict().items()}
