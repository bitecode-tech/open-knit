package bitecode.modules.auth.user.model.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetForgottenPasswordRequest(
        @NotBlank
        String verificationCode,
        int pin,
        @NotBlank
        @Size(min = 6)
        String newPassword
) {
}