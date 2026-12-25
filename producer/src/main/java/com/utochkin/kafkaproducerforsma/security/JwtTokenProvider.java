package com.utochkin.kafkaproducerforsma.security;


import com.utochkin.kafkaproducerforsma.dto.response.TokenResponse;
import com.utochkin.kafkaproducerforsma.exceptions.ForbiddenException;
import com.utochkin.kafkaproducerforsma.models.Role;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.props.JwtProperties;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;

/**
 * Создание и проверка JWT-токенов (access/refresh) на библиотеке JJWT.
 * Access-токен короткоживущий, идёт в заголовок Authorization REST- и
 * STOMP-запросов; refresh-токен живёт долго и используется только для
 * получения новой пары токенов через /refresh. Поле claim "typ" не позволяет
 * подменить один тип токена другим. Подпись — HS256, секрет и время жизни
 * задаются в JwtProperties и инициализируются в init() после создания бина.
 */
@Service
@RequiredArgsConstructor
public class JwtTokenProvider {

    private final JwtProperties jwtProperties;

    private final UserService userService;
    private SecretKey key;

    // Секрет подписи готовится после сборки бина: JwtProperties уже
    // заполнены, Keys.hmacShaKeyFor требует байты секрета не слабее 256 бит.
    @PostConstruct
    public void init() {
        this.key = Keys.hmacShaKeyFor(jwtProperties.getSecret().getBytes());
    }

    // Короткоживущий токен для REST-запросов; несёт роль пользователя для авторизации.
    // Поле claim "typ" отделяет access-токены от refresh-токенов, чтобы утёкший
    // refresh-токен нельзя было подставить в заголовок Authorization как access.
    public String createAccessToken(final Long userId, final String username, final Role role) {
        Instant validity = Instant.now()
                .plus(jwtProperties.getAccess());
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
                .plus(jwtProperties.getRefresh());
        return Jwts.builder()
                .subject(username)
                .claim("id", userId)
                .claim("typ", "refresh")
                .expiration(Date.from(validity))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    // Принимает только refresh-токены: access-токен здесь получит отказ (403).
    public TokenResponse refreshUserTokens(final String refreshToken) {
        TokenResponse tokenResponse = new TokenResponse();
        // Один парсинг вместо двух (валидация + повторное чтение claims):
        // подпись и срок действия проверяет сам parseSignedClaims, тип —
        // сравнением claim "typ". Мусорный/просроченный/подделанный токен
        // и токен не того типа отклоняются одинаково (403), JwtException не
        // должен вылетать наружу как HTTP 500.
        Claims claims;
        try {
            claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(refreshToken)
                    .getPayload();
        } catch (JwtException | IllegalArgumentException e) {
            throw new ForbiddenException("Доступ запрещён");
        }
        if (!"refresh".equals(claims.get("typ"))) {
            throw new ForbiddenException("Доступ запрещён");
        }
        // Значение claim "id" после JSON-парсинга может прийти Integer'ом, а не Long'ом:
        // идём через Number.longValue(), чтобы не зависеть от размера числа.
        Long userId = ((Number) claims.get("id")).longValue();
        User user = userService.getById(userId);
        tokenResponse.setId(userId);
        tokenResponse.setName(user.getName());
        tokenResponse.setAccessToken(
                createAccessToken(userId, user.getName(), user.getRole())
        );
        tokenResponse.setRefreshToken(
                createRefreshToken(userId, user.getName())
        );
        return tokenResponse;
    }

    // Точка входа для REST-фильтра и STOMP-интерсептора: принимает только
    // access-тип (refresh как access не пройдёт).
    public boolean validateAccessToken(final String token) {
        return validateToken(token, "access");
    }

    // За один проход проверяет подпись, срок действия и ожидаемый тип токена.
    // Метод parseSignedClaims сам бросает исключение при битой подписи или
    // просрочке (JwtTokenFilter ловит его и оставляет запрос анонимным),
    // поэтому здесь остаётся сверить только claim "typ".
    public boolean validateToken(final String token, final String expectedType) {
        Jws<Claims> claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token);
        return expectedType.equals(claims.getPayload().get("typ"));
    }

    // Объект Authentication собирается прямо из claims токена (id, subject, role) —
    // без обращения к БД: stateless-JWT не должен делать запрос на каждый
    // REST-вызов и каждый STOMP CONNECT. Плата за это: смена роли или
    // блокировка пользователя подействует только после истечения access-токена.
    public Authentication getAuthentication(final String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        // Значение claim "id" после JSON-парсинга может прийти Integer'ом, а не Long'ом:
        // идём через Number.longValue(), чтобы не зависеть от размера числа.
        JwtEntity principal = new JwtEntity(
                ((Number) claims.get("id")).longValue(),
                claims.getSubject(),
                null,
                null,
                Role.valueOf(String.valueOf(claims.get("role")))
        );
        return new UsernamePasswordAuthenticationToken(principal,
                "",
                principal.getAuthorities());
    }

}
