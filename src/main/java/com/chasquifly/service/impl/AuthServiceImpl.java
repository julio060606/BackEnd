package com.chasquifly.service.impl;

import com.chasquifly.client.brevo.BrevoEmailService;
import com.chasquifly.dto.auth.*;
import com.chasquifly.exception.BadRequestException;
import com.chasquifly.exception.ResourceNotFoundException;
import com.chasquifly.model.OtpCode;
import com.chasquifly.model.OtpPurpose;
import com.chasquifly.model.User;
import com.chasquifly.repository.OtpCodeRepository;
import com.chasquifly.repository.UserRepository;
import com.chasquifly.security.JwtTokenProvider;
import com.chasquifly.security.UserPrincipal;
import com.chasquifly.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.OffsetDateTime;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int LOGIN_OTP_EXPIRATION_MINUTES = 5;
    private static final int RESET_OTP_EXPIRATION_MINUTES = 10;
    private static final int MAX_OTP_ATTEMPTS = 5;

    private final UserRepository userRepository;
    private final OtpCodeRepository otpCodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;
    private final BrevoEmailService brevoEmailService;

    @Value("${app.auth.two-factor-enabled:true}")
    private boolean twoFactorEnabled = true;

    @Override
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedEmail = request.getEmail().toLowerCase().trim();
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new BadRequestException("El correo electrónico ya se encuentra registrado: " + normalizedEmail);
        }

        User user = User.builder()
                .firstName(request.getFirstName())
                .lastName(request.getLastName())
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .phone(request.getPhone())
                .role("ROLE_USER")
                .isActive(true)
                .build();

        User savedUser = userRepository.save(user);

        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(normalizedEmail, request.getPassword())
        );
        SecurityContextHolder.getContext().setAuthentication(authentication);

        String accessToken = tokenProvider.generateAccessToken(authentication);
        String refreshToken = tokenProvider.generateRefreshToken(savedUser.getEmail());

        return buildAuthResponse(savedUser, accessToken, refreshToken);
    }

    @Override
    @Transactional
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.getEmail().toLowerCase().trim();
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(normalizedEmail, request.getPassword())
        );

        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));

        if (!twoFactorEnabled) {
            SecurityContextHolder.getContext().setAuthentication(authentication);
            String accessToken = tokenProvider.generateAccessToken(authentication);
            String refreshToken = tokenProvider.generateRefreshToken(user.getEmail());
            return buildAuthResponse(user, accessToken, refreshToken);
        }

        issueAndSendOtp(user, OtpPurpose.LOGIN_2FA, LOGIN_OTP_EXPIRATION_MINUTES);
        String challengeToken = tokenProvider.generateTwoFactorChallengeToken(user.getEmail());

        return AuthResponse.builder()
                .requiresTwoFactor(true)
                .challengeToken(challengeToken)
                .maskedEmail(maskEmail(user.getEmail()))
                .message("Hemos enviado un código de verificación de 6 dígitos a tu correo electrónico.")
                .build();
    }

    @Override
    @Transactional(noRollbackFor = BadRequestException.class)
    public AuthResponse verifyTwoFactor(VerifyTwoFactorRequest request) {
        User user = resolveUserFromChallengeToken(request.getChallengeToken());
        validateAndConsumeOtp(user, request.getCode().trim(), OtpPurpose.LOGIN_2FA);

        UserPrincipal principal = UserPrincipal.create(user);
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                principal,
                null,
                principal.getAuthorities()
        );
        SecurityContextHolder.getContext().setAuthentication(authentication);

        String accessToken = tokenProvider.generateAccessToken(authentication);
        String refreshToken = tokenProvider.generateRefreshToken(user.getEmail());

        return buildAuthResponse(user, accessToken, refreshToken);
    }

    @Override
    @Transactional
    public void resendTwoFactorCode(ResendTwoFactorRequest request) {
        User user = resolveUserFromChallengeToken(request.getChallengeToken());
        issueAndSendOtp(user, OtpPurpose.LOGIN_2FA, LOGIN_OTP_EXPIRATION_MINUTES);
    }

    @Override
    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {
        String normalizedEmail = request.getEmail().toLowerCase().trim();
        userRepository.findByEmail(normalizedEmail)
                .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                .ifPresent(user -> issueAndSendOtp(user, OtpPurpose.PASSWORD_RESET, RESET_OTP_EXPIRATION_MINUTES));
    }

    @Override
    @Transactional(noRollbackFor = BadRequestException.class)
    public void resetPassword(ResetPasswordRequest request) {
        String normalizedEmail = request.getEmail().toLowerCase().trim();
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new BadRequestException("Código de verificación inválido o expirado."));

        validateAndConsumeOtp(user, request.getCode().trim(), OtpPurpose.PASSWORD_RESET);

        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
    }

    @Override
    public AuthResponse refreshToken(RefreshTokenRequest request) {
        if (!tokenProvider.validateToken(request.getRefreshToken())) {
            throw new BadRequestException("Refresh token inválido o expirado");
        }
        String tokenType = tokenProvider.getTokenType(request.getRefreshToken());
        if (tokenType != null && !"REFRESH".equals(tokenType)) {
            throw new BadRequestException("Tipo de token inválido para refresco");
        }

        String email = tokenProvider.getUsernameFromJwt(request.getRefreshToken());
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));

        UserPrincipal principal = UserPrincipal.create(user);
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                principal,
                null,
                principal.getAuthorities()
        );

        String newAccessToken = tokenProvider.generateAccessToken(authentication);
        String newRefreshToken = tokenProvider.generateRefreshToken(user.getEmail());

        return buildAuthResponse(user, newAccessToken, newRefreshToken);
    }

    private User resolveUserFromChallengeToken(String challengeToken) {
        if (!tokenProvider.validateToken(challengeToken)
                || !"2FA_CHALLENGE".equals(tokenProvider.getTokenType(challengeToken))) {
            throw new BadRequestException("La sesión de verificación ha expirado o es inválida. Inicie sesión nuevamente.");
        }

        String email = tokenProvider.getUsernameFromJwt(challengeToken);
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
    }

    private void issueAndSendOtp(User user, OtpPurpose purpose, int expirationMinutes) {
        otpCodeRepository.invalidateActiveCodes(user.getId(), purpose);

        String rawCode = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        OtpCode otpCode = OtpCode.builder()
                .user(user)
                .codeHash(passwordEncoder.encode(rawCode))
                .purpose(purpose)
                .expiresAt(OffsetDateTime.now().plusMinutes(expirationMinutes))
                .attempts(0)
                .used(false)
                .build();

        otpCodeRepository.save(otpCode);
        brevoEmailService.sendOtpEmail(user.getEmail(), user.getFirstName(), rawCode, purpose, expirationMinutes);
    }

    private void validateAndConsumeOtp(User user, String submittedCode, OtpPurpose purpose) {
        OtpCode otp = otpCodeRepository.findFirstByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(user.getId(), purpose)
                .orElseThrow(() -> new BadRequestException("Código de verificación inválido o inexistente. Solicite uno nuevo."));

        if (OffsetDateTime.now().isAfter(otp.getExpiresAt())) {
            otp.setUsed(true);
            otpCodeRepository.save(otp);
            throw new BadRequestException("El código de verificación ha expirado. Solicite uno nuevo.");
        }

        if (otp.getAttempts() >= MAX_OTP_ATTEMPTS) {
            otp.setUsed(true);
            otpCodeRepository.save(otp);
            throw new BadRequestException("Se superó el límite de intentos permitidos. Solicite un nuevo código.");
        }

        if (!passwordEncoder.matches(submittedCode, otp.getCodeHash())) {
            int updatedAttempts = otp.getAttempts() + 1;
            otp.setAttempts(updatedAttempts);
            if (updatedAttempts >= MAX_OTP_ATTEMPTS) {
                otp.setUsed(true);
            }
            otpCodeRepository.save(otp);
            throw new BadRequestException("Código de verificación incorrecto.");
        }

        otp.setUsed(true);
        otpCodeRepository.save(otp);
    }

    private String maskEmail(String email) {
        int atIndex = email.indexOf('@');
        if (atIndex <= 2) {
            return "***" + (atIndex >= 0 ? email.substring(atIndex) : "");
        }
        return email.substring(0, 2) + "***" + email.substring(atIndex);
    }

    private AuthResponse buildAuthResponse(User user, String accessToken, String refreshToken) {
        UserSummaryDto userSummary = UserSummaryDto.builder()
                .id(user.getId())
                .email(user.getEmail())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .phone(user.getPhone())
                .role(user.getRole())
                .createdAt(user.getCreatedAt())
                .build();

        return AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .expiresIn(tokenProvider.getExpirationMs() / 1000)
                .user(userSummary)
                .requiresTwoFactor(false)
                .build();
    }
}
