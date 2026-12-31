"""정규화 — 순수 함수 모듈 (Functional Core).

provider 가 fetch 한 raw row 를 통일 스키마로 변환한다.
IO 없음. 외부 의존성 없음. 같은 입력 → 같은 출력.
"""
from __future__ import annotations

from typing import Any, Mapping


SCHEMA_KEYS = ("source", "biz_date", "ticker", "name", "currency", "isin", "raw")


def _required(row: Mapping[str, Any], key: str) -> Any:
    value = row.get(key)
    if value is None or value == "":
        raise KeyError(f"required field missing: {key}")
    return value


def normalize_krx(row: Mapping[str, Any], biz_date: str) -> dict[str, Any]:
    """KRX fdr row 를 통일 스키마로 변환. 순수 함수.

    Args:
        row: ``fdr.StockListing("KRX")`` 한 행 (dict 변환 후)
        biz_date: ``YYYY-MM-DD`` 기준일자 (멱등성 키 일부)

    Returns:
        통일 스키마 dict — ``SCHEMA_KEYS`` 의 모든 키를 포함.

    Raises:
        KeyError: Code / Name 필드가 비어 있는 경우.
    """
    # fdr 0.9.110 은 ISIN 을 ``ISU_CD`` 키로 둔다 (이전 0.9.96 의 ``ISIN`` 과 다름).
    # 양쪽 키를 fallback 체인으로 시도 — fdr upgrade 시 안전.
    isin = row.get("ISU_CD") or row.get("ISIN") or None
    if isin == "":
        isin = None
    return {
        "source": "KRX",
        "biz_date": biz_date,
        "ticker": _required(row, "Code"),
        "name": _required(row, "Name"),
        "currency": "KRW",
        "isin": isin,
        # 원본 보존 (ELT) — 도메인 변환은 portket 가 raw 를 다시 본다.
        "raw": dict(row),
    }


def _first_present(row: Mapping[str, Any], keys: tuple[str, ...]) -> Any:
    """``keys`` 순서대로 row 에서 빈 값이 아닌 첫 값을 반환. 전부 없으면 마지막 키로 KeyError."""
    for k in keys:
        v = row.get(k)
        if v is not None and v != "":
            return v
    raise KeyError(f"required field missing: any of {keys}")


def normalize_us(row: Mapping[str, Any], biz_date: str, market: str) -> dict[str, Any]:
    """미국 거래소 fdr row 를 통일 스키마로 변환. 순수 함수.

    Args:
        row: ``fdr.StockListing("NASDAQ"|"NYSE"|"AMEX")`` 한 행 (dict 변환 후)
        biz_date: ``YYYY-MM-DD`` 기준일자 (KST 라벨, 멱등성 키 일부)
        market: ``"NASDAQ"`` | ``"NYSE"`` | ``"AMEX"`` — ``source`` 필드로 그대로 박힘.

    Returns:
        통일 스키마 dict — ``SCHEMA_KEYS`` 의 모든 키를 포함.

    Raises:
        KeyError: 단축코드(Symbol/Code) / 이름(Name) 필드가 비어 있는 경우.
    """
    # fdr 의 미국 StockListing 은 단축코드 컬럼명을 ``Symbol`` 로 두는 것이 일반적이나,
    # 라이브러리 버전에 따라 ``Code`` 가 추가될 가능성도 있어 fallback 체인으로 본다.
    # 빈 컬럼명/공백은 _first_present 가 KeyError 로 승격 — silent 통과 차단.
    ticker = _first_present(row, ("Symbol", "Code"))
    name = _first_present(row, ("Name",))
    # 미국 listing 은 보통 ISIN 을 제공하지 않음. 있으면 보존, 없으면 None.
    isin = row.get("ISIN") or row.get("ISU_CD") or None
    if isin == "":
        isin = None
    return {
        "source": market,
        "biz_date": biz_date,
        "ticker": ticker,
        "name": name,
        "currency": "USD",
        "isin": isin,
        # 원본 보존 (ELT) — portket staging.raw 가 다시 본다.
        "raw": dict(row),
    }
