"""__main__.py 진입점 동작 테스트.

- argparse 거부 경로 (exit 2)
- 스냅샷 라벨 stale date 경고
- silent-success 방지 (KRX_MIN_ROWS 미만 시 exit 1)
- 정상 경로 (충분한 row 수 → exit 0)
"""
from __future__ import annotations

import logging
from datetime import date
from typing import Iterator, Mapping, Any

import pytest

from collector.__main__ import (
    KRX_MIN_ROWS,
    KRX_TZ,
    STALE_DATE_WARN_DAYS,
    US_MIN_ROWS,
    _today_kst,
    _warn_if_stale_date,
    main,
)


def _fake_krx_rows(n: int) -> Iterator[Mapping[str, Any]]:
    """KRX provider 를 대체할 fake — 결정론적 N 건 row 발생."""
    for i in range(n):
        yield {"Code": f"{i:06d}", "Name": f"종목{i}", "ISU_CD": f"KR7{i:09d}"}


def _fake_us_rows(n: int) -> Iterator[Mapping[str, Any]]:
    """미국 provider 를 대체할 fake — 결정론적 N 건 row 발생.

    fdr 의 미국 StockListing 컬럼명(Symbol/Name)을 모사. 단축코드는 알파벳 풀에서
    sweeping 으로 생성 — N 이 26 을 넘어가도 충돌 없이 unique 보장.
    """
    for i in range(n):
        # 0 -> AAAA, 1 -> AAAB, ... — 4글자 base26-like 단축코드.
        yield {"Symbol": f"S{i:04d}", "Name": f"Company {i}"}


class TestStaleDate경고:
    def test_오늘_과_가까운_날짜는_경고_없음(self, caplog):
        with caplog.at_level(logging.WARNING, logger="collector"):
            _warn_if_stale_date(date.today().isoformat(), today=date.today())

        assert not any("differs from today" in r.message for r in caplog.records)

    def test_경계값_정확히_threshold_일은_경고_없음(self, caplog):
        # 경계값: STALE_DATE_WARN_DAYS 일 정확히는 경고 X (>드리프트만 경고)
        today = date(2026, 5, 12)
        from datetime import timedelta
        edge = (today - timedelta(days=STALE_DATE_WARN_DAYS)).isoformat()

        with caplog.at_level(logging.WARNING, logger="collector"):
            _warn_if_stale_date(edge, today=today)

        assert not any("differs from today" in r.message for r in caplog.records)

    def test_threshold_초과시_경고_로그(self, caplog):
        today = date(2026, 5, 12)
        from datetime import timedelta
        stale = (today - timedelta(days=STALE_DATE_WARN_DAYS + 1)).isoformat()

        with caplog.at_level(logging.WARNING, logger="collector"):
            _warn_if_stale_date(stale, today=today)

        msgs = [r.message for r in caplog.records]
        assert any("differs from today" in m for m in msgs), msgs


class TestKST_TZ:
    def test_KRX_TZ_는_Asia_Seoul(self):
        # 의미론 핀 — 실수로 UTC 등으로 바뀌면 즉시 빨갛게.
        assert str(KRX_TZ) == "Asia/Seoul"

    def test_today_kst_는_zoneinfo_기반_date_반환(self):
        # 실제 호출이 ZoneInfo 경로를 타며 ImportError/ZoneInfoNotFoundError 가 안 남는지.
        # 슬림 이미지에 tzdata 가 없으면 여기서 깨지므로 의존성 안전망의 회귀 가드.
        result = _today_kst()
        assert isinstance(result, date)


class TestMain_종료코드:
    def test_잘못된_date_형식은_exit_2(self):
        rc = main(["--market", "KRX", "--date", "not-a-date"])
        assert rc == 2

    def test_KRX_충분한_행수는_exit_0(self, monkeypatch, capsys):
        from collector.providers import krx as krx_module

        monkeypatch.setattr(krx_module, "fetch_krx", lambda: _fake_krx_rows(KRX_MIN_ROWS + 1))

        rc = main(["--market", "KRX", "--date", "2026-05-12"])

        out_lines = [ln for ln in capsys.readouterr().out.split("\n") if ln]
        assert rc == 0
        assert len(out_lines) == KRX_MIN_ROWS + 1

    def test_KRX_빈_결과는_silent_success_금지_exit_1(self, monkeypatch, capsys):
        from collector.providers import krx as krx_module

        monkeypatch.setattr(krx_module, "fetch_krx", lambda: _fake_krx_rows(0))

        rc = main(["--market", "KRX", "--date", "2026-05-12"])

        assert rc == 1

    def test_KRX_threshold_미만은_silent_success_금지_exit_1(self, monkeypatch):
        from collector.providers import krx as krx_module

        monkeypatch.setattr(krx_module, "fetch_krx", lambda: _fake_krx_rows(KRX_MIN_ROWS - 1))

        rc = main(["--market", "KRX", "--date", "2026-05-12"])

        assert rc == 1

    def test_KRX_경계값_정확히_threshold_는_exit_0(self, monkeypatch):
        from collector.providers import krx as krx_module

        monkeypatch.setattr(krx_module, "fetch_krx", lambda: _fake_krx_rows(KRX_MIN_ROWS))

        rc = main(["--market", "KRX", "--date", "2026-05-12"])

        assert rc == 0

    def test_provider_예외는_exit_1(self, monkeypatch):
        from collector.providers import krx as krx_module

        def _boom():
            raise RuntimeError("simulated KRX outage")
            yield  # generator 신호용 — 도달 X

        monkeypatch.setattr(krx_module, "fetch_krx", _boom)

        rc = main(["--market", "KRX", "--date", "2026-05-12"])

        assert rc == 1


class TestMain_미국시장:
    def test_미국_시장_인자가_argparse_에_의해_인식된다(self, monkeypatch):
        from collector.providers import us as us_module

        monkeypatch.setitem(US_MIN_ROWS, "NASDAQ", 1)
        monkeypatch.setattr(us_module, "fetch_us", lambda market: _fake_us_rows(10))

        rc = main(["--market", "NASDAQ", "--date", "2026-05-26"])

        assert rc == 0

    def test_NYSE_AMEX_도_동일한_경로로_인식된다(self, monkeypatch):
        from collector.providers import us as us_module

        monkeypatch.setattr(us_module, "fetch_us", lambda market: _fake_us_rows(5))

        for market in ("NYSE", "AMEX"):
            monkeypatch.setitem(US_MIN_ROWS, market, 1)
            rc = main(["--market", market, "--date", "2026-05-26"])
            assert rc == 0, market

    def test_미국_sanity_임계_미설정시_exit_2(self, monkeypatch):
        from collector.providers import us as us_module

        # 실제로 fetch 가 호출되지 않아야 함. 호출되면 보강 로직이 깨진 것.
        called: list[str] = []

        def _should_not_be_called(market: str):
            called.append(market)
            return iter([])

        monkeypatch.setattr(us_module, "fetch_us", _should_not_be_called)
        # default 값(None)을 명시적으로 다시 None 으로 박아 — 다른 테스트의 setitem 잔재 방지.
        monkeypatch.setitem(US_MIN_ROWS, "NASDAQ", None)

        rc = main(["--market", "NASDAQ", "--date", "2026-05-26"])

        assert rc == 2
        assert called == [], "fetch_us must not be called when threshold is unset"

    def test_미국_sanity_임계_미달은_silent_success_금지_exit_1(self, monkeypatch):
        from collector.providers import us as us_module

        monkeypatch.setitem(US_MIN_ROWS, "NASDAQ", 100)
        monkeypatch.setattr(us_module, "fetch_us", lambda market: _fake_us_rows(50))

        rc = main(["--market", "NASDAQ", "--date", "2026-05-26"])

        assert rc == 1

    def test_미국_빈_결과는_silent_success_금지_exit_1(self, monkeypatch):
        from collector.providers import us as us_module

        monkeypatch.setitem(US_MIN_ROWS, "NASDAQ", 1)
        monkeypatch.setattr(us_module, "fetch_us", lambda market: _fake_us_rows(0))

        rc = main(["--market", "NASDAQ", "--date", "2026-05-26"])

        assert rc == 1

    def test_미국_경계값_정확히_threshold_는_exit_0(self, monkeypatch):
        from collector.providers import us as us_module

        monkeypatch.setitem(US_MIN_ROWS, "NASDAQ", 10)
        monkeypatch.setattr(us_module, "fetch_us", lambda market: _fake_us_rows(10))

        rc = main(["--market", "NASDAQ", "--date", "2026-05-26"])

        assert rc == 0

    def test_미국_provider_예외는_exit_1(self, monkeypatch):
        from collector.providers import us as us_module

        def _boom(market: str):
            raise RuntimeError("simulated US outage")
            yield  # 도달 X

        monkeypatch.setitem(US_MIN_ROWS, "NASDAQ", 1)
        monkeypatch.setattr(us_module, "fetch_us", _boom)

        rc = main(["--market", "NASDAQ", "--date", "2026-05-26"])

        assert rc == 1

    def test_미국_시장_emit_의_source_가_거래소_단위로_박힌다(self, monkeypatch, capsys):
        import json
        from collector.providers import us as us_module

        monkeypatch.setitem(US_MIN_ROWS, "NYSE", 1)
        monkeypatch.setattr(us_module, "fetch_us", lambda market: _fake_us_rows(3))

        rc = main(["--market", "NYSE", "--date", "2026-05-26"])

        out_lines = [ln for ln in capsys.readouterr().out.split("\n") if ln]
        assert rc == 0
        assert len(out_lines) == 3
        for line in out_lines:
            record = json.loads(line)
            assert record["source"] == "NYSE"
            assert record["currency"] == "USD"

    def test_잘못된_시장_문자열은_argparse_가_exit_2(self):
        # 미국 시장 추가 후에도 임의 문자열(FOO)은 여전히 거부되는지 확인.
        with pytest.raises(SystemExit) as exc:
            main(["--market", "FOO", "--date", "2026-05-26"])
        assert exc.value.code == 2
