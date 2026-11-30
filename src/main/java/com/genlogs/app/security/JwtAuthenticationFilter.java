package com.genlogs.app.security;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private final JwtUtil jwtUtil;
    private final CustomUserDetailsService userDetailsService;

    // Las rutas de autenticación (login, recuperar contraseña, etc.) son públicas:
    // ignoramos cualquier token viejo que mande el navegador para que no estorbe.
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/api/auth/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(7);

        // Un token corrupto, con firma inválida o vencido no debe tumbar la
        // petición con un 500: simplemente no autenticamos y seguimos; el
        // resto de la cadena de seguridad rechaza la ruta protegida.
        try {
            String username = jwtUtil.extraerUsername(token);

            if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                UserDetails userDetails = userDetailsService.loadUserByUsername(username);

                // La cuenta se revisa en cada petición (PS-07.7): si un administrador la bloqueó
                // o la desactivó después del login, su token deja de servir de inmediato y el
                // usuario recibe 401 en lugar de seguir trabajando hasta que el token venza.
                if (!userDetails.isAccountNonLocked() || !userDetails.isEnabled()) {
                    log.warn("Token rechazado en {} {}: la cuenta '{}' está bloqueada o inactiva",
                            request.getMethod(), request.getRequestURI(), username);
                } else if (jwtUtil.esTokenValido(token, userDetails)) {
                    UsernamePasswordAuthenticationToken authToken =
                            new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
                    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authToken);
                }
            }
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("Token JWT inválido en {} {}: {}", request.getMethod(), request.getRequestURI(), e.getMessage());
        } catch (UsernameNotFoundException e) {
            log.warn("Token JWT con usuario inexistente en {} {}: {}", request.getMethod(), request.getRequestURI(), e.getMessage());
        }

        filterChain.doFilter(request, response);
    }
}