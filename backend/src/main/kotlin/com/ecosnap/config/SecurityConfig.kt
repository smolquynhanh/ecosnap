package com.ecosnap.config

import com.ecosnap.common.ErrorResponse
import com.ecosnap.security.JwtAuthFilter
import jakarta.servlet.DispatcherType
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import tools.jackson.databind.json.JsonMapper

@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtAuthFilter: JwtAuthFilter,
    private val jsonMapper: JsonMapper,
    private val appPropertiesProvider: ObjectProvider<AppProperties>,
) {

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder(10)

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val config = CorsConfiguration().apply {
            allowedOriginPatterns = appPropertiesProvider.ifAvailable?.parsedCorsOriginPatterns() ?: listOf("*")
            allowedMethods = listOf("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
            allowedHeaders = listOf("*")
        }
        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/**", config)
        }
    }

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain =
        http
            .csrf { it.disable() }
            .cors { }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .exceptionHandling { exceptions ->
                exceptions.authenticationEntryPoint { _, response, _ ->
                    writeError(
                        response = response,
                        status = HttpServletResponse.SC_UNAUTHORIZED,
                        code = "UNAUTHORIZED",
                        message = "Thiếu hoặc sai token đăng nhập",
                    )
                }
                exceptions.accessDeniedHandler { _, response, _ ->
                    writeError(
                        response = response,
                        status = HttpServletResponse.SC_FORBIDDEN,
                        code = "FORBIDDEN",
                        message = "Bạn không có quyền truy cập tài nguyên này",
                    )
                }
            }
            .authorizeHttpRequests { auth ->
                auth
                    // Lượt ASYNC chỉ kết thúc response đã được cấp quyền (xuất ZIP); không có token nên sẽ bị từ chối nhầm
                    .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/health").permitAll()
                    .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/auth/register",
                        "/api/v1/auth/login",
                        "/api/v1/auth/confirm",
                        "/api/v1/auth/resend-code",
                        "/api/v1/auth/forgot-password",
                        "/api/v1/auth/reset-password",
                    ).permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/categories/**").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/items/**").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/collection-points/**").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/models/latest").permitAll()
                    .requestMatchers(HttpMethod.GET, "/uploads/**", "/static/**").permitAll()
                    // Chỉ là giao diện tĩnh; dữ liệu vẫn nằm sau /api/v1/admin/** (ROLE_ADMIN)
                    .requestMatchers(HttpMethod.GET, "/admin", "/admin/**").permitAll()
                    .requestMatchers("/api/v1/scans/**").hasRole("USER")
                    .requestMatchers(HttpMethod.GET, "/api/v1/rewards/redemptions/by-code/**").authenticated()
                    .requestMatchers("/api/v1/rewards/**").hasRole("USER")
                    .requestMatchers(HttpMethod.GET, "/api/v1/partner/receipts/**").authenticated()
                    .requestMatchers(HttpMethod.POST, "/api/v1/partner/redemptions/verify").hasRole("PARTNER")
                    .requestMatchers(HttpMethod.POST, "/api/v1/partner/plants/items").hasAnyRole("PARTNER_MANAGER", "ADMIN")
                    .requestMatchers(HttpMethod.PUT, "/api/v1/partner/plants/**").hasAnyRole("PARTNER_MANAGER", "ADMIN")
                    .requestMatchers("/api/v1/partner/staff/**", "/api/v1/partner/profile", "/api/v1/partner/stats")
                        .hasAnyRole("PARTNER_MANAGER", "ADMIN")
                    .requestMatchers("/api/v1/partner/**").hasAnyRole("PARTNER", "ADMIN")
                    .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                    .anyRequest().authenticated()
            }
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter::class.java)
            .build()

    private fun writeError(
        response: HttpServletResponse,
        status: Int,
        code: String,
        message: String,
    ) {
        response.status = status
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = "UTF-8"
        jsonMapper.writeValue(response.writer, ErrorResponse.of(code, message))
    }
}
