"""emit — stdout JSON Lines 출력 (IO 경계).

Pipes & Filters 의 출력 어댑터. Spring Batch 가 ProcessBuilder 로 회수한다.
"""
from __future__ import annotations

import json
import sys
from typing import Any, Iterable, Mapping


def emit_jsonlines(records: Iterable[Mapping[str, Any]]) -> int:
    """records 를 stdout JSON Lines 로 출력. 한 row = 한 줄.

    BrokenPipeError 는 정상 종료로 취급 — ``... | head -N`` 같은 하류 조기 종료를
    오류로 볼 이유가 없다 (Unix Pipes & Filters 관행).

    Returns:
        출력한 row 수.
    """
    count = 0
    try:
        for r in records:
            sys.stdout.write(json.dumps(r, ensure_ascii=False, default=str))
            sys.stdout.write("\n")
            count += 1
        sys.stdout.flush()
    except BrokenPipeError:
        # 하류가 닫힘 — 인터프리터의 atexit flush 가 다시 BrokenPipe 를 던지지 않도록
        # stdout 을 /dev/null 로 교체. 안 그러면 종료 시 stderr 에 트레이스가 찍힌다.
        try:
            sys.stdout.flush()
        except BrokenPipeError:
            pass
        import os
        devnull = os.open(os.devnull, os.O_WRONLY)
        os.dup2(devnull, sys.stdout.fileno())
    return count
