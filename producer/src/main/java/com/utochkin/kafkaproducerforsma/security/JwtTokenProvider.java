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
    public String createAccessToken(final Long userId, final String username, final Role role) {
        Claims claims = Jwts.claims().setSubject(username);
        claims.put("id", userId);
        claims.put("role", role);
        claims.put("typ", "access");
        Instant validity = Instant.now()
                .plus(jwtProperties.getAccess(), ChronoUnit.HOURS);
        return Jwts.builder().
                setClaims(claims).setExpiration(Date.from(validity))
                .signWith(key)
                .compact();
    }

    // Долгоживущий токен (30 дней): используется только для получения новой пары
    // токенов через эндпоинт /refresh.
    public String createRefreshToken(final Long userId, final String username) {
        Claims claims = Jwts.claims().setSubject(username);
        claims.put("id", userId);
        claims.put("typ", "refresh");
        Instant validity = Instant.now()
                .plus(jwtProperties.getRefresh(), ChronoUnit.DAYS);
        return Jwts.builder().setClaims(claims).setExpiration(Date.from(validity))
                .signWith(key)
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
    public boolean validateToken(final String token, final String expectedType) {
        Jws<Claims> claims = Jwts
                .parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token);
        return !claims.getBody().getExpiration().before(new Date())
                && expectedType.equals(claims.getBody().get("typ"));
    }

    private String getId(final String token) {
        return Jwts
                .parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody()
                .get("id")
                .toString();
    }

    private String getUsername(final String token) {
        return Jwts
                .parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody()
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
