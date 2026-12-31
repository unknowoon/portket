package com.portket.security;

import com.portket.security.jwt.JwtUtil;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.MalformedJwtException;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("JwtUtil 테스트")
class JwtUtilTest {

    private JwtUtil jwtUtil;
    private final String testSecret = "testSecretKeytestSecretKeytestSecretKeytestSecretKeytestSecretKey";
    private final Long testExpirationTime = 3600000L; // 1시간
    private final Long testRefreshExpirationTime = 86400000L; // 24시간

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", testSecret);
        ReflectionTestUtils.setField(jwtUtil, "jwtExpirationInMs", testExpirationTime);
        ReflectionTestUtils.setField(jwtUtil, "jwtRefreshExpirationInMs", testRefreshExpirationTime);
        jwtUtil.init();
    }

    @Test
    @DisplayName("액세스 토큰 생성 성공")
    void generateToken_Success() {
        // given
        String email = "test@example.com";

        // when
        String token = jwtUtil.generateToken(email);

        // then
        assertThat(token).isNotNull();
        assertThat(token).isNotEmpty();
        assertThat(token.split("\\.")).hasSize(3);
    }

    @Test
    @DisplayName("리프레시 토큰 생성 성공")
    void generateRefreshToken_Success() {
        // given
        String email = "test@example.com";

        // when
        String refreshToken = jwtUtil.generateRefreshToken(email);

        // then
        assertThat(refreshToken).isNotNull();
        assertThat(refreshToken).isNotEmpty();
        assertThat(refreshToken.split("\\.")).hasSize(3);
    }

    @Test
    @DisplayName("토큰에서 이메일 추출 성공")
    void getEmailFromToken_Success() {
        // given
        String email = "test@example.com";
        String token = jwtUtil.generateToken(email);

        // when
        String extractedEmail = jwtUtil.getEmailFromToken(token);

        // then
        assertThat(extractedEmail).isEqualTo(email);
    }

    @Test
    @DisplayName("유효한 토큰 검증 성공")
    void validateToken_Success() {
        // given
        String email = "test@example.com";
        String token = jwtUtil.generateToken(email);

        // when
        boolean isValid = jwtUtil.validateToken(token, email);

        // then
        assertThat(isValid).isTrue();
    }

    @Test
    @DisplayName("토큰 검증 실패 - 다른 사용자")
    void validateToken_DifferentUser() {
        // given
        String email = "test@example.com";
        String otherEmail = "other@example.com";
        String token = jwtUtil.generateToken(email);

        // when
        boolean isValid = jwtUtil.validateToken(token, otherEmail);

        // then
        assertThat(isValid).isFalse();
    }

    @Test
    @DisplayName("토큰 검증 실패 - 만료된 토큰")
    void validateToken_ExpiredToken() {
        // given
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", testSecret);
        ReflectionTestUtils.setField(jwtUtil, "jwtExpirationInMs", -1000L);
        ReflectionTestUtils.setField(jwtUtil, "jwtRefreshExpirationInMs", testRefreshExpirationTime);
        jwtUtil.init();

        String email = "test@example.com";
        String token = jwtUtil.generateToken(email);

        // when & then - 2인자 validateToken은 내부에서 getEmailFromToken 호출 시 ExpiredJwtException 발생
        assertThatThrownBy(() -> jwtUtil.validateToken(token, email))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    @DisplayName("토큰 검증 실패 - 잘못된 형식")
    void validateToken_MalformedToken() {
        // given
        String malformedToken = "invalid.token.format";

        // when & then
        assertThatThrownBy(() -> jwtUtil.getEmailFromToken(malformedToken))
                .isInstanceOf(MalformedJwtException.class);
    }

    @Test
    @DisplayName("단일 인자 validateToken - 유효한 토큰")
    void validateToken_SingleArg_Valid() {
        // given
        String email = "test@example.com";
        String token = jwtUtil.generateToken(email);

        // when
        boolean isValid = jwtUtil.validateToken(token);

        // then
        assertThat(isValid).isTrue();
    }

    @Test
    @DisplayName("단일 인자 validateToken - 만료된 토큰은 false 반환")
    void validateToken_SingleArg_Expired() {
        // given
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", testSecret);
        ReflectionTestUtils.setField(jwtUtil, "jwtExpirationInMs", -1000L);
        ReflectionTestUtils.setField(jwtUtil, "jwtRefreshExpirationInMs", testRefreshExpirationTime);
        jwtUtil.init();

        String email = "test@example.com";
        String token = jwtUtil.generateToken(email);

        // when
        boolean isValid = jwtUtil.validateToken(token);

        // then - 단일 인자 validateToken은 예외를 catch하고 false 반환
        assertThat(isValid).isFalse();
    }

    @Test
    @DisplayName("extractEmail은 getEmailFromToken의 별칭")
    void extractEmail_Alias() {
        // given
        String email = "test@example.com";
        String token = jwtUtil.generateToken(email);

        // when
        String fromExtract = jwtUtil.extractEmail(token);
        String fromGet = jwtUtil.getEmailFromToken(token);

        // then
        assertThat(fromExtract).isEqualTo(fromGet).isEqualTo(email);
    }

    @Test
    @DisplayName("null 토큰으로 이메일 추출 시 예외 발생")
    void getEmailFromToken_NullToken() {
        assertThatThrownBy(() -> jwtUtil.getEmailFromToken(null))
                .isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("빈 문자열 토큰으로 이메일 추출 시 예외 발생")
    void getEmailFromToken_EmptyToken() {
        assertThatThrownBy(() -> jwtUtil.getEmailFromToken(""))
                .isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("getExpirationDateFromToken 직접 테스트")
    void getExpirationDateFromToken_Success() {
        // given
        String email = "test@example.com";
        String token = jwtUtil.generateToken(email);

        // when
        Date expiration = jwtUtil.getExpirationDateFromToken(token);

        // then
        assertThat(expiration).isNotNull();
        assertThat(expiration).isAfter(new Date());
    }

    @Test
    @DisplayName("generateAccessToken은 generateToken의 별칭")
    void generateAccessToken_Alias() {
        // given
        String email = "test@example.com";

        // when
        String token1 = jwtUtil.generateToken(email);
        String token2 = jwtUtil.generateAccessToken(email);

        // then - 둘 다 유효한 토큰이고, 동일 이메일 추출
        assertThat(jwtUtil.getEmailFromToken(token1)).isEqualTo(email);
        assertThat(jwtUtil.getEmailFromToken(token2)).isEqualTo(email);
    }
}
