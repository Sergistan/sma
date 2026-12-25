package com.utochkin.kafkaproducerforsma.config;

import com.utochkin.kafkaproducerforsma.security.JwtTokenFilter;
import com.utochkin.kafkaproducerforsma.security.JwtTokenProvider;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.util.List;

/**
 * Конфигурация безопасности и общих бинов producer'а: OpenAPI, PasswordEncoder,
 * AuthenticationManager и цепочка security-фильтров с JWT.
 * RustFS вынесен в RustfsConfig, кэш (Redis) настраивается автоматически
 * через spring.cache.type=redis.
 */
@Configuration
@EnableWebSecurity
// Включает @PreAuthorize на контроллерах: без этой аннотации Spring
// Security 6 метод-безопасность молча не применяет, и защиту держали бы
// только URL-правила filterChain и проверки в сервисах.
@EnableMethodSecurity
public class AppConfig {

    // Спецификация OpenAPI с описанием Bearer-авторизации для Swagger UI.
    @Bean
    public OpenAPI openAPI() {
        Server server = new Server();
        server.setUrl("http://localhost:8080");
        server.description("Локальный сервер");
        return new OpenAPI()
                .servers(List.of(server))
                .addSecurityItem(new SecurityRequirement()
                        .addList("bearerAuth"))
                .components(
                        new Components()
                                .addSecuritySchemes("bearerAuth",
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT")
                                )
                )
                .info(new Info()
                        .title("Social-Media-Api")
                        .description("Спецификация для проекта Social-Media-Api.")
                        .version("v.1")
                );
    }

    // BCrypt для хеширования паролей при регистрации.
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    // Менеджер аутентификации для проверки логина/пароля в AuthServiceImpl.
    @Bean
    public AuthenticationManager authenticationManager(
            final AuthenticationConfiguration configuration
    ) throws Exception {
        return configuration.getAuthenticationManager();
    }

    // Зависимость JwtTokenProvider приходит ПАРАМЕТРОМ метода, а не полем
    // конфигурации: иначе возникает цикл AppConfig -> JwtTokenProvider ->
    // UserServiceImpl -> PasswordEncoder (бин AppConfig). При параметре метода
    // Spring сначала создаёт сам конфиг и его простые бины, и только потом
    // разрешает зависимость фильтра. @Lazy для этого не нужен.
    @Bean
    public SecurityFilterChain filterChain(final HttpSecurity httpSecurity,
                                           final JwtTokenProvider tokenProvider)
            throws Exception {
        httpSecurity
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(sessionManagement ->
                        sessionManagement
                                .sessionCreationPolicy(
                                        SessionCreationPolicy.STATELESS
                                )
                )
                .exceptionHandling(configurer ->
                        configurer.authenticationEntryPoint(
                                        (request, response, exception) -> {
                                            response.setStatus(
                                                    HttpStatus.UNAUTHORIZED
                                                            .value()
                                            );
                                            response.getWriter()
                                                    .write("Требуется аутентификация.");
                                        })
                                .accessDeniedHandler(
                                        (request, response, exception) -> {
                                            response.setStatus(
                                                    HttpStatus.FORBIDDEN
                                                            .value()
                                            );
                                            response.getWriter()
                                                    .write("Доступ запрещён.");
                                        }))
                // Эндпоинт /ws/** остаётся публичным: HTTP-хендшейк открыт, но сама
                // STOMP-сессия аутентифицируется интерцептором AuthChannelInterceptor
                // на CONNECT.
                // Эндпоинт /actuator/health открыт, чтобы Docker HEALTHCHECK мог
                // проверять приложение.
                .authorizeHttpRequests(configurer ->
                        // Путь /v3/api-docs.yaml обрабатывается отдельно: слэш-паттерн
                        // /v3/api-docs/** не покрывает вариант с расширением .yaml.
                        // Путь /swagger-ui.html обрабатывается отдельно: это входной
                        // редирект на /swagger-ui/index.html — паттерн /swagger-ui/**
                        // его тоже не покрывает (путь без слэша).
                        // Списки всех постов/пользователей/чатов — только ADMIN.
                        // Правила привязаны к HTTP-методу: POST /api/v1/posts
                        // (создание поста) остаётся доступным обычным пользователям.
                        configurer.requestMatchers("/api/v1/auth/**", "/start/**", "/ws/**", "/actuator/health", "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-resources/*")
                                .permitAll()
                                .requestMatchers(HttpMethod.GET, "/api/v1/posts").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/v1/users").hasRole("ADMIN")
                                .requestMatchers(HttpMethod.GET, "/api/v1/chats").hasRole("ADMIN")
                                .anyRequest().authenticated())
                .addFilterBefore(new JwtTokenFilter(tokenProvider),
                        UsernamePasswordAuthenticationFilter.class);

        return httpSecurity.build();
    }
}
