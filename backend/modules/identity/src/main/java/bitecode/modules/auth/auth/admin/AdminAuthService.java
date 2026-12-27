package bitecode.modules.auth.auth.admin;

import bitecode.modules.auth.auth.JwtService;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

@Service
@AllArgsConstructor
public class AdminAuthService {
    private final JwtService jwtService;

    public void revokeRefreshToken(String username) {
        if (jwtService.revokeRefreshTokens(username).isEmpty()) {
            throw new HttpClientErrorException(HttpStatus.NOT_FOUND);
        }
    }
}
