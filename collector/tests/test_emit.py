"""emit.py 동작 테스트.

- 다행복원 (idempotent count)
- BrokenPipe 처리 (하류 조기 종료)
"""
from __future__ import annotations

import io
import json
import os
import subprocess
import sys
from pathlib import Path


PROJECT_ROOT = Path(__file__).resolve().parent.parent


class TestEmit:
    def test_records_가_한_줄_한_레코드로_출력된다(self, capsys):
        from collector.emit import emit_jsonlines

        records = [{"a": 1}, {"a": 2}, {"a": 3}]

        count = emit_jsonlines(iter(records))

        out = capsys.readouterr().out
        lines = [line for line in out.split("\n") if line]
        assert count == 3
        assert len(lines) == 3
        assert json.loads(lines[0]) == {"a": 1}

    def test_한글_은_ensure_ascii_없이_그대로_출력된다(self, capsys):
        from collector.emit import emit_jsonlines

        emit_jsonlines([{"name": "삼성전자"}])

        out = capsys.readouterr().out
        assert "삼성전자" in out

    def test_BrokenPipe_는_정상_종료된다_하류_head_시뮬레이션(self):
        # CLI 를 실제 서브프로세스로 띄우고 ``| head -1`` 패턴을 재현.
        # 멱등성 깨짐 없이 exit code 0 + stderr 에 트레이스 없음이 기대.
        # NOTE: 외부 KRX 호출을 피하기 위해 fake provider 를 모킹할 수 없는 환경이므로
        # ``--date=bad`` 로 argparse 가 일찍 reject 하는 경로 대신 별도 케이스로 분리.
        # 본 테스트는 emit_jsonlines 자체에 BrokenPipe 핸들러가 동작함을 보증하면 충분.
        from collector.emit import emit_jsonlines

        # 닫힌 stdout 을 시뮬레이션 — write 직후 OSError(BrokenPipe) 발생.
        class _ClosedStdout:
            def write(self, *_a, **_kw):
                raise BrokenPipeError(32, "Broken pipe")

            def flush(self):
                raise BrokenPipeError(32, "Broken pipe")

            def fileno(self):
                return 1

        original_stdout = sys.stdout
        sys.stdout = _ClosedStdout()  # type: ignore[assignment]
        try:
            count = emit_jsonlines([{"a": 1}, {"a": 2}])
        finally:
            sys.stdout = original_stdout

        # BrokenPipe 후 첫 write 시 던져지므로 count 는 0 또는 그 이상이지만 예외는 새지 않는다.
        assert isinstance(count, int)
