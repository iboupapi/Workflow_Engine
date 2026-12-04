package sn.gouv.mfp.workflow.web.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Filtre de développement pour la simulation de rôle (Zone de test / Sandbox).
 * Intercepte l'en-tête `X-Simulated-Role` et ajoute les autorités correspondantes
 * dans le contexte de sécurité si une authentification JWT est active.
 * <p>
 * La simulation est limitée au mode dev et aux endpoints du moteur d'exécution. Les routes
 * d'administration et de génération de jetons gardent les autorités vérifiées du JWT.
 */
@Component
public class DevSimulatedRoleFilter extends OncePerRequestFilter {

    private final boolean devMode;

    public DevSimulatedRoleFilter(@Value("${app.dev-mode:false}") boolean devMode) {
        this.devMode = devMode;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String simulatedRole = request.getHeader("X-Simulated-Role");
        if (devMode && isExecutionEndpoint(request.getRequestURI())
                && simulatedRole != null && simulatedRole.matches("[A-Za-z][A-Za-z0-9_]*")) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth instanceof JwtAuthenticationToken jwtAuth) {
                List<GrantedAuthority> newAuthorities = new ArrayList<>();
                jwtAuth.getAuthorities().stream()
                        .filter(authority -> !authority.getAuthority().startsWith("ROLE_"))
                        .forEach(newAuthorities::add);
                String roleClean = simulatedRole.toUpperCase(Locale.ROOT);
                if (!"ADMIN".equals(roleClean)) {
                    newAuthorities.add(new SimpleGrantedAuthority("ROLE_" + roleClean));
                }

                JwtAuthenticationToken updatedAuth = new JwtAuthenticationToken(
                        jwtAuth.getToken(), newAuthorities, jwtAuth.getName());
                updatedAuth.setDetails(jwtAuth.getDetails());
                SecurityContextHolder.getContext().setAuthentication(updatedAuth);
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean isExecutionEndpoint(String requestUri) {
        return requestUri.startsWith("/api/instances/")
                || requestUri.equals("/api/instances")
                || requestUri.startsWith("/api/tasks/")
                || requestUri.equals("/api/tasks")
                || requestUri.equals("/api/request-types")
                || requestUri.startsWith("/api/request-types/");
    }
}
