package com.utochkin.kafkaproducerforsma.security;

import com.utochkin.kafkaproducerforsma.dto.response.JwtResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.props.JwtProperties;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetailsService;

import java.util.Base64;

import static org.mockito.Mockito.when;

/**
 * Проверяет разделение access- и refresh-токенов по claim'у "typ":
 * refresh не должен проходить как access, access не должен годиться
 * для обновления пары токенов.
 */
@ExtendWith(MockitoExtension.class)
class JwtTokenProviderTest {

    @Mock
    private UserDetailsService userDetailsService;
    @Mock
    private UserService userService;

    private JwtTokenProvider tokenProvider;

    @BeforeEach
    void setUp() {
        JwtProperties jwtProperties = new JwtProperties();
        jwtProperties.setSecret(Base64.getEncoder().encodeToString(new byte[32]));
        jwtProperties.setAccess(6);
        jwtProperties.setRefresh(30);
        tokenProvider = new JwtTokenProvider(jwtProperties, userDetailsService, userService);
        tokenProvider.init();
    }

    // Свежий access-токен должен проходить проверку validateAccessToken.
    @Test
    void accessTokenIsValidAsAccess() {
        String token = tokenProvider.createAccessToken(1L, "Sergey", Role.ROLE_USER);
        Assertions.assertTrue(tokenProvider.validateAccessToken(token));
    }

    // Refresh-токен не должен проходить как access (claim typ = refresh).
    @Test
    void refreshTokenIsRejectedAsAccess() {
        String token = tokenProvider.createRefreshToken(1L, "Sergey");
        Assertions.assertFalse(tokenProvider.validateAccessToken(token));
    }

    // Refresh-токен валиден именно как refresh.
    @Test
    void refreshTokenIsAcceptedForRefresh() {
        String token = tokenProvider.createRefreshToken(1L, "Sergey");
        Assertions.assertTrue(tokenProvider.validateToken(token, "refresh"));
    }

    // Попытка обменять access-токен в /refresh должна дать 403.
    @Test
    void refreshUserTokensWithAccessTokenThrowsAccessDenied() {
        String accessToken = tokenProvider.createAccessToken(1L, "Sergey", Role.ROLE_USER);
        Assertions.assertThrows(ForbiddenException.class, () -> tokenProvider.refreshUserTokens(accessToken));
    }

    // Валидный refresh-токен обменивается на новую рабочую пару токенов.
    @Test
    void refreshUserTokensWithRefreshTokenReturnsNewTokens() {
        User user = User.builder().id(1L).name("Sergey").role(Role.ROLE_USER).build();
        when(userService.getById(1L)).thenReturn(user);

        String refreshToken = tokenProvider.createRefreshToken(1L, "Sergey");
        JwtResponse response = tokenProvider.refreshUserTokens(refreshToken);

        Assertions.assertNotNull(response.getAccessToken());
        Assertions.assertTrue(tokenProvider.validateAccessToken(response.getAccessToken()));
        Assertions.assertTrue(tokenProvider.validateToken(response.getRefreshToken(), "refresh"));
    }

}
