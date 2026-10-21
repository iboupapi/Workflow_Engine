package sn.gouv.mfp.workflow.web.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/**
 * Garde-fou de démarrage (SEC-DEV-GUARD / SEC-03) : une configuration incohérente empêche
 * le démarrage. Les règles de production (pas de HMAC, au moins un émetteur) ne
 * s'appliquent que sous le profil {@code prod}.
 */
class SecurityGuardrailTest {

    private static final String HMAC = "jeton-test-local-32-octets-min!!";

    @Test
    void devConfiguration_withPrefixedAdmin_starts() {
        assertThatCode(() -> guardrail(
                Map.of("test", hmacIssuer("https://test.mfp.local")),
                List.of("test:admin-01"), List.of()))
                .doesNotThrowAnyException();
    }

    @Test
    void adminWithoutIssuerPrefix_preventsStartup() {
        assertThatThrownBy(() -> guardrail(
                Map.of("agents", hmacIssuer("https://agents.mfp.local")),
                List.of("admin-01"), List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("non préfixée");
    }

    @Test
    void adminWithUnknownIssuer_preventsStartup() {
        assertThatThrownBy(() -> guardrail(
                Map.of("agents", hmacIssuer("https://agents.mfp.local")),
                List.of("usagers:admin-01"), List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inconnu");
    }

    @Test
    void adminOnIssuerOutsideAllowList_preventsStartup() {
        assertThatThrownBy(() -> guardrail(
                Map.of(
                        "agents", hmacIssuer("https://agents.mfp.local"),
                        "usagers", hmacIssuer("https://usagers.mfp.local")),
                List.of("usagers:admin-01"), List.of("agents")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("n'est pas autorisé à porter des administrateurs");
    }

    @Test
    void issuerNameWithColonOrUppercase_preventsStartup() {
        assertThatThrownBy(() -> guardrail(
                Map.of("Agents", hmacIssuer("https://agents.mfp.local")),
                List.of(), List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nom invalide");

        assertThatThrownBy(() -> guardrail(
                Map.of("agents:local", hmacIssuer("https://agents.mfp.local")),
                List.of(), List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nom invalide");
    }

    @Test
    void issuerWithTwoKeySources_preventsStartup() {
        assertThatThrownBy(() -> guardrail(
                Map.of("agents", new JwtProperties.IssuerProperties(
                        "https://agents.mfp.local", "workflow-api", HMAC,
                        "https://agents.mfp.local/jwks", null, "roles", Map.of())),
                List.of(), List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EXACTEMENT UNE source de clés");
    }

    @Test
    void duplicateIssuerClaim_preventsStartup() {
        assertThatThrownBy(() -> guardrail(
                Map.of(
                        "agents", hmacIssuer("https://same.mfp.local"),
                        "usagers", hmacIssuer("https://same.mfp.local")),
                List.of(), List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("déjà déclarée");
    }

    @Test
    void production_refusesHmacIssuer() {
        MockEnvironment environment = production();
        assertThatThrownBy(() -> guardrail(environment,
                Map.of("agents", hmacIssuer("https://agents.mfp.local")),
                List.of("agents:admin-01"), List.of("agents")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("hmac-secret interdit");
    }

    @Test
    void production_refusesEmptyIssuerMap() {
        MockEnvironment environment = production();
        assertThatThrownBy(() -> guardrail(environment, Map.of(), List.of(), List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aucun émetteur JWT configuré");
    }

    @Test
    void production_acceptsPublicKeyOrJwksIssuer() {
        MockEnvironment environment = production();
        JwtProperties.IssuerProperties jwks = new JwtProperties.IssuerProperties(
                "https://agents.mfp.local", "workflow-api", null,
                "https://agents.mfp.local/.well-known/jwks.json", null, "roles", Map.of());

        assertThatCode(() -> guardrail(environment, Map.of("agents", jwks),
                List.of("agents:admin-01"), List.of("agents")))
                .doesNotThrowAnyException();
    }

    private static MockEnvironment production() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        return environment;
    }

    private static void guardrail(
            Map<String, JwtProperties.IssuerProperties> issuers,
            List<String> adminSubjects,
            List<String> allowedIssuers) {
        guardrail(new MockEnvironment(), issuers, adminSubjects, allowedIssuers);
    }

    private static void guardrail(
            MockEnvironment environment,
            Map<String, JwtProperties.IssuerProperties> issuers,
            List<String> adminSubjects,
            List<String> allowedIssuers) {
        new SecurityGuardrail(
                new JwtProperties(issuers),
                new AdminProperties(adminSubjects, allowedIssuers),
                environment)
                .verify();
    }

    private static JwtProperties.IssuerProperties hmacIssuer(String issuer) {
        return new JwtProperties.IssuerProperties(
                issuer, "workflow-api", HMAC, null, null, "roles", Map.of());
    }
}
