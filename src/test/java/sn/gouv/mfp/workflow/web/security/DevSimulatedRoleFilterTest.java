package sn.gouv.mfp.workflow.web.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class DevSimulatedRoleFilterTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void executionEndpoint_replacesEngineRolesWithoutAdmin() throws Exception {
        authenticate("ROLE_CITOYEN", "ROLE_ADMIN", "SCOPE_read");
        MockHttpServletRequest request = request("/api/instances");
        request.addHeader("X-Simulated-Role", "AGENT_TRAITEMENT");

        new DevSimulatedRoleFilter(true).doFilter(
                request, new MockHttpServletResponse(), (req, res) -> {});

        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactlyInAnyOrder("SCOPE_read", "ROLE_AGENT_TRAITEMENT");
    }

    @Test
    void adminEndpoint_doesNotApplySimulatedRoleOrGrantAdmin() throws Exception {
        authenticate("ROLE_CITOYEN", "SCOPE_read");
        MockHttpServletRequest request = request("/api/admin/workflows");
        request.addHeader("X-Simulated-Role", "ADMIN");

        new DevSimulatedRoleFilter(true).doFilter(
                request, new MockHttpServletResponse(), (req, res) -> {});

        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactlyInAnyOrder("ROLE_CITOYEN", "SCOPE_read");
    }

    @Test
    void devEndpoint_doesNotApplySimulatedRole() throws Exception {
        authenticate("ROLE_CITOYEN", "SCOPE_read");
        MockHttpServletRequest request = request("/api/dev/tokens/CITOYEN");
        request.addHeader("X-Simulated-Role", "ADMIN");

        new DevSimulatedRoleFilter(true).doFilter(
                request, new MockHttpServletResponse(), (req, res) -> {});

        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactlyInAnyOrder("ROLE_CITOYEN", "SCOPE_read");
    }

    @Test
    void simulationIsDisabledOutsideDevMode() throws Exception {
        authenticate("ROLE_CITOYEN", "SCOPE_read");
        MockHttpServletRequest request = request("/api/instances");
        request.addHeader("X-Simulated-Role", "ADMIN");

        new DevSimulatedRoleFilter(false).doFilter(
                request, new MockHttpServletResponse(), (req, res) -> {});

        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactlyInAnyOrder("ROLE_CITOYEN", "SCOPE_read");
    }

    @Test
    void adminCannotBeSimulatedOnExecutionEndpoint() throws Exception {
        authenticate("ROLE_CITOYEN", "SCOPE_read");
        MockHttpServletRequest request = request("/api/instances");
        request.addHeader("X-Simulated-Role", "ADMIN");

        new DevSimulatedRoleFilter(true).doFilter(
                request, new MockHttpServletResponse(), (req, res) -> {});

        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactly("SCOPE_read");
    }

    private static void authenticate(String... authorities) {
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject("test-user")
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                jwt,
                List.of(authorities).stream()
                        .map(SimpleGrantedAuthority::new)
                        .toList(),
                "test:test-user"));
    }

    private static MockHttpServletRequest request(String uri) {
        return new MockHttpServletRequest("GET", uri);
    }
}
