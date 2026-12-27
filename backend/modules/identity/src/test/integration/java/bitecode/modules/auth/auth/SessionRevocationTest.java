package bitecode.modules.auth.auth;

import bitecode.modules._common.service.email.EmailService;
import bitecode.modules._common.utils.Paths;
import bitecode.modules._common.utils.TestDataFactory.TestUserData;
import bitecode.modules.auth._config.AuthIntegrationTest;
import bitecode.modules.auth.auth.model.request.SignInRequest;
import bitecode.modules.auth.auth.repository.RefreshTokenRepository;
import bitecode.modules.auth.user.model.entity.User;
import bitecode.modules.auth.user.model.request.ChangePasswordRequest;
import bitecode.modules.auth.user.model.request.ResetForgottenPasswordRequest;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static bitecode.modules._common.utils.TestDataFactory.TEST_ADMIN_HASHED_PASSWORD;
import static bitecode.modules._common.utils.TestDataFactory.TEST_USER_HASHED_PASSWORD;
import static bitecode.modules._common.utils.TestDataFactory.TEST_USER_PASSWORD;
import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
public class SessionRevocationTest extends AuthIntegrationTest {

    private static final String NEW_PASSWORD = "newPassword123";

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Value("${bitecode.security.jwt.secret-key}")
    String secretKey;

    @MockitoBean
    EmailService emailService;

    @Captor
    ArgumentCaptor<Map<String, Object>> mapCaptor;

    @Test
    @DisplayName("Password change ends other sessions and keeps the current one")
    void passwordChangeShouldReplaceSessionTest() {
        // no factory tokens, so that the login below creates the short (not remembered) session
        var user = testDataFactory.createCustomTestUser(User.builder()
                .email("passwordChangeShouldReplaceSessionTest@test.com")
                .password(TEST_USER_HASHED_PASSWORD)
                .emailConfirmed(true)
                .build(), false).user();
        var otherUserData = testDataFactory.createTestUser("passwordChangeOtherUser");

        var loginResponse = login(user.getUsername(), TEST_USER_PASSWORD);
        loginResponse.then().statusCode(200);
        var oldRefreshCookie = loginResponse.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME);
        var oldAccessToken = loginResponse.jsonPath().getString("accessToken");
        assertSelfStatus(oldAccessToken, 200);

        var changeResponse = changePassword(oldAccessToken, TEST_USER_PASSWORD);

        changeResponse.then()
                .statusCode(200)
                .cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME, not(blankOrNullString()));
        var newRefreshCookie = changeResponse.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME);
        assertThat(newRefreshCookie, not(oldRefreshCookie));

        refreshAccessToken(oldRefreshCookie).then().statusCode(401);
        assertSelfStatus(oldAccessToken, 401);

        var refreshResponse = refreshAccessToken(newRefreshCookie);
        refreshResponse.then().statusCode(200);
        assertSelfStatus(refreshResponse.jsonPath().getString("accessToken"), 200);

        var oldSession = refreshTokenRepository.findByUuid(UUID.fromString(oldRefreshCookie)).orElseThrow();
        var newSession = refreshTokenRepository.findByUuid(UUID.fromString(newRefreshCookie)).orElseThrow();
        assertThat(newSession.getExpirationTime(), is(oldSession.getExpirationTime()));

        refreshAccessToken(otherUserData.refreshToken().getUuid().toString()).then().statusCode(200);
        assertSelfStatus(otherUserData.accessToken(), 200);
    }

    @Test
    @DisplayName("Failed password change keeps existing sessions")
    void wrongOldPasswordShouldKeepSessionsTest() {
        var userData = testDataFactory.createTestUser("wrongOldPasswordShouldKeepSessionsTest");

        changePassword(userData.accessToken(), "wrongPassword")
                .then()
                .statusCode(400);

        refreshAccessToken(userData.refreshToken().getUuid().toString()).then().statusCode(200);
        assertSelfStatus(userData.accessToken(), 200);
    }

    @Test
    @DisplayName("Forgotten password reset ends all sessions")
    void passwordResetShouldEndAllSessionsTest() throws MessagingException {
        var userData = testDataFactory.createTestUser("passwordResetShouldEndAllSessionsTest");
        var username = userData.user().getUsername();
        assertSelfStatus(userData.accessToken(), 200);

        // @formatter:off
        given()
        .when()
                .post(Paths.User.POST.requestForgottenPassword(username))
        .then()
                .statusCode(200);
        // @formatter:on

        verify(emailService).sendEmail(eq(username), any(), any(), mapCaptor.capture());
        var link = (String) mapCaptor.getValue().get("link");
        var verificationCode = UriComponentsBuilder.fromUriString(link).build().getQueryParams().getFirst("verificationCode");

        // @formatter:off
        given()
                .contentType(ContentType.JSON)
                .body(new ResetForgottenPasswordRequest(verificationCode, 0, NEW_PASSWORD))
        .when()
                .post(Paths.User.POST.resetForgottenPassword)
        .then()
                .statusCode(200);
        // @formatter:on

        refreshAccessToken(userData.refreshToken().getUuid().toString()).then().statusCode(401);
        assertSelfStatus(userData.accessToken(), 401);
        login(username, NEW_PASSWORD).then().statusCode(200);
    }

    @Test
    @DisplayName("Login with the old password overlapping a password change should be refused")
    void loginOverlappingPasswordChangeShouldBeRefusedTest() throws InterruptedException, ExecutionException, TimeoutException {
        var username = testDataFactory.createTestUser("loginOverlappingPasswordChangeTest").user().getUsername();
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var pendingLogin = transactionTemplate.execute(status -> {
                // holds the row lock until commit, while other transactions still read the old hash
                jdbcTemplate.update("UPDATE auth.\"user\" SET password = ? WHERE email = ?", TEST_ADMIN_HASHED_PASSWORD, username);
                var login = executor.submit(() -> login(username, TEST_USER_PASSWORD));
                // Awaitility polls on its own thread, outside this transaction, so every poll sees fresh activity data
                await().atMost(Duration.ofSeconds(10)).until(this::isAnyBackendWaitingOnLock);
                return login;
            });

            var loginResponse = pendingLogin.get(10, TimeUnit.SECONDS);

            assertThat(loginResponse.statusCode(), is(401));
            assertThat(loginResponse.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME), nullValue());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("Expired access token should be refused")
    void expiredAccessTokenShouldBeRefusedTest() {
        var userData = testDataFactory.createTestUser("expiredAccessTokenShouldBeRefusedTest");
        var expiredToken = accessTokenBuilder(userData)
                .claim("sid", userData.refreshToken().getId())
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .compact();

        assertSelfStatus(expiredToken, 401);
    }

    @Test
    @DisplayName("Access token should not contain the refresh token value")
    void accessTokenShouldNotContainRefreshTokenTest() {
        var userData = testDataFactory.createTestUser("accessTokenShouldNotContainRefreshTokenTest");

        var payload = new String(Base64.getUrlDecoder().decode(userData.accessToken().split("\\.")[1]), StandardCharsets.UTF_8);

        assertThat(payload, not(containsStringIgnoringCase(userData.refreshToken().getUuid().toString())));
    }

    @Test
    @DisplayName("Access token without a session should be refused")
    void accessTokenWithoutSessionShouldBeRefusedTest() {
        var userData = testDataFactory.createTestUser("accessTokenWithoutSessionShouldBeRefusedTest");

        // control: proves the hand-built token is otherwise accepted
        assertSelfStatus(accessTokenBuilder(userData).claim("sid", userData.refreshToken().getId()).compact(), 200);
        assertSelfStatus(accessTokenBuilder(userData).compact(), 401);
    }

    private boolean isAnyBackendWaitingOnLock() {
        var waitingBackends = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'", Integer.class);
        return waitingBackends != null && waitingBackends > 0;
    }

    private JwtBuilder accessTokenBuilder(TestUserData userData) {
        var user = userData.user();
        return Jwts.builder()
                .claim("uuid", user.getUuid())
                .claim("email", user.getEmail())
                .claim("roles", user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList())
                .subject(user.getUsername())
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8)));
    }

    private Response login(String username, String password) {
        var request = SignInRequest.builder()
                .username(username)
                .password(password)
                .build();
        return given()
                .contentType(ContentType.JSON)
                .body(request)
                .post(Paths.Auth.POST.signIn);
    }

    private Response changePassword(String accessToken, String oldPassword) {
        return given()
                .auth().oauth2(accessToken)
                .contentType(ContentType.JSON)
                .body(new ChangePasswordRequest(oldPassword, NEW_PASSWORD))
                .put(Paths.User.PUT.changePassword);
    }

    private Response refreshAccessToken(String refreshCookie) {
        return given()
                .cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME, refreshCookie)
                .post(Paths.Auth.POST.refreshToken);
    }

    private void assertSelfStatus(String accessToken, int expectedStatus) {
        given()
                .auth().oauth2(accessToken)
                .get(Paths.User.GET.self)
                .then()
                .statusCode(expectedStatus);
    }
}
