package com.portket.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@DisplayName("OpenApiNormalizer.normalize 순수 함수 명세 검증")
class OpenApiNormalizerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    // ----------------------------------------------------------------
    // 1. servers[] 제거
    // ----------------------------------------------------------------

    @Test
    @DisplayName("최상위 servers 배열이 있어도 출력 JSON에는 servers 키가 존재하지 않는다")
    void servers_배열_제거() throws Exception {
        // Arrange
        String raw = """
                {
                  "openapi": "3.0.1",
                  "servers": [{"url": "http://localhost:8080"}],
                  "info": {"title": "test", "version": "1.0"}
                }
                """;

        // Act
        String result = OpenApiNormalizer.normalize(raw);

        // Assert
        JsonNode root = mapper.readTree(result);
        assertThat(root.has("servers"))
                .as("servers 키가 출력에 남아 있으면 안 된다")
                .isFalse();
    }

    // ----------------------------------------------------------------
    // 2. required[] 오름차순 정렬
    // ----------------------------------------------------------------

    @Test
    @DisplayName("required 배열 원소는 알파벳 오름차순으로 정렬된다")
    void required_배열_오름차순_정렬() throws Exception {
        // Arrange
        String raw = """
                {
                  "openapi": "3.0.1",
                  "components": {
                    "schemas": {
                      "User": {
                        "required": ["name", "age", "id"],
                        "properties": {}
                      }
                    }
                  }
                }
                """;

        // Act
        String result = OpenApiNormalizer.normalize(raw);

        // Assert
        JsonNode required = mapper.readTree(result)
                .path("components").path("schemas").path("User").path("required");
        assertThat(required.isArray()).isTrue();
        assertThat(required.get(0).asText()).isEqualTo("age");
        assertThat(required.get(1).asText()).isEqualTo("id");
        assertThat(required.get(2).asText()).isEqualTo("name");
    }

    // ----------------------------------------------------------------
    // 3. enum 선언순 보존 (정렬 안 함)
    // ----------------------------------------------------------------

    @Test
    @DisplayName("enum 배열은 알파벳 정렬 없이 선언 순서가 그대로 보존된다")
    void enum_배열_선언순_보존() throws Exception {
        // Arrange
        String[] declaredOrder = {
                "CONSERVATIVE", "MODERATELY_CONSERVATIVE", "GROWTH", "AGGRESSIVE"
        };
        String raw = """
                {
                  "openapi": "3.0.1",
                  "components": {
                    "schemas": {
                      "RiskLevel": {
                        "type": "string",
                        "enum": ["CONSERVATIVE", "MODERATELY_CONSERVATIVE", "GROWTH", "AGGRESSIVE"]
                      }
                    }
                  }
                }
                """;

        // Act
        String result = OpenApiNormalizer.normalize(raw);

        // Assert
        JsonNode enumNode = mapper.readTree(result)
                .path("components").path("schemas").path("RiskLevel").path("enum");
        assertThat(enumNode.isArray()).isTrue();
        for (int i = 0; i < declaredOrder.length; i++) {
            assertThat(enumNode.get(i).asText())
                    .as("enum[%d]은 선언 순서인 %s 이어야 한다", i, declaredOrder[i])
                    .isEqualTo(declaredOrder[i]);
        }
    }

    @Test
    @DisplayName("required는 정렬되고 같은 스키마의 enum은 선언순이 동시에 만족된다")
    void required_정렬과_enum_보존_동시_만족() throws Exception {
        // Arrange
        String raw = """
                {
                  "openapi": "3.0.1",
                  "components": {
                    "schemas": {
                      "Asset": {
                        "required": ["type", "amount", "id"],
                        "properties": {
                          "type": {
                            "type": "string",
                            "enum": ["STOCK", "BOND", "CASH"]
                          }
                        }
                      }
                    }
                  }
                }
                """;

        // Act
        String result = OpenApiNormalizer.normalize(raw);
        JsonNode schema = mapper.readTree(result)
                .path("components").path("schemas").path("Asset");

        // Assert — required 정렬
        JsonNode required = schema.path("required");
        assertThat(required.get(0).asText()).isEqualTo("amount");
        assertThat(required.get(1).asText()).isEqualTo("id");
        assertThat(required.get(2).asText()).isEqualTo("type");

        // Assert — enum 보존
        JsonNode enumNode = schema.path("properties").path("type").path("enum");
        assertThat(enumNode.get(0).asText()).isEqualTo("STOCK");
        assertThat(enumNode.get(1).asText()).isEqualTo("BOND");
        assertThat(enumNode.get(2).asText()).isEqualTo("CASH");
    }

    // ----------------------------------------------------------------
    // 4. 객체 키 알파벳 정렬
    // ----------------------------------------------------------------

    @Test
    @DisplayName("객체 키는 재귀적으로 알파벳 오름차순 정렬된다")
    void 객체_키_알파벳_정렬() throws Exception {
        // Arrange — 역순으로 삽입
        String raw = """
                {
                  "openapi": "3.0.1",
                  "info": {"version": "1.0", "title": "test"},
                  "components": {}
                }
                """;

        // Act
        String result = OpenApiNormalizer.normalize(raw);

        // Assert — "components"(c)가 "openapi"(o)보다 앞에 위치해야 한다
        int componentsIdx = result.indexOf("\"components\"");
        int openapiIdx = result.indexOf("\"openapi\"");
        assertThat(componentsIdx)
                .as("components 키가 openapi 키보다 먼저 나와야 한다")
                .isLessThan(openapiIdx);

        // info 내부 키도 정렬: "title"(t)이 "version"(v)보다 먼저
        int titleIdx = result.indexOf("\"title\"");
        int versionIdx = result.indexOf("\"version\"");
        assertThat(titleIdx)
                .as("info.title이 info.version보다 먼저 나와야 한다")
                .isLessThan(versionIdx);
    }

    // ----------------------------------------------------------------
    // 5. 결정성(determinism) — 동일 입력 두 번 호출 시 byte-identical
    // ----------------------------------------------------------------

    @Test
    @DisplayName("동일한 입력을 두 번 normalize하면 완전히 동일한 출력이 반환된다")
    void 동일_입력_두번_호출_byte_identical() throws Exception {
        // Arrange
        String raw = """
                {
                  "openapi": "3.0.1",
                  "servers": [{"url": "http://localhost:8080"}],
                  "info": {"title": "determinism test", "version": "1.0"},
                  "components": {
                    "schemas": {
                      "Foo": {
                        "required": ["z", "a", "m"],
                        "properties": {
                          "status": {
                            "enum": ["PENDING", "DONE", "FAILED"]
                          }
                        }
                      }
                    }
                  }
                }
                """;

        // Act
        String result1 = OpenApiNormalizer.normalize(raw);
        String result2 = OpenApiNormalizer.normalize(raw);

        // Assert
        assertThat(result1).isEqualTo(result2);
    }

    // ----------------------------------------------------------------
    // 6. operation tags[] 정렬
    // ----------------------------------------------------------------

    @Test
    @DisplayName("paths 내 operation의 tags 배열은 알파벳 오름차순으로 정렬된다")
    void operation_tags_정렬() throws Exception {
        // Arrange
        String raw = """
                {
                  "openapi": "3.0.1",
                  "paths": {
                    "/api/test": {
                      "get": {
                        "tags": ["b-tag", "a-tag", "c-tag"],
                        "summary": "test"
                      }
                    }
                  }
                }
                """;

        // Act
        String result = OpenApiNormalizer.normalize(raw);

        // Assert
        JsonNode tags = mapper.readTree(result)
                .path("paths").path("/api/test").path("get").path("tags");
        assertThat(tags.isArray()).isTrue();
        assertThat(tags.get(0).asText()).isEqualTo("a-tag");
        assertThat(tags.get(1).asText()).isEqualTo("b-tag");
        assertThat(tags.get(2).asText()).isEqualTo("c-tag");
    }

    // ----------------------------------------------------------------
    // 7. 경계 — 최소 입력
    // ----------------------------------------------------------------

    @Test
    @DisplayName("최소 JSON 입력도 예외 없이 정상 처리된다")
    void 최소_JSON_입력_정상_처리() {
        // Arrange
        String raw = """
                {"openapi":"3.0.1"}
                """;

        // Act & Assert — 예외가 발생하지 않아야 한다
        assertThatCode(() -> OpenApiNormalizer.normalize(raw))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("최소 JSON 입력의 출력은 유효한 JSON이며 openapi 키를 포함한다")
    void 최소_JSON_입력_출력_유효성() throws Exception {
        // Arrange
        String raw = """
                {"openapi":"3.0.1"}
                """;

        // Act
        String result = OpenApiNormalizer.normalize(raw);

        // Assert
        JsonNode root = mapper.readTree(result);
        assertThat(root.path("openapi").asText()).isEqualTo("3.0.1");
    }
}
