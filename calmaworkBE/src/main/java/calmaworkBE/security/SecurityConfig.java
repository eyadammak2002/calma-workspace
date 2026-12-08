package calmaworkBE.security;

import calmaworkBE.dao.UserRepository;
import calmaworkBE.entities.enums.Role;
import calmaworkBE.service.interfaces.TokenBlacklistService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Publics : POST /api/auth/register et POST /api/auth/login. Tout le reste exige un JWT valide.
 * <p>
 * US03 : {@code @EnableMethodSecurity} permet @PreAuthorize("hasRole('GERANT')") sur les contrôleurs/services ;
 * les autorités sont ROLE_ + valeur de l'enum Role (voir JwtAuthenticationFilter).
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtService jwtService,
                                                   TokenBlacklistService blacklist,
                                                   UserRepository userRepository,
                                                   RestAuthenticationEntryPoint entryPoint,
                                                   RestAccessDeniedHandler accessDeniedHandler) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable) // API stateless : JWT dans l'en-tête, pas de cookie de session
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable) // la déconnexion est POST /api/auth/logout (liste noire)
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll() // préflight CORS
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                                "/api/auth/parent/activation", "/api/auth/google").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/parent/invitation/*", "/api/auth/google/config").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/salles", "/api/public/tarifs").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/salles/*/photos/*/content").permitAll()
                        // Cloisonnement par préfixe d'URL (complété par @PreAuthorize sur les contrôleurs)
                        .requestMatchers("/api/gerant/**").hasRole(Role.GERANT.name())
                        .requestMatchers("/api/suivi/**").hasRole(Role.AGENT_SUIVI.name())
                        .requestMatchers("/api/parent/**").hasRole(Role.PARENT.name())
                        .requestMatchers("/api/paiement/**").hasRole(Role.AGENT_PAIEMENT.name())
                        // US2 : autorisation parentale via jeton — accessible sans compte ni JWT
                        .requestMatchers("/api/autorisations/public/**").permitAll()
                        // US20 : accessible aussi au gérant pour consulter les impayés
                        .requestMatchers(HttpMethod.GET, "/api/paiements/impayees")
                                .hasAnyRole(Role.AGENT_PAIEMENT.name(), Role.GERANT.name())
                        .requestMatchers("/api/paiements/**").hasRole(Role.AGENT_PAIEMENT.name())
                        // US06 : règles de réservation lisibles par tout utilisateur connecté, modifiables par le gérant
                        .requestMatchers(HttpMethod.GET, "/api/regles-reservation/**").authenticated()
                        .requestMatchers("/api/regles-reservation/**").hasRole(Role.GERANT.name())
                        // US14 : tarifs lisibles par tout utilisateur connecté, modifiables par le gérant
                        .requestMatchers(HttpMethod.GET, "/api/tarifs/**").authenticated()
                        .requestMatchers("/api/tarifs/**").hasRole(Role.GERANT.name())
                        // US09 : seule une personne inscrite réserve ; le catalogue complet reste réservé aux connectés
                        .requestMatchers("/api/reservations/**").hasRole(Role.INSCRIT.name())
                        .requestMatchers(HttpMethod.GET, "/api/salles/**").authenticated()
                        .anyRequest().authenticated())
                .addFilterBefore(new JwtAuthenticationFilter(jwtService, blacklist, userRepository),
                        UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${calma.cors.allowed-origins:http://localhost:4200}") List<String> allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
