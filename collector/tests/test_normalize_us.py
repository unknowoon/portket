"""normalize_us 단위 테스트 — 순수 함수라 mocking 불필요 (Functional Core).

KRX 정규화 테스트 패턴(test_normalize.py)을 그대로 따른다. 미국 listing 의
컬럼명(Symbol/Name 기본 가정 + Code fallback)을 명시적으로 핀.
"""
from __future__ import annotations

import pytest

from collector.normalize import SCHEMA_KEYS, normalize_us


class TestUS정규화:
    def test_핵심_필드가_통일_스키마로_매핑된다(self):
        row = {"Symbol": "AAPL", "Name": "Apple Inc."}

        out = normalize_us(row, "2026-05-26", "NASDAQ")

        assert out["source"] == "NASDAQ"
        assert out["biz_date"] == "2026-05-26"
        assert out["ticker"] == "AAPL"
        assert out["name"] == "Apple Inc."
        assert out["currency"] == "USD"
        # 미국 listing 은 보통 ISIN 미제공 — None 으로 떨어진다.
        assert out["isin"] is None

    def test_통화는_시장과_무관하게_항상_USD_상수다(self):
        # NASDAQ/NYSE/AMEX 어느 거래소든 currency 는 USD 로 고정.
        for market in ("NASDAQ", "NYSE", "AMEX"):
            row = {"Symbol": "ANY", "Name": "Any Co."}
            out = normalize_us(row, "2026-05-26", market)
            assert out["currency"] == "USD", market

    def test_source_필드는_거래소_단위로_박힌다(self):
        for market in ("NASDAQ", "NYSE", "AMEX"):
            row = {"Symbol": "ANY", "Name": "Any Co."}
            out = normalize_us(row, "2026-05-26", market)
            assert out["source"] == market

    def test_빈_단축코드_행은_KeyError_로_거부된다(self):
        # Symbol 이 빈 문자열인 행은 silent 통과를 막기 위해 거부.
        with pytest.raises(KeyError):
            normalize_us({"Symbol": "", "Name": "Apple Inc."}, "2026-05-26", "NASDAQ")

    def test_단축코드_필드_누락은_KeyError(self):
        with pytest.raises(KeyError):
            normalize_us({"Name": "Apple Inc."}, "2026-05-26", "NASDAQ")

    def test_이름_누락은_KeyError(self):
        with pytest.raises(KeyError):
            normalize_us({"Symbol": "AAPL"}, "2026-05-26", "NASDAQ")

    def test_Code_컬럼명_fallback_도_허용된다(self):
        # fdr 의 버전 차이에 의해 Symbol 대신 Code 로 단축코드가 노출되는 경우 호환.
        row = {"Code": "AAPL", "Name": "Apple Inc."}

        out = normalize_us(row, "2026-05-26", "NASDAQ")

        assert out["ticker"] == "AAPL"

    def test_Symbol_이_있으면_Code_보다_우선한다(self):
        # 동시에 있을 경우 Symbol 이 더 일반적인 미국 listing 표기.
        row = {"Symbol": "AAPL", "Code": "OLD", "Name": "Apple Inc."}

        out = normalize_us(row, "2026-05-26", "NASDAQ")

        assert out["ticker"] == "AAPL"

    def test_ISIN_제공시_보존된다(self):
        row = {"Symbol": "AAPL", "Name": "Apple Inc.", "ISIN": "US0378331005"}

        out = normalize_us(row, "2026-05-26", "NASDAQ")

        assert out["isin"] == "US0378331005"

    def test_ISIN_빈_문자열은_None_으로_정규화된다(self):
        row = {"Symbol": "AAPL", "Name": "Apple Inc.", "ISIN": ""}

        out = normalize_us(row, "2026-05-26", "NASDAQ")

        assert out["isin"] is None

    def test_원본_raw_가_손실_없이_보존된다_ELT_원칙(self):
        row = {
            "Symbol": "AAPL",
            "Name": "Apple Inc.",
            "IPOyear": 1980,
            "Sector": "Technology",
        }

        out = normalize_us(row, "2026-05-26", "NASDAQ")

        assert out["raw"] == row
        # raw 는 input 과 독립된 복사본이어야 한다 (외부 변경에 영향받지 않음)
        row["Symbol"] = "DUMMY"
        assert out["raw"]["Symbol"] == "AAPL"

    def test_모든_스키마_키가_출력에_존재한다(self):
        row = {"Symbol": "AAPL", "Name": "Apple Inc."}

        out = normalize_us(row, "2026-05-26", "NASDAQ")

        for key in SCHEMA_KEYS:
            assert key in out, f"missing key: {key}"

    def test_같은_입력은_같은_출력_멱등성(self):
        row = {"Symbol": "AAPL", "Name": "Apple Inc."}

        first = normalize_us(row, "2026-05-26", "NASDAQ")
        second = normalize_us(row, "2026-05-26", "NASDAQ")

        assert first == second

    def test_BRK_B_같은_점_포함_단축코드도_그대로_보존된다(self):
        row = {"Symbol": "BRK.B", "Name": "Berkshire Hathaway Inc. Class B"}

        out = normalize_us(row, "2026-05-26", "NYSE")

        assert out["ticker"] == "BRK.B"
