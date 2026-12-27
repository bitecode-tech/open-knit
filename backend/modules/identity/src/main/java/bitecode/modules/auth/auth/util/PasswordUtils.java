package bitecode.modules.auth.auth.util;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.web.client.HttpClientErrorException;

import java.nio.charset.StandardCharsets;

public class PasswordUtils {
    private static final int BCRYPT_MAX_PASSWORD_BYTES = 72;

    public static String hashPassword(String plainPwd) {
        if (plainPwd.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_PASSWORD_BYTES) {
            throw new HttpClientErrorException(HttpStatus.BAD_REQUEST, "Password is too long");
        }
        return BCrypt.hashpw(plainPwd, BCrypt.gensalt(12));
    }

    public static String hashPasswordWeak(String plainPwd) {
        return BCrypt.hashpw(plainPwd, BCrypt.gensalt(5));
    }

    public static boolean checkPassword(String plainPwd, String hashedPwd) {
        return BCrypt.checkpw(plainPwd, hashedPwd);
    }
}
