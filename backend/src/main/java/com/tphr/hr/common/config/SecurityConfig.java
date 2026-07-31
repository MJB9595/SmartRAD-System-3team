package com.tphr.hr.common.config;

import com.tphr.hr.system.auth.jwt.JwtAuthenticationFilter;
import com.tphr.hr.system.auth.jwt.JwtTokenProvider;
import com.tphr.hr.system.auth.security.RoleMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtTokenProvider jwtTokenProvider;

    @Value("${app.cors.allowed-origins}")
    private List<String> allowedOrigins;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/error", "/auth/login").permitAll()
                        // 공통코드: 조회는 로그인 사용자, 마스터 변경은 관리자/인사담당자만.
                        // (여러 화면의 셀렉트박스가 조회에 의존하므로 읽기까지 role 로 좁히지 않는다)
                        .requestMatchers(HttpMethod.GET, "/common-codes", "/common-codes/**").authenticated()
                        .requestMatchers("/common-codes", "/common-codes/**")
                            .hasAnyAuthority(RoleMapper.ROLE_ADMIN, RoleMapper.ROLE_HR)
                        // 급여 기준정보(기본급표/수당/공제): 변경은 관리자/인사담당자만.
                        // 조회는 PAYROLL_INFO 메뉴 권한이 일반직원/수간호사에게도 부여되어 있어 인증만 요구한다.
                        // (회사 기준정보를 전 직원에게 보여줄지는 별도 정책 결정 필요)
                        .requestMatchers(HttpMethod.GET, "/payroll-settings/**").authenticated()
                        .requestMatchers("/payroll-settings/**")
                            .hasAnyAuthority(RoleMapper.ROLE_ADMIN, RoleMapper.ROLE_HR)
                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex
                        // 미인증은 401, 권한 부족은 403 으로 구분해 내려준다 (기본값은 둘 다 403)
                        .authenticationEntryPoint((req, res, e) ->
                                res.sendError(HttpServletResponse.SC_UNAUTHORIZED, "인증이 필요합니다."))
                        .accessDeniedHandler((req, res, e) ->
                                res.sendError(HttpServletResponse.SC_FORBIDDEN, "접근 권한이 없습니다."))
                )
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .addFilterBefore(new JwtAuthenticationFilter(jwtTokenProvider), UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        // "*" + allowCredentials 조합은 임의 사이트가 자격증명 요청을 보낼 수 있어 금지.
        // 허용 오리진은 app.cors.allowed-origins 로 주입한다.
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
