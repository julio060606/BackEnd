package com.chasquifly.service;

import com.chasquifly.dto.auth.*;

public interface AuthService {

    AuthResponse register(RegisterRequest request);

    AuthResponse login(LoginRequest request);

    AuthResponse verifyTwoFactor(VerifyTwoFactorRequest request);

    void resendTwoFactorCode(ResendTwoFactorRequest request);

    void forgotPassword(ForgotPasswordRequest request);

    void resetPassword(ResetPasswordRequest request);

    AuthResponse refreshToken(RefreshTokenRequest request);
}
