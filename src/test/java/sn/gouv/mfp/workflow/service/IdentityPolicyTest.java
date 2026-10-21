package sn.gouv.mfp.workflow.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import sn.gouv.mfp.workflow.web.security.IdentityProperties;

/**
 * SEC-03 (transition) : une identité certifiée se compare toujours avec l'émetteur ;
 * l'identifiant nu d'un dossier antérieur n'est rapproché que pendant la fenêtre de
 * transition, et jamais l'historique n'est réécrit (voir {@link IdentityPolicy}).
 */
class IdentityPolicyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 20);

    private static Clock today() {
        return Clock.fixed(Instant.parse("2026-10-20T10:00:00Z"), ZoneOffset.UTC);
    }

    private static IdentityPolicy policy(LocalDate until) {
        return new IdentityPolicy(new IdentityProperties(until), today());
    }

    @Test
    void prefixedStoredIdentity_onlyMatchesSameIssuerAndSubject() {
        IdentityPolicy policy = policy(null);

        assertThat(policy.matches("agents:dupont", "agents:dupont")).isTrue();
        assertThat(policy.matches("agents:dupont", "usagers:dupont")).isFalse();
        assertThat(policy.matches("agents:dupont", "agents:martin")).isFalse();
    }

    @Test
    void legacyStoredIdentity_matchesBySubjectOnlyWhileWindowIsOpen() {
        assertThat(policy(TODAY).legacyWindowOpen()).isTrue();
        assertThat(policy(TODAY).matches("agents:dupont", "dupont")).isTrue();
        assertThat(policy(TODAY).matches("usagers:dupont", "dupont")).isTrue();

        // Fenêtre fermée (date de retrait dépassée) : l'identifiant nu ne correspond plus.
        IdentityPolicy closed = policy(TODAY.minusDays(1));
        assertThat(closed.legacyWindowOpen()).isFalse();
        assertThat(closed.matches("agents:dupont", "dupont")).isFalse();
        // Le dossier reste lisible par rôle/administration, l'historique n'est pas réécrit.
    }

    @Test
    void noWindowConfigured_meansLegacyIsNeverMatched() {
        IdentityPolicy policy = policy(null);

        assertThat(policy.legacyWindowOpen()).isFalse();
        assertThat(policy.matches("agents:dupont", "dupont")).isFalse();
        assertThat(policy.storedCandidates("agents:dupont"))
                .containsExactly("agents:dupont");
    }

    @Test
    void unprefixedViewer_matchesExactly_withoutOpeningTheLegacyWindow() {
        IdentityPolicy policy = policy(null);

        // Chemin interne/test : aucune identité certifiée, donc aucun émetteur à confondre.
        assertThat(policy.matches("dupont", "dupont")).isTrue();
        assertThat(policy.matches("dupont", "martin")).isFalse();
    }

    @Test
    void storedCandidates_addBareSubjectOnlyWhileWindowIsOpen() {
        assertThat(policy(TODAY).storedCandidates("agents:dupont"))
                .containsExactly("agents:dupont", "dupont");
        assertThat(policy(null).storedCandidates("agents:dupont"))
                .containsExactly("agents:dupont");
        assertThat(policy(TODAY).storedCandidates(null)).isEmpty();
    }

    @Test
    void blankOrNullIdentities_neverMatch() {
        IdentityPolicy policy = policy(TODAY);

        assertThat(policy.matches(null, "accounts:dupont")).isFalse();
        assertThat(policy.matches("", "accounts:dupont")).isFalse();
        assertThat(policy.matches("agents:dupont", null)).isFalse();
        assertThat(policy.matches("agents:dupont", " ")).isFalse();
    }

    @Test
    void subjectOf_stripsTheIssuerPrefixOnly() {
        assertThat(IdentityPolicy.subjectOf("agents:dupont")).isEqualTo("dupont");
        assertThat(IdentityPolicy.subjectOf("dupont")).isEqualTo("dupont");
        assertThat(IdentityPolicy.subjectOf("agents:a:b")).isEqualTo("a:b");
        assertThat(IdentityPolicy.subjectOf(null)).isNull();
    }
}
