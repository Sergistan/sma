package com.utochkin.kafkaproducerforsma.security;


import com.utochkin.kafkaproducerforsma.dto.response.JwtResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.props.JwtProperties;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

@Service
@RequiredArgsConstructor
public class JwtTokenProvider {

    private final JwtProperties jwtProperties;

    private final UserDetailsService userDetailsService;
    private final UserService userService;
    private SecretKey key;

    @PostConstruct
    public void init() {
        this.key = Keys.hmacShaKeyFor(jwtProperties.getSecret().getBytes());
    }

    // Короткоживущий токен для REST-запросов; несёт роль пользователя для авторизации.
    // Claim "typ" отделяет access-токены от refresh-токенов, чтобы утёкший
    // refresh-токен нельзя было подставить в заголовок Authorization как access.
    // API JJWT 0.12: subject/claim/expiration вместо deprecated set*-методов.
    public String createAccessToken(final Long userId, final String username, final Role role) {
        Instant validity = Instant.now()
                .plus(jwtProperties.getAccess(), ChronoUnit.HOURS);
        return Jwts.builder()
                .subject(username)
                .claim("id", userId)
                .claim("role", role)
                .claim("typ", "access")
                .expiration(Date.from(validity))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    // Долгоживущий токен (30 дней): используется только для получения новой пары
    // токенов через эндпоинт /refresh.
    public String createRefreshToken(final Long userId, final String username) {
        Instant validity = Instant.now()
                .plus(jwtProperties.getRefresh(), ChronoUnit.DAYS);
        return Jwts.builder()
                .subject(username)
                .claim("id", userId)
                .claim("typ", "refresh")
                .expiration(Date.from(validity))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    // Принимает только refresh-токены: access-токен здесь получит отказ (403).
    public JwtResponse refreshUserTokens(final String refreshToken) {
        JwtResponse jwtResponse = new JwtResponse();
        if (!validateToken(refreshToken, "refresh")) {
            throw new ForbiddenException("Access denied");
        }
        Long userId = Long.valueOf(getId(refreshToken));
        User user = userService.getById(userId);
        jwtResponse.setId(userId);
        jwtResponse.setName(user.getName());
        jwtResponse.setAccessToken(
                createAccessToken(userId, user.getName(), user.getRole())
        );
        jwtResponse.setRefreshToken(
                createRefreshToken(userId, user.getName())
        );
        return jwtResponse;
    }

    public boolean validateAccessToken(final String token) {
        return validateToken(token, "access");
    }

    // За один проход проверяет подпись, срок действия и ожидаемый тип токена.
    // parseSignedClaims сам бросает исключение при битой подписи или просрочке
    // (JwtTokenFilter ловит его и оставляет запрос анонимным), поэтому здесь
    // остаётся сверить только claim "typ".
    public boolean validateToken(final String token, final String expectedType) {
        Jws<Claims> claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token);
        return expectedType.equals(claims.getPayload().get("typ"));
    }

    // Id пользователя, зашитый в токен (используется в /refresh).
    private String getId(final String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload()
                .get("id")
                .toString();
    }

    // Имя пользователя (subject) из токена — для загрузки UserDetails.
    private String getUsername(final String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload()
                .getSubject();
    }

    public Authentication getAuthentication(final String token) {
        String username = getUsername(token);
        UserDetails userDetails
                = userDetailsService.loadUserByUsername(username);
        return new UsernamePasswordAuthenticationToken(userDetails,
                "",
                userDetails.getAuthorities());
    }

}
