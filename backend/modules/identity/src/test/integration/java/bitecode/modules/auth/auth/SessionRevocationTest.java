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
import bitecode.modules.auth.user.repository.UserRepository;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
public class SessionRevocationTest extends AuthIntegrationTest {

    private static final String NEW_PASSWORD = "newPassword123";

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    @Autowired
    UserRepository userRepository;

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

        var verificationCode = requestResetCode(username);
        resetPassword(verificationCode, NEW_PASSWORD).then().statusCode(200);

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

    @Test
    @DisplayName("Every login should get its own refresh token")
    void everyLoginShouldGetOwnRefreshTokenTest() {
        var username = testDataFactory.createTestUser("everyLoginOwnRefreshTokenTest").user().getUsername();

        var firstLogin = login(username, TEST_USER_PASSWORD);
        var secondLogin = login(username, TEST_USER_PASSWORD);

        firstLogin.then().statusCode(200);
        secondLogin.then().statusCode(200);
        assertThat(secondLogin.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME),
                not(firstLogin.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME)));
    }

    @Test
    @DisplayName("Logout should end only the session that logs out")
    void logoutShouldEndOnlyOwnSessionTest() {
        var username = testDataFactory.createTestUser("logoutShouldEndOnlyOwnSessionTest").user().getUsername();
        var firstLogin = login(username, TEST_USER_PASSWORD);
        var secondLogin = login(username, TEST_USER_PASSWORD);
        var firstRefreshCookie = firstLogin.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME);
        var firstAccessToken = firstLogin.jsonPath().getString("accessToken");
        var secondRefreshCookie = secondLogin.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME);
        var secondAccessToken = secondLogin.jsonPath().getString("accessToken");
        assertSelfStatus(firstAccessToken, 200);

        given()
                .cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME, firstRefreshCookie)
                .post(Paths.Auth.POST.logout)
                .then()
                .statusCode(200);

        refreshAccessToken(firstRefreshCookie).then().statusCode(401);
        assertSelfStatus(firstAccessToken, 401);
        refreshAccessToken(secondRefreshCookie).then().statusCode(200);
        assertSelfStatus(secondAccessToken, 200);
    }

    @Test
    @DisplayName("Logout without a usable cookie should succeed and clear the cookie")
    void logoutWithoutUsableCookieShouldSucceedTest() {
        assertLogoutClearsCookie(given());
        assertLogoutClearsCookie(given().cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME, "garbage"));
        assertLogoutClearsCookie(given().cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME, UUID.randomUUID().toString()));
    }

    @Test
    @DisplayName("Account without a password should set one only through the emailed link")
    void passwordlessAccountShouldSetPasswordOnlyByEmailTest() throws MessagingException {
        var userData = testDataFactory.createTestUser("passwordlessAccountTest");
        var username = userData.user().getUsername();
        jdbcTemplate.update("UPDATE auth.\"user\" SET password = NULL WHERE email = ?", username);

        changePassword(userData.accessToken(), TEST_USER_PASSWORD).then().statusCode(403);

        assertThat(jdbcTemplate.queryForObject("SELECT password FROM auth.\"user\" WHERE email = ?", String.class, username), nullValue());
        refreshAccessToken(userData.refreshToken().getUuid().toString()).then().statusCode(200);
        assertSelfStatus(userData.accessToken(), 200);

        resetPassword(requestResetCode(username), NEW_PASSWORD).then().statusCode(200);

        login(username, NEW_PASSWORD).then().statusCode(200);
    }

    @Test
    @DisplayName("Password change with a missing password should be refused and keep sessions")
    void missingPasswordShouldBeRefusedTest() {
        var userData = testDataFactory.createTestUser("missingPasswordShouldBeRefusedTest");

        for (var requestBody : List.of(Map.of("newPassword", NEW_PASSWORD), Map.of("oldPassword", TEST_USER_PASSWORD))) {
            given()
                    .auth().oauth2(userData.accessToken())
                    .contentType(ContentType.JSON)
                    .body(requestBody)
                    .put(Paths.User.PUT.changePassword)
                    .then()
                    .statusCode(400);
        }

        refreshAccessToken(userData.refreshToken().getUuid().toString()).then().statusCode(200);
        assertSelfStatus(userData.accessToken(), 200);
        login(userData.user().getUsername(), TEST_USER_PASSWORD).then().statusCode(200);
    }

    @Test
    @DisplayName("Reset code issued before a password change should be refused")
    void resetCodeShouldDieWithPasswordChangeTest() throws MessagingException {
        var userData = testDataFactory.createTestUser("resetCodeDiesWithPasswordChangeTest");
        var username = userData.user().getUsername();
        var verificationCode = requestResetCode(username);
        changePassword(userData.accessToken(), TEST_USER_PASSWORD).then().statusCode(200);

        resetPassword(verificationCode, "otherPassword123").then().statusCode(404);

        login(username, NEW_PASSWORD).then().statusCode(200);
        login(username, "otherPassword123").then().statusCode(401);
    }

    @Test
    @DisplayName("Using one reset code should invalidate the other ones")
    void usedResetCodeShouldInvalidateOtherCodesTest() throws MessagingException {
        var username = testDataFactory.createTestUser("usedResetCodeInvalidatesOthersTest").user().getUsername();
        var firstCode = requestResetCode(username);
        var secondCode = requestResetCode(username);
        assertThat(secondCode, not(firstCode));

        resetPassword(firstCode, NEW_PASSWORD).then().statusCode(200);
        resetPassword(secondCode, "otherPassword123").then().statusCode(404);

        login(username, NEW_PASSWORD).then().statusCode(200);
        login(username, "otherPassword123").then().statusCode(401);
    }

    @Test
    @DisplayName("Short session should keep its expiry when changing password next to a remembered device")
    void shortSessionShouldKeepExpiryOnPasswordChangeTest() {
        // no factory tokens, so that the remembered device holds the oldest session
        var user = testDataFactory.createCustomTestUser(User.builder()
                .email("shortSessionKeepsExpiryTest@test.com")
                .password(TEST_USER_HASHED_PASSWORD)
                .emailConfirmed(true)
                .build(), false).user();
        var rememberedLogin = login(user.getUsername(), TEST_USER_PASSWORD, true);
        var shortLogin = login(user.getUsername(), TEST_USER_PASSWORD, false);
        var rememberedExpiration = findExpirationTime(rememberedLogin.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME));
        var shortExpiration = findExpirationTime(shortLogin.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME));
        assertThat(shortExpiration, lessThan(rememberedExpiration));

        var changeResponse = changePassword(shortLogin.jsonPath().getString("accessToken"), TEST_USER_PASSWORD);

        changeResponse.then().statusCode(200);
        assertThat(findExpirationTime(changeResponse.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME)), is(shortExpiration));
    }

    @Test
    @DisplayName("Password reset should not be undone by a stale copy of the user")
    void passwordResetShouldNotBeUndoneByStaleUserTest() throws MessagingException {
        var username = testDataFactory.createTestUser("passwordResetStaleUserTest").user().getUsername();
        var verificationCode = requestResetCode(username);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            assertThrows(OptimisticLockingFailureException.class, () -> transactionTemplate.executeWithoutResult(status -> {
                // read only before the reset, so that this transaction holds no lock the reset would wait for
                var staleUser = userRepository.findByEmail(username).orElseThrow();
                var resetResponse = CompletableFuture.supplyAsync(() -> resetPassword(verificationCode, NEW_PASSWORD), executor)
                        .orTimeout(10, TimeUnit.SECONDS)
                        .join();
                resetResponse.then().statusCode(200);

                staleUser.setMfaEnabled(true);
                userRepository.saveAndFlush(staleUser);
            }));
        }

        login(username, NEW_PASSWORD).then().statusCode(200);
        login(username, TEST_USER_PASSWORD).then().statusCode(401);
    }

    @Test
    @DisplayName("Password longer than 72 bytes should be refused")
    void tooLongPasswordShouldBeRefusedTest() throws MessagingException {
        var userData = testDataFactory.createTestUser("tooLongPasswordShouldBeRefusedTest");
        var username = userData.user().getUsername();
        // 37 characters, 74 bytes in UTF-8
        var tooLongPassword = "\u017c".repeat(37);

        given()
                .auth().oauth2(userData.accessToken())
                .contentType(ContentType.JSON)
                .body(new ChangePasswordRequest(TEST_USER_PASSWORD, tooLongPassword))
                .put(Paths.User.PUT.changePassword)
                .then()
                .statusCode(400);
        resetPassword(requestResetCode(username), tooLongPassword).then().statusCode(400);

        login(username, TEST_USER_PASSWORD).then().statusCode(200);
    }

    @Test
    @DisplayName("Password reset without a verification code should be refused")
    void passwordResetWithoutVerificationCodeShouldBeRefusedTest() {
        given()
                .contentType(ContentType.JSON)
                .body(Map.of("pin", 0, "newPassword", NEW_PASSWORD))
                .post(Paths.User.POST.resetForgottenPassword)
                .then()
                .statusCode(400);
    }

    private Instant findExpirationTime(String refreshCookie) {
        return refreshTokenRepository.findByUuid(UUID.fromString(refreshCookie)).orElseThrow().getExpirationTime();
    }

    private String requestResetCode(String username) throws MessagingException {
        given()
                .post(Paths.User.POST.requestForgottenPassword(username))
                .then()
                .statusCode(200);

        verify(emailService, atLeastOnce()).sendEmail(eq(username), any(), any(), mapCaptor.capture());
        var link = (String) mapCaptor.getValue().get("link");
        return UriComponentsBuilder.fromUriString(link).build().getQueryParams().getFirst("verificationCode");
    }

    private Response resetPassword(String verificationCode, String newPassword) {
        return given()
                .contentType(ContentType.JSON)
                .body(new ResetForgottenPasswordRequest(verificationCode, 0, newPassword))
                .post(Paths.User.POST.resetForgottenPassword);
    }

    private void assertLogoutClearsCookie(RequestSpecification request) {
        request.post(Paths.Auth.POST.logout)
                .then()
                .statusCode(200)
                .header("Set-Cookie", allOf(
                        containsString(AuthController.REFRESH_TOKEN_COOKIE_NAME + "=;"),
                        containsString("Expires=Thu, 01 Jan 1970")));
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
        return login(username, password, false);
    }

    private Response login(String username, String password, boolean rememberDevice) {
        var request = SignInRequest.builder()
                .username(username)
                .password(password)
                .rememberDevice(rememberDevice)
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
