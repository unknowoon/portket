package com.portket.integration;

import com.portket.util.OpenApiNormalizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DisplayName("OpenAPI 스펙 export 통합 테스트")
class OpenApiSpecExportIntegrationTest {

    private static final Path SPEC_PATH = Path.of("docs/openapi.json"); // 루트 기준

    @Autowired
    private MockMvc mockMvc;

    private String rawApiDocs() throws Exception {
        return mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("커밋된 docs/openapi.json 은 라이브 /v3/api-docs 정규화 결과와 일치한다")
    void committedSpecMatchesLiveExport() throws Exception {
        String normalized = OpenApiNormalizer.normalize(rawApiDocs());
        if (Boolean.parseBoolean(System.getenv().getOrDefault("WRITE_OPENAPI", "false"))) {
            Files.createDirectories(SPEC_PATH.getParent());
            Files.writeString(SPEC_PATH, normalized, StandardCharsets.UTF_8);
            return; // 갱신 모드: 비교 skip
        }
        assertThat(normalized)
            .as("WRITE_OPENAPI=true ./gradlew test --tests '*OpenApiSpecExport*' 로 갱신 후 커밋")
            .isEqualTo(Files.readString(SPEC_PATH, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("정규화 결과는 모든 object 키와 대상 배열이 전역 정렬되어 있다")
    void normalizedSpecIsCanonical() throws Exception {
        String n = OpenApiNormalizer.normalize(rawApiDocs());
        JsonNode root = new ObjectMapper().readTree(n);
        assertKeysSortedRecursively(root);               // 모든 ObjectNode 키 오름차순
        assertNamedStringArraysSorted(root, "required"); // 모든 required[] 오름차순
        assertThat(root.has("servers")).isFalse();       // servers 제거 확인(load-bearing)
    }

    @Test
    @DisplayName("라이브 /v3/api-docs raw 를 파일로 덤프한다 (rawDump 설정 시)")
    void dumpRawApiDocs() throws Exception {
        String target = System.getProperty("rawDump");
        assumeTrue(target != null, "rawDump 미설정 — skip");
        Files.writeString(Path.of(target), rawApiDocs(), StandardCharsets.UTF_8);
    }

    // 객체의 키 순서만 검사한다. 열거형을 포함한 배열에는 키 정렬 검사를 적용하지 않는다.
    private void assertKeysSortedRecursively(JsonNode node) {
        if (node.isObject()) {
            String prev = null;
            var names = node.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (prev != null) {
                    assertThat(name.compareTo(prev) >= 0)
                        .as("키 정렬 위반: '%s' < '%s'", name, prev).isTrue();
                }
                prev = name;
            }
            node.elements().forEachRemaining(this::assertKeysSortedRecursively);
        } else if (node.isArray()) {
            node.elements().forEachRemaining(this::assertKeysSortedRecursively);
        }
    }

    private void assertNamedStringArraysSorted(JsonNode node, String fieldName) {
        if (node.isObject()) {
            JsonNode arr = node.get(fieldName);
            if (arr != null && arr.isArray()) {
                String prev = null;
                for (JsonNode el : arr) {
                    if (el.isTextual()) {
                        String v = el.asText();
                        if (prev != null) {
                            assertThat(v.compareTo(prev) >= 0)
                                .as("%s[] 정렬 위반: '%s' < '%s'", fieldName, v, prev).isTrue();
                        }
                        prev = v;
                    }
                }
            }
            node.elements().forEachRemaining(c -> assertNamedStringArraysSorted(c, fieldName));
        } else if (node.isArray()) {
            node.elements().forEachRemaining(c -> assertNamedStringArraysSorted(c, fieldName));
        }
    }
}
