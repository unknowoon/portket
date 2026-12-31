package com.portket.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * 회귀 잠금 — DB 스키마는 오직 Flyway만 변경.
 * 어떤 application*.yml 에서도 spring.jpa.hibernate.ddl-auto 가 'none'/'validate' 외 값으로
 * 설정되면 Flyway 와 충돌하여 운영 스키마 손상 위험. 누군가 dev/test 에 'update' 추가해도
 * 본 테스트가 막는다.
 */
@DisplayName("YAML 정책 회귀 잠금 — ddl-auto")
class YamlSchemaPolicyTest {

    private static final Set<String> ALLOWED_DDL_AUTO = Set.of("none", "validate");

    private static final List<Path> YAML_FILES = List.of(
            Paths.get("src/main/resources/application.yml"),
            Paths.get("src/main/resources/application-dev.yml"),
            Paths.get("src/main/resources/application-prod.yml"),
            Paths.get("src/test/resources/application-test.yml")
            // oauth-{env}.yml 은 spring.jpa 블록 없음 — scan 제외
    );

    @Test
    @DisplayName("모든 application*.yml 의 ddl-auto 는 none/validate 만 허용")
    void allYmlFiles_ddlAutoIsNoneOrValidate() throws Exception {
        for (Path path : YAML_FILES) {
            if (!Files.exists(path)) {
                fail("정책 검사 대상 yml 누락: " + path + " — 파일이 옮겨졌으면 본 테스트 YAML_FILES 갱신 필요");
            }
            Object ddlAuto = readNested(path, "spring", "jpa", "hibernate", "ddl-auto");
            if (ddlAuto == null) {
                continue; // 키 미정의 = Spring Boot 기본값 사용 (정책 위반 아님)
            }
            assertThat(ddlAuto.toString())
                    .as("%s 의 ddl-auto 값이 정책 위반 (Flyway 와 충돌 위험)", path)
                    .isIn(ALLOWED_DDL_AUTO);
        }
    }

    @Test
    @DisplayName("dev/prod/test yml 은 price.scheduler.enabled 를 명시해야 함 (matchIfMissing 우회 방지)")
    void envYmlFiles_priceSchedulerEnabledExplicit() throws Exception {
        List<Path> envYmlFiles = List.of(
                Paths.get("src/main/resources/application-dev.yml"),
                Paths.get("src/main/resources/application-prod.yml"),
                Paths.get("src/test/resources/application-test.yml")
        );
        for (Path path : envYmlFiles) {
            if (!Files.exists(path)) continue;
            Object enabled = readNested(path, "price", "scheduler", "enabled");
            assertThat(enabled)
                    .as("%s 가 price.scheduler.enabled 를 명시하지 않음 — matchIfMissing=true 로 자동 활성될 위험", path)
                    .isNotNull();
        }
    }

    @SuppressWarnings("unchecked")
    private static Object readNested(Path path, String... keys) throws Exception {
        Yaml yaml = new Yaml();
        try (InputStream is = Files.newInputStream(path)) {
            Object current = yaml.load(is);
            for (String key : keys) {
                if (!(current instanceof Map<?, ?> map)) {
                    return null;
                }
                current = ((Map<String, Object>) map).get(key);
                if (current == null) {
                    return null;
                }
            }
            return current;
        }
    }
}
