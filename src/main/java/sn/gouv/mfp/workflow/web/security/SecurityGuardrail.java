package sn.gouv.mfp.workflow.web.security;

import jakarta.annotation.PostConstruct;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Garde-fou de configuration de sécurité, vérifié <strong>au démarrage</strong> : une
 * configuration incohérente empêche l'application de démarrer plutôt que d'accepter des
 * jetons avec des droits qu'on ne souhaitait pas.
 * <p>
 * Vérifications, quel que soit le profil :
 * <ul>
 *   <li>nom d'émetteur (= préfixe d'identité, SEC-03) en minuscules, chiffres et tirets ;
 *   il ne peut donc pas contenir le séparateur {@code :} ;</li>
 *   <li>chaque émetteur déclare EXACTEMENT UNE source de clés : {@code hmac-secret} (test
 *   local uniquement), {@code jwks-uri} ou {@code public-key-pem} ;</li>
 *   <li>une même valeur {@code iss} n'est pas déclarée deux fois ;</li>
 *   <li>chaque administrateur nommé est une identité préfixée {@code nomEmetteur:identifiant},
 *   dont l'émetteur est configuré et, si {@code auth.admin.allowed-issuers} est renseigné,
 *   autorisé à porter des administrateurs.</li>
 * </ul>
 * Vérifications supplémentaires sous le profil {@code prod} :
 * <ul>
 *   <li>au moins un émetteur configuré (sinon aucun jeton ne serait accepté — et un
 *   déploiement « ouvert par erreur » n'existe pas) ;</li>
 *   <li>aucun émetteur en {@code hmac-secret} : seule une clé publique ({@code public-key-pem})
 *   ou un jeu de clés distant ({@code jwks-uri}) est admis.</li>
 * </ul>
 */
@Component
public class SecurityGuardrail {

    private static final Logger log = LoggerFactory.getLogger(SecurityGuardrail.class);

    /** Nom d'émetteur : préfixe d'identité, minuscules/chiffres/tirets, sans {@code :}. */
    static final Pattern ISSUER_NAME = Pattern.compile("[a-z0-9][a-z0-9-]*");

    static final String PROD_PROFILE = "prod";

    private final JwtProperties jwt;
    private final AdminProperties admins;
    private final Environment environment;

    public SecurityGuardrail(
            JwtProperties jwt, AdminProperties admins, Environment environment) {
        this.jwt = jwt;
        this.admins = admins;
        this.environment = environment;
    }

    @PostConstruct
    void verify() {
        Map<String, JwtProperties.IssuerProperties> issuers = issuers();
        boolean production = List.of(environment.getActiveProfiles()).contains(PROD_PROFILE);

        if (production && issuers.isEmpty()) {
            throw new IllegalStateException("Profil 'prod' : aucun émetteur JWT configuré "
                    + "(auth.jwt.issuers vide) — aucun jeton ne serait accepté.");
        }
        if (!production && environment.getActiveProfiles().length == 0) {
            log.warn("Aucun profil Spring explicite : le garde-fou de production (clés "
                    + "publiques uniquement) n'est pas appliqué.");
        }

        Set<String> declaredIssuers = new HashSet<>();
        issuers.forEach((name, issuer) -> verifyIssuer(name, issuer, production, declaredIssuers));
        verifyAdministrators(issuers, production);
    }

    private void verifyIssuer(
            String name,
            JwtProperties.IssuerProperties issuer,
            boolean production,
            Set<String> declaredIssuers) {
        if (name == null || !ISSUER_NAME.matcher(name).matches()) {
            throw new IllegalStateException("Émetteur JWT '" + name + "' : nom invalide — "
                    + "attendu minuscules, chiffres et tirets (le préfixe d'identité ne peut "
                    + "pas contenir ':').");
        }
        if (issuer == null) {
            throw new IllegalStateException("Émetteur JWT '" + name + "' : configuration absente.");
        }
        if (issuer.issuer() == null || issuer.issuer().isBlank()
                || issuer.audience() == null || issuer.audience().isBlank()) {
            throw new IllegalStateException("Émetteur JWT '" + name
                    + "' : issuer et audience sont obligatoires.");
        }
        if (!declaredIssuers.add(issuer.issuer())) {
            throw new IllegalStateException("Émetteur JWT '" + name + "' : la valeur iss '"
                    + issuer.issuer() + "' est déjà déclarée par un autre émetteur.");
        }
        int sources = keySources(issuer);
        if (sources != 1) {
            throw new IllegalStateException("Émetteur JWT '" + name + "' : déclarer EXACTEMENT "
                    + "UNE source de clés (hmac-secret pour le test local, jwks-uri ou "
                    + "public-key-pem sinon).");
        }
        if (production && isHmac(issuer)) {
            throw new IllegalStateException("Profil 'prod' : hmac-secret interdit pour l'émetteur '"
                    + name + "' — une clé publique (public-key-pem) ou un JWKS (jwks-uri) "
                    + "est requis.");
        }
    }

    private void verifyAdministrators(
            Map<String, JwtProperties.IssuerProperties> issuers, boolean production) {
        List<String> allowed = admins.allowedIssuersOrEmpty();
        for (String subject : admins.subjectsOrEmpty()) {
            if (subject == null) {
                continue;
            }
            String identity = subject.trim();
            int separator = identity.indexOf(':');
            if (separator <= 0 || separator == identity.length() - 1) {
                throw new IllegalStateException("Administrateur '" + identity + "' : identité "
                        + "non préfixée par l'émetteur (attendu 'nomEmetteur:identifiant').");
            }
            String issuerName = identity.substring(0, separator);
            if (!issuers.containsKey(issuerName)) {
                throw new IllegalStateException("Administrateur '" + identity + "' : émetteur '"
                        + issuerName + "' inconnu de auth.jwt.issuers.");
            }
            if (!allowed.isEmpty() && !allowed.contains(issuerName)) {
                throw new IllegalStateException("Administrateur '" + identity + "' : l'émetteur '"
                        + issuerName + "' n'est pas autorisé à porter des administrateurs "
                        + "(auth.admin.allowed-issuers).");
            }
        }
    }

    private static int keySources(JwtProperties.IssuerProperties issuer) {
        int sources = 0;
        sources += present(issuer.hmacSecret()) ? 1 : 0;
        sources += present(issuer.jwksUri()) ? 1 : 0;
        sources += present(issuer.publicKeyPem()) ? 1 : 0;
        return sources;
    }

    private static boolean isHmac(JwtProperties.IssuerProperties issuer) {
        return issuer != null && present(issuer.hmacSecret());
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private Map<String, JwtProperties.IssuerProperties> issuers() {
        return jwt != null && jwt.issuers() != null ? jwt.issuers() : Map.of();
    }
}
