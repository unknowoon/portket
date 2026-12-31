package com.portket.app.batch.instrument;

import java.nio.file.Path;

/**
 * 수집 산출 파일 경로 규칙.
 *
 * <p>시장·기준일만으로 결정되므로 수집 스텝과 적재 스텝이 각자 계산해도 같은 파일을 가리킨다.
 * 스텝 사이에 경로를 실어 나르지 않아, 같은 회차를 재시작할 때 앞 스텝의 실행 컨텍스트가
 * 남아 있는지에 의존하지 않는다.
 */
public final class CatalogFilePath {

    private CatalogFilePath() {
    }

    public static Path resolve(String workDir, String market, String bizDate) {
        return Path.of(workDir, "instrument-catalog", "%s-%s.jsonl".formatted(market, bizDate));
    }
}
