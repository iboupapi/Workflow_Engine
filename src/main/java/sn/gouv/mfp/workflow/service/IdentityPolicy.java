package sn.gouv.mfp.workflow.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Component;
import sn.gouv.mfp.workflow.web.security.IdentityProperties;

/**
 * Rapprochement des identités (SEC-03) : une identité certifiée est un couple
 * émetteur + sujet ({@code nomEmetteur:sub}), jamais un identifiant nu.
 * <p>
 * Deux émetteurs peuvent porter le même {@code sub} : comparer le seul identifiant
 * permettrait à un émetteur de se faire passer pour l'utilisateur d'un autre. Ce composant
 * est donc le <strong>seul</strong> point de comparaison d'identité :
 * <ul>
 *   <li>une valeur stockée préfixée n'est rapprochée que de l'identité complète identique ;</li>
 *   <li>une valeur stockée sans émetteur (dossier antérieur à SEC-03) n'est rapprochée que
 *   si la fenêtre de transition est ouverte ({@link #legacyWindowOpen()}) et que le
 *   {@code sub} de l'identité certifiée est identique — sauf si le demandeur lui-même
 *   n'a pas d'émetteur (chemin interne, tests), où l'égalité exacte s'applique ;</li>
 *   <li>toute écriture utilise l'identité complète ({@code viewer.userId()} tel quel) — il
 *   n'existe aucune conversion vers le format nu.</li>
 * </ul>
 */
@Component
public class IdentityPolicy {

    private final LocalDate legacyFormatUntil;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public IdentityPolicy(IdentityProperties properties) {
        this(properties, Clock.systemUTC());
    }

    IdentityPolicy(IdentityProperties properties, Clock clock) {
        this.legacyFormatUntil = properties != null ? properties.legacyFormatUntil() : null;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    /** Vrai si le format nu (sans émetteur) est encore rapproché, à la date du jour. */
    public boolean legacyWindowOpen() {
        return legacyFormatUntil != null
                && !LocalDate.now(clock).isAfter(legacyFormatUntil);
    }

    /** Date de retrait du format nu (null = format nu jamais accepté). */
    public LocalDate legacyFormatUntil() {
        return legacyFormatUntil;
    }

    /**
     * Vrai si l'identité certifiée {@code viewerIdentity} correspond à la valeur stockée
     * {@code storedIdentity}. Nulle ou vide des deux côtés : jamais de correspondance.
     */
    public boolean matches(String viewerIdentity, String storedIdentity) {
        if (viewerIdentity == null || viewerIdentity.isBlank()
                || storedIdentity == null || storedIdentity.isBlank()) {
            return false;
        }
        if (storedIdentity.indexOf(':') >= 0) {
            return storedIdentity.equals(viewerIdentity);
        }
        if (viewerIdentity.indexOf(':') < 0) {
            // Aucun émetteur d'un côté ni de l'autre (chemin interne/test) : égalité exacte.
            // En production, l'acteur vient toujours d'un jeton et est donc préfixé.
            return storedIdentity.equals(viewerIdentity);
        }
        return legacyWindowOpen() && storedIdentity.equals(subjectOf(viewerIdentity));
    }

    /**
     * Valeurs stockées à interroger en base pour retrouver les dossiers de cette identité :
     * l'identité complète, et — pendant la seule fenêtre de transition — son {@code sub} nu.
     */
    public List<String> storedCandidates(String viewerIdentity) {
        if (viewerIdentity == null || viewerIdentity.isBlank()) {
            return List.of();
        }
        if (viewerIdentity.indexOf(':') < 0 || !legacyWindowOpen()) {
            return List.of(viewerIdentity);
        }
        return List.of(viewerIdentity, subjectOf(viewerIdentity));
    }

    /** Sujet d'une identité {@code nomEmetteur:sub} ; l'identité elle-même si non préfixée. */
    public static String subjectOf(String identity) {
        if (identity == null) {
            return null;
        }
        int separator = identity.indexOf(':');
        return separator < 0 ? identity : identity.substring(separator + 1);
    }
}
