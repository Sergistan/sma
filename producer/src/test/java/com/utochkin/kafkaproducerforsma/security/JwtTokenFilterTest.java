package com.utochkin.kafkaproducerforsma.security;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Фильтр REST-запросов: Bearer-токен из заголовка Authorization кладёт
 * Authentication в SecurityContext.
 * <p>
 * Фильтр не роняет запрос из-за ошибок JWT — запрос просто остаётся
 * анонимным, а 401/403 решает цепочка авторизации. Необработанной была
 * ветка «заголовок есть, но не Bearer» (строка целиком уходит в
 * проверку) и ветка «провайдер вернул null вместо Authentication».
 * <p>
 * Гарантия класса: ошибка JWT никогда не превращается в 500, а запрос
 * либо аутентифицирован, либо остаётся анонимным.
 */
@ExtendWith(MockitoExtension.class)
class JwtTokenFilterTest {

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    private JwtTokenFilter filter;

    // Свежий фильтр на каждый тест и пустой контекст: результат теста
    // не зависит от порядка выполнения тестов класса.
    @BeforeEach
    void setUp() {
        filter = new JwtTokenFilter(jwtTokenProvider);
        SecurityContextHolder.clearContext();
    }

    // Очистка контекста потока: он общий для всех тестов, поэтому без
    // очистки анонимный остаток теста утекает в следующий.
    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // Пропуск запроса через фильтр: возвращается цепочка, по которой видно,
    // что запрос не оборван и дошёл до конца.
    private MockFilterChain filterWithHeader(String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        // Цепочка без фильтров: последний элемент просто запоминает
        // прошедший запрос — так видно, что фильтр запрос не оборвал.
        MockFilterChain chain = new MockFilterChain();
        try {
            filter.doFilter(request, response, chain);
        } catch (ServletException | IOException e) {
            // Фильтр не должен бросать checked-исключения: отказ JWT
            // проходит дальше по цепочке, а 401 ставит авторизация.
            throw new IllegalStateException("Фильтр не должен ронять запрос", e);
        }
        return chain;
    }

    // Запрос без заголовка Authorization остаётся анонимным.
    @Test
    void noAuthorizationHeaderLeavesRequestAnonymous() {
        MockFilterChain chain = filterWithHeader(null);

        Assertions.assertNull(SecurityContextHolder.getContext().getAuthentication());
        Assertions.assertNotNull(chain.getRequest(), "Цепочка фильтров обязана быть пройдена");
        verifyNoInteractions(jwtTokenProvider);
    }

    // Валидный access-токен: Authentication попадает в контекст запроса.
    @Test
    void validTokenSetsAuthenticationInContext() {
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                "Sergey", "", List.of());
        when(jwtTokenProvider.validateAccessToken("valid-token")).thenReturn(true);
        when(jwtTokenProvider.getAuthentication("valid-token")).thenReturn(authentication);

        MockFilterChain chain = filterWithHeader("Bearer valid-token");

        Assertions.assertSame(authentication, SecurityContextHolder.getContext().getAuthentication());
        Assertions.assertNotNull(chain.getRequest());
    }

    // Провайдер подтвердил токен, но Authentication не собрал (null) —
    // запрос остаётся анонимным, ошибки не происходит.
    @Test
    void validTokenWithNullAuthenticationLeavesContextEmpty() {
        when(jwtTokenProvider.validateAccessToken("valid-token")).thenReturn(true);
        when(jwtTokenProvider.getAuthentication("valid-token")).thenReturn(null);

        MockFilterChain chain = filterWithHeader("Bearer valid-token");

        Assertions.assertNull(SecurityContextHolder.getContext().getAuthentication());
        Assertions.assertNotNull(chain.getRequest());
    }

    // Токен, который провайдер считает недействительным: запрос анонимный.
    @Test
    void invalidTokenLeavesRequestAnonymous() {
        when(jwtTokenProvider.validateAccessToken("invalid-token")).thenReturn(false);

        MockFilterChain chain = filterWithHeader("Bearer invalid-token");

        Assertions.assertNull(SecurityContextHolder.getContext().getAuthentication());
        Assertions.assertNotNull(chain.getRequest());
    }

    // Битый токен: JwtException перехватывается, запрос не падает —
    // его отсечёт цепочка авторизации (401).
    @Test
    void invalidTokenIsSwallowedAndChainContinues() {
        when(jwtTokenProvider.validateAccessToken("not-a-jwt")).thenThrow(new JwtException("malformed"));

        MockFilterChain chain = filterWithHeader("Bearer not-a-jwt");

        Assertions.assertNull(SecurityContextHolder.getContext().getAuthentication());
        Assertions.assertNotNull(chain.getRequest(), "Ошибка JWT не должна обрывать цепочку фильтров");
    }

    // Заголовок без префикса "Bearer " уходит в проверку целиком:
    // фильтр не стрипет префикс, если его нет, — отсекает провайдер.
    @Test
    void nonBearerHeaderIsPassedToProviderAsIs() {
        when(jwtTokenProvider.validateAccessToken("Basic dXNlcjpwYXNz")).thenReturn(false);

        MockFilterChain chain = filterWithHeader("Basic dXNlcjpwYXNz");

        Assertions.assertNull(SecurityContextHolder.getContext().getAuthentication());
        Assertions.assertNotNull(chain.getRequest());
        verify(jwtTokenProvider).validateAccessToken("Basic dXNlcjpwYXNz");
    }

    // Префикс "Bearer " без токена: пустая строка, провайдер её отвергает.
    @Test
    void bearerPrefixWithoutTokenIsIgnored() {
        when(jwtTokenProvider.validateAccessToken("")).thenReturn(false);

        MockFilterChain chain = filterWithHeader("Bearer ");

        Assertions.assertNull(SecurityContextHolder.getContext().getAuthentication());
        Assertions.assertNotNull(chain.getRequest());
        verify(jwtTokenProvider).validateAccessToken(anyString());
    }
}
