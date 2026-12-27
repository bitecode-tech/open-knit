package bitecode.modules.auth.auth;

import bitecode.modules._common.utils.Paths;
import bitecode.modules._common.utils.TestDataFactory;
import bitecode.modules.auth._config.AuthIntegrationTest;
import bitecode.modules.auth.auth.model.request.SignInRequest;
import bitecode.modules.auth.auth.repository.RefreshTokenRepository;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static bitecode.modules._common.utils.TestDataFactory.TEST_USER_PASSWORD;
import static io.restassured.RestAssured.given;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

public class AuthAdminTest extends AuthIntegrationTest {

    @Autowired
    RefreshTokenRepository refreshTokenRepository;

    TestDataFactory.TestUserData adminUserData;

    @BeforeAll
    void setup() {
        adminUserData = testDataFactory.createAdminUser();
    }

    @Test
    @DisplayName("Admin should revoke user refresh token")
    void shouldSignInNoMfaTest() {
        var userData = testDataFactory.createTestUser("shouldSignInNoMfaTest");
        var user = userData.user();

        // @formatter:off
        given()
                .auth().oauth2(userData.accessToken())
        .when()
                .get(Paths.User.GET.self)
        .then()
                .statusCode(200);

        given()
                .auth().oauth2(adminUserData.accessToken())
        .when()
                .delete(Paths.Auth.DELETE.adminRevokeToken(user.getUsername()))
        .then()
                .statusCode(200);
        // @formatter:on

        var revokedRefreshToken = refreshTokenRepository.findAll().stream()
                .filter(refreshToken -> refreshToken.getUsername().equals(user.getUsername())).findFirst().get();
        assertThat(revokedRefreshToken.isRevoked(), is(true));

        // @formatter:off
        given()
                .auth().oauth2(userData.accessToken())
        .when()
                .get(Paths.User.GET.self)
        .then()
                .statusCode(401);
        // @formatter:on
    }

    @Test
    @DisplayName("Admin revoke should end every session of the user")
    void adminRevokeShouldEndAllSessionsTest() {
        var username = testDataFactory.createTestUser("adminRevokeShouldEndAllSessionsTest").user().getUsername();
        var firstLogin = login(username);
        var secondLogin = login(username);
        assertThat(secondLogin.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME),
                not(firstLogin.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME)));

        given()
                .auth().oauth2(adminUserData.accessToken())
                .delete(Paths.Auth.DELETE.adminRevokeToken(username))
                .then()
                .statusCode(200);

        for (var loginResponse : List.of(firstLogin, secondLogin)) {
            given()
                    .cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME, loginResponse.cookie(AuthController.REFRESH_TOKEN_COOKIE_NAME))
                    .post(Paths.Auth.POST.refreshToken)
                    .then()
                    .statusCode(401);
            given()
                    .auth().oauth2(loginResponse.jsonPath().getString("accessToken"))
                    .get(Paths.User.GET.self)
                    .then()
                    .statusCode(401);
        }
    }

    private Response login(String username) {
        var request = SignInRequest.builder()
                .username(username)
                .password(TEST_USER_PASSWORD)
                .build();
        var response = given()
                .contentType(ContentType.JSON)
                .body(request)
                .post(Paths.Auth.POST.signIn);
        response.then().statusCode(200);
        return response;
    }

    @Test
    @DisplayName("User should not be able to revoke refresh token due to missing roles")
    void asUserShouldNotRevokeRefreshTokenDueToMissingRolesTest() {
        var userData = testDataFactory.createTestUser("asUserShouldNotRevokeRefreshTokenDueToMissingRolesTest");

        // @formatter:off
        given()
                .auth().oauth2(userData.accessToken())
        .when()
                .delete(Paths.Auth.DELETE.adminRevokeToken(userData.user().getUsername()))
        .then()
                .statusCode(403);
        // @formatter:on
    }
}
