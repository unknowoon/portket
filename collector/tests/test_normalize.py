"""normalize.py 단위 테스트 — 순수 함수라 mocking 불필요 (Functional Core)."""
from __future__ import annotations

import pytest

from collector.normalize import SCHEMA_KEYS, normalize_krx


class TestKRX정규화:
    def test_핵심_필드가_통일_스키마로_매핑된다(self):
        row = {"Code": "005930", "Name": "삼성전자", "ISIN": "KR7005930003"}

        out = normalize_krx(row, "2026-05-12")

        assert out["source"] == "KRX"
        assert out["biz_date"] == "2026-05-12"
        assert out["ticker"] == "005930"
        assert out["name"] == "삼성전자"
        assert out["currency"] == "KRW"
        assert out["isin"] == "KR7005930003"

    def test_ISIN_누락은_None_으로_허용된다(self):
        row = {"Code": "005930", "Name": "삼성전자"}

        out = normalize_krx(row, "2026-05-12")

        assert out["isin"] is None

    def test_ISIN_빈_문자열은_None_으로_정규화된다(self):
        row = {"Code": "005930", "Name": "삼성전자", "ISIN": ""}

        out = normalize_krx(row, "2026-05-12")

        assert out["isin"] is None

    def test_ISU_CD_키가_ISIN_보다_우선한다_fdr_0_9_110_호환(self):
        # fdr 0.9.110 은 ISIN 을 ``ISU_CD`` 로 키로 둔다. 양쪽이 동시에 있을 경우
        # ISU_CD 가 더 신선한 소스이므로 우선.
        row = {"Code": "005930", "Name": "삼성전자", "ISU_CD": "KR7005930003", "ISIN": "OLD"}

        out = normalize_krx(row, "2026-05-12")

        assert out["isin"] == "KR7005930003"

    def test_ISU_CD_단독_제공시에도_isin_으로_매핑된다(self):
        row = {"Code": "005930", "Name": "삼성전자", "ISU_CD": "KR7005930003"}

        out = normalize_krx(row, "2026-05-12")

        assert out["isin"] == "KR7005930003"

    def test_ISIN_단독_제공시_하위호환_매핑(self):
        # 과거 fdr (0.9.96) 호환 — ISIN 키만 있는 경우.
        row = {"Code": "005930", "Name": "삼성전자", "ISIN": "KR7005930003"}

        out = normalize_krx(row, "2026-05-12")

        assert out["isin"] == "KR7005930003"

    def test_Code_누락_시_KeyError(self):
        with pytest.raises(KeyError, match="Code"):
            normalize_krx({"Name": "삼성전자"}, "2026-05-12")

    def test_Name_누락_시_KeyError(self):
        with pytest.raises(KeyError, match="Name"):
            normalize_krx({"Code": "005930"}, "2026-05-12")

    def test_원본_raw_가_손실_없이_보존된다_ELT_원칙(self):
        row = {"Code": "005930", "Name": "삼성전자", "Market": "KOSPI", "Sector": "전기·전자"}

        out = normalize_krx(row, "2026-05-12")

        assert out["raw"] == row
        # raw 는 input 과 독립된 복사본이어야 한다 (외부 변경에 영향받지 않음)
        row["Code"] = "DUMMY"
        assert out["raw"]["Code"] == "005930"

    def test_모든_스키마_키가_출력에_존재한다(self):
        row = {"Code": "005930", "Name": "삼성전자"}

        out = normalize_krx(row, "2026-05-12")

        for key in SCHEMA_KEYS:
            assert key in out, f"missing key: {key}"

    def test_같은_입력은_같은_출력_멱등성(self):
        row = {"Code": "005930", "Name": "삼성전자"}

        first = normalize_krx(row, "2026-05-12")
        second = normalize_krx(row, "2026-05-12")

        assert first == second
