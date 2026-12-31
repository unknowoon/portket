"""KRX provider — FinanceDataReader 의 ``StockListing("KRX")`` 호출.

IO 경계 모듈. 외부 네트워크 호출이 일어나는 유일한 지점.
"""
from __future__ import annotations

import logging
from typing import Any, Iterator, Mapping

log = logging.getLogger(__name__)


def fetch_krx() -> Iterator[Mapping[str, Any]]:
    """KRX 전체 상장 종목 마스터를 fdr 로 fetch.

    Yields:
        row dict — fdr DataFrame 의 한 행을 dict 로 변환한 것.
        NaN 값은 ``None`` 으로 정규화.
    """
    # 지연 import — pandas / fdr 의 import 시간을 단위 테스트에서 부담시키지 않는다.
    import FinanceDataReader as fdr
    import pandas as pd

    log.info("krx fetch start")
    df: pd.DataFrame = fdr.StockListing("KRX")
    log.info("krx fetch end rows=%d", len(df))

    for _, row in df.iterrows():
        yield {k: (None if pd.isna(v) else v) for k, v in row.to_dict().items()}
