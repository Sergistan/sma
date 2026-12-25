package com.utochkin.kafkaproducerforsma.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.GenericFilterBean;

import java.io.IOException;

/**
 * Фильтр REST-запросов: достаёт Bearer-токен из заголовка Authorization и,
 * если это валидный access-токен, кладёт Authentication в SecurityContext.
 * Ошибки JWT не роняют запрос — он просто остаётся анонимным (дальше решает
 * цепочка авторизации: 401 для защищённых эндпоинтов).
 */
@Slf4j
@AllArgsConstructor
public class JwtTokenFilter extends GenericFilterBean {
    private final JwtTokenProvider jwtTokenProvider;

    // Кладёт Authentication в SecurityContext, если заголовок Authorization
    // содержит валидный access-токен; при ошибке JWT запрос продолжается
    // анонимным (дальше решает цепочка авторизации).
    @Override
    public void doFilter(final ServletRequest servletRequest, final ServletResponse servletResponse,
                         final FilterChain filterChain) throws ServletException, IOException {
        String bearerToken = ((HttpServletRequest) servletRequest).getHeader("Authorization");
        if (bearerToken != null && bearerToken.startsWith("Bearer ")) {
            bearerToken = bearerToken.substring(7);
        }
        try {
            if (bearerToken != null && jwtTokenProvider.validateAccessToken(bearerToken)) {
                Authentication authentication = jwtTokenProvider.getAuthentication(bearerToken);
                if (authentication != null) {
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            }
        } catch (Exception e) {
            log.debug("Проверка JWT пропущена: {}", e.getMessage());
        }
        filterChain.doFilter(servletRequest, servletResponse);
    }
}
