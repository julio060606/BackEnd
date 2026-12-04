package com.chasquifly.service;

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
import com.chasquifly.service.impl.AuthServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Suite de pruebas unitarias para validar la logica de negocio en AuthService.
 * Valida registro, 2FA OTP via Brevo, recuperacion de contrasena y rotacion de JWT.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private OtpCodeRepository otpCodeRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtTokenProvider tokenProvider;

    @Mock
    private BrevoEmailService brevoEmailService;

    @InjectMocks
    private AuthServiceImpl authService;

    private User sampleUser;
    private Authentication authentication;

    @BeforeEach
    void setUp() {
        UUID userId = UUID.randomUUID();
        sampleUser = User.builder()
                .id(userId)
                .email("demo@chasquifly.com")
                .passwordHash("hashed_password_123")
                .firstName("Demo")
                .lastName("Chasqui")
                .phone("+51999888777")
                .role("ROLE_USER")
                .isActive(true)
                .createdAt(OffsetDateTime.now())
                .build();

        UserPrincipal principal = new UserPrincipal(
                userId,
                "demo@chasquifly.com",
                "Password123",
                "Demo",
                "Chasqui",
                Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")),
                true
        );

        authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }

    @Test
    @DisplayName("Debe registrar un nuevo usuario con éxito y retornar tokens JWT")
    void testRegister_Success() {
        RegisterRequest request = RegisterRequest.builder()
                .firstName("Nuevo")
                .lastName("Usuario")
                .email("nuevo@chasquifly.com")
                .password("Password123")
                .phone("+51987654321")
                .build();

        when(userRepository.existsByEmail("nuevo@chasquifly.com")).thenReturn(false);
        when(passwordEncoder.encode("Password123")).thenReturn("encodedPassword");
        when(userRepository.save(any(User.class))).thenReturn(sampleUser);
        when(authenticationManager.authenticate(any())).thenReturn(authentication);
        when(tokenProvider.generateAccessToken(any())).thenReturn("mocked-access-token");
        when(tokenProvider.generateRefreshToken(anyString())).thenReturn("mocked-refresh-token");
        when(tokenProvider.getExpirationMs()).thenReturn(86400000L);

        AuthResponse response = authService.register(request);

        assertNotNull(response);
        assertFalse(response.isRequiresTwoFactor());
        assertEquals("mocked-access-token", response.getAccessToken());
        assertEquals("mocked-refresh-token", response.getRefreshToken());
        assertEquals("Bearer", response.getTokenType());
        assertEquals("demo@chasquifly.com", response.getUser().getEmail());

        verify(userRepository, times(1)).existsByEmail("nuevo@chasquifly.com");
        verify(passwordEncoder, times(1)).encode("Password123");
        verify(userRepository, times(1)).save(any(User.class));
    }

    @Test
    @DisplayName("Debe lanzar BadRequestException al registrar con un email ya existente")
    void testRegister_DuplicateEmail() {
        RegisterRequest request = RegisterRequest.builder()
                .firstName("Carlos")
                .lastName("Gomez")
                .email("demo@chasquifly.com")
                .password("Password123")
                .build();

        when(userRepository.existsByEmail("demo@chasquifly.com")).thenReturn(true);

        assertThrows(BadRequestException.class, () -> authService.register(request));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Debe iniciar desafío 2FA al autenticar con credenciales válidas y enviar OTP vía Brevo")
    void testLogin_TwoFactorChallenge_Success() {
        LoginRequest request = LoginRequest.builder()
                .email("demo@chasquifly.com")
                .password("Password123")
                .build();

        when(authenticationManager.authenticate(any())).thenReturn(authentication);
        when(userRepository.findByEmail("demo@chasquifly.com")).thenReturn(Optional.of(sampleUser));
        when(passwordEncoder.encode(anyString())).thenReturn("hashed-otp");
        when(tokenProvider.generateTwoFactorChallengeToken("demo@chasquifly.com")).thenReturn("challenge-jwt-token");

        AuthResponse response = authService.login(request);

        assertNotNull(response);
        assertTrue(response.isRequiresTwoFactor());
        assertEquals("challenge-jwt-token", response.getChallengeToken());
        assertEquals("de***@chasquifly.com", response.getMaskedEmail());
        assertNull(response.getAccessToken());

        verify(otpCodeRepository).invalidateActiveCodes(sampleUser.getId(), OtpPurpose.LOGIN_2FA);
        verify(otpCodeRepository).save(any(OtpCode.class));
        verify(brevoEmailService).sendOtpEmail(eq("demo@chasquifly.com"), eq("Demo"), anyString(), eq(OtpPurpose.LOGIN_2FA), eq(5));
    }

    @Test
    @DisplayName("Debe retornar tokens directos si twoFactorEnabled está desactivado")
    void testLogin_WithoutTwoFactor_Success() {
        ReflectionTestUtils.setField(authService, "twoFactorEnabled", false);

        LoginRequest request = LoginRequest.builder()
                .email("demo@chasquifly.com")
                .password("Password123")
                .build();

        when(authenticationManager.authenticate(any())).thenReturn(authentication);
        when(userRepository.findByEmail("demo@chasquifly.com")).thenReturn(Optional.of(sampleUser));
        when(tokenProvider.generateAccessToken(any())).thenReturn("mocked-access-token");
        when(tokenProvider.generateRefreshToken("demo@chasquifly.com")).thenReturn("mocked-refresh-token");
        when(tokenProvider.getExpirationMs()).thenReturn(86400000L);

        AuthResponse response = authService.login(request);

        assertNotNull(response);
        assertFalse(response.isRequiresTwoFactor());
        assertEquals("mocked-access-token", response.getAccessToken());
        assertEquals("demo@chasquifly.com", response.getUser().getEmail());
    }

    @Test
    @DisplayName("Debe verificar el código 2FA válido y emitir los tokens JWT definitivos")
    void testVerifyTwoFactor_Success() {
        VerifyTwoFactorRequest request = VerifyTwoFactorRequest.builder()
                .challengeToken("challenge-jwt-token")
                .code("123456")
                .build();

        OtpCode activeOtp = OtpCode.builder()
                .id(UUID.randomUUID())
                .user(sampleUser)
                .codeHash("hashed-123456")
                .purpose(OtpPurpose.LOGIN_2FA)
                .expiresAt(OffsetDateTime.now().plusMinutes(5))
                .attempts(0)
                .used(false)
                .build();

        when(tokenProvider.validateToken("challenge-jwt-token")).thenReturn(true);
        when(tokenProvider.getTokenType("challenge-jwt-token")).thenReturn("2FA_CHALLENGE");
        when(tokenProvider.getUsernameFromJwt("challenge-jwt-token")).thenReturn("demo@chasquifly.com");
        when(userRepository.findByEmail("demo@chasquifly.com")).thenReturn(Optional.of(sampleUser));
        when(otpCodeRepository.findFirstByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(sampleUser.getId(), OtpPurpose.LOGIN_2FA))
                .thenReturn(Optional.of(activeOtp));
        when(passwordEncoder.matches("123456", "hashed-123456")).thenReturn(true);
        when(tokenProvider.generateAccessToken(any())).thenReturn("final-access-token");
        when(tokenProvider.generateRefreshToken("demo@chasquifly.com")).thenReturn("final-refresh-token");
        when(tokenProvider.getExpirationMs()).thenReturn(86400000L);

        AuthResponse response = authService.verifyTwoFactor(request);

        assertNotNull(response);
        assertFalse(response.isRequiresTwoFactor());
        assertEquals("final-access-token", response.getAccessToken());
        assertTrue(activeOtp.getUsed());
        verify(otpCodeRepository).save(activeOtp);
    }

    @Test
    @DisplayName("Debe rechazar código 2FA incorrecto e incrementar el contador de intentos")
    void testVerifyTwoFactor_InvalidCode() {
        VerifyTwoFactorRequest request = VerifyTwoFactorRequest.builder()
                .challengeToken("challenge-jwt-token")
                .code("999999")
                .build();

        OtpCode activeOtp = OtpCode.builder()
                .id(UUID.randomUUID())
                .user(sampleUser)
                .codeHash("hashed-123456")
                .purpose(OtpPurpose.LOGIN_2FA)
                .expiresAt(OffsetDateTime.now().plusMinutes(5))
                .attempts(1)
                .used(false)
                .build();

        when(tokenProvider.validateToken("challenge-jwt-token")).thenReturn(true);
        when(tokenProvider.getTokenType("challenge-jwt-token")).thenReturn("2FA_CHALLENGE");
        when(tokenProvider.getUsernameFromJwt("challenge-jwt-token")).thenReturn("demo@chasquifly.com");
        when(userRepository.findByEmail("demo@chasquifly.com")).thenReturn(Optional.of(sampleUser));
        when(otpCodeRepository.findFirstByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(sampleUser.getId(), OtpPurpose.LOGIN_2FA))
                .thenReturn(Optional.of(activeOtp));
        when(passwordEncoder.matches("999999", "hashed-123456")).thenReturn(false);

        assertThrows(BadRequestException.class, () -> authService.verifyTwoFactor(request));
        assertEquals(2, activeOtp.getAttempts());
        assertFalse(activeOtp.getUsed());
        verify(otpCodeRepository).save(activeOtp);
    }

    @Test
    @DisplayName("Debe enviar código OTP al olvidar contraseña y permitir restablecerla")
    void testForgotAndResetPassword_Success() {
        ForgotPasswordRequest forgotReq = ForgotPasswordRequest.builder()
                .email("demo@chasquifly.com")
                .build();

        when(userRepository.findByEmail("demo@chasquifly.com")).thenReturn(Optional.of(sampleUser));
        when(passwordEncoder.encode(anyString())).thenReturn("hashed-reset-otp");

        authService.forgotPassword(forgotReq);

        verify(otpCodeRepository).invalidateActiveCodes(sampleUser.getId(), OtpPurpose.PASSWORD_RESET);
        verify(brevoEmailService).sendOtpEmail(eq("demo@chasquifly.com"), eq("Demo"), anyString(), eq(OtpPurpose.PASSWORD_RESET), eq(10));

        OtpCode resetOtp = OtpCode.builder()
                .id(UUID.randomUUID())
                .user(sampleUser)
                .codeHash("hashed-reset-otp")
                .purpose(OtpPurpose.PASSWORD_RESET)
                .expiresAt(OffsetDateTime.now().plusMinutes(10))
                .attempts(0)
                .used(false)
                .build();

        ResetPasswordRequest resetReq = ResetPasswordRequest.builder()
                .email("demo@chasquifly.com")
                .code("654321")
                .newPassword("NuevaPassword123")
                .build();

        when(otpCodeRepository.findFirstByUserIdAndPurposeAndUsedFalseOrderByCreatedAtDesc(sampleUser.getId(), OtpPurpose.PASSWORD_RESET))
                .thenReturn(Optional.of(resetOtp));
        when(passwordEncoder.matches("654321", "hashed-reset-otp")).thenReturn(true);
        when(passwordEncoder.encode("NuevaPassword123")).thenReturn("new_hashed_password");

        authService.resetPassword(resetReq);

        assertTrue(resetOtp.getUsed());
        assertEquals("new_hashed_password", sampleUser.getPasswordHash());
        verify(userRepository).save(sampleUser);
    }

    @Test
    @DisplayName("Debe propagar BadCredentialsException si la contraseña es incorrecta")
    void testLogin_InvalidCredentials() {
        LoginRequest request = LoginRequest.builder()
                .email("demo@chasquifly.com")
                .password("WrongPassword")
                .build();

        when(authenticationManager.authenticate(any()))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        assertThrows(BadCredentialsException.class, () -> authService.login(request));
        verify(userRepository, never()).findByEmail(anyString());
    }

    @Test
    @DisplayName("Debe lanzar ResourceNotFoundException si el usuario no existe tras la autenticación")
    void testLogin_UserNotFound() {
        LoginRequest request = LoginRequest.builder()
                .email("inexistente@chasquifly.com")
                .password("Password123")
                .build();

        when(authenticationManager.authenticate(any())).thenReturn(authentication);
        when(userRepository.findByEmail("inexistente@chasquifly.com")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> authService.login(request));
    }

    @Test
    @DisplayName("Debe refrescar el access token exitosamente con un refresh token válido")
    void testRefreshToken_Success() {
        RefreshTokenRequest request = new RefreshTokenRequest("valid-refresh-token");

        when(tokenProvider.validateToken("valid-refresh-token")).thenReturn(true);
        when(tokenProvider.getTokenType("valid-refresh-token")).thenReturn("REFRESH");
        when(tokenProvider.getUsernameFromJwt("valid-refresh-token")).thenReturn("demo@chasquifly.com");
        when(userRepository.findByEmail("demo@chasquifly.com")).thenReturn(Optional.of(sampleUser));
        when(tokenProvider.generateAccessToken(any())).thenReturn("new-access-token");
        when(tokenProvider.generateRefreshToken("demo@chasquifly.com")).thenReturn("new-refresh-token");
        when(tokenProvider.getExpirationMs()).thenReturn(86400000L);

        AuthResponse response = authService.refreshToken(request);

        assertNotNull(response);
        assertEquals("new-access-token", response.getAccessToken());
        assertEquals("new-refresh-token", response.getRefreshToken());
    }

    @Test
    @DisplayName("Debe lanzar BadRequestException si el refresh token es inválido o expirado")
    void testRefreshToken_InvalidToken() {
        RefreshTokenRequest request = new RefreshTokenRequest("invalid-token");

        when(tokenProvider.validateToken("invalid-token")).thenReturn(false);

        assertThrows(BadRequestException.class, () -> authService.refreshToken(request));
        verify(userRepository, never()).findByEmail(anyString());
    }
}
