package sn.gouv.mfp.workflow.web.security;

import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Émetteurs JWT configurés (cahier de recette, section 2).
 * <p>
 * Chaque émetteur déclare EXACTEMENT UNE source de clés : {@code hmac-secret} partagé
 * (émetteur de test local uniquement, interdit en production) OU {@code jwks-uri} distante
 * (annuaire, portail) OU {@code public-key-pem} (clé publique RSA au format X.509/PEM,
 * signature RS256). Sans émetteur configuré, aucun jeton n'est accepté (refus par défaut).
 * Émetteurs réels, rôles et arbitrage moteur/applications : à confirmer avec le
 * ministère avant le pilote (§14 du cahier de recette).
 * <p>
 * La clé de la carte est le <strong>nom d'émetteur</strong> : c'est lui qui préfixe les
 * identités ({@code nomEmetteur:sub}, SEC-03). Il est validé au démarrage par
 * {@link SecurityGuardrail}.
 */
@ConfigurationProperties(prefix = "auth.jwt")
public record JwtProperties(Map<String, IssuerProperties> issuers) {

    /**
     * @param issuer       valeur exacte de la revendication {@code iss}
     * @param audience     valeur exigée dans {@code aud}
     * @param hmacSecret   clé partagée (émetteur de test local uniquement)
     * @param jwksUri      jeu de clés distant (annuaire, portail)
     * @param publicKeyPem clé publique RSA au format PEM (RS256) ; en-têtes
     *                     {@code -----BEGIN PUBLIC KEY-----} facultatifs, les espaces et
     *                     retours à la ligne sont ignorés
     * @param rolesClaim   nom de la revendication contenant les rôles (défaut :
     *                     {@code roles}). Doit pointer vers un <strong>tableau de chaînes
     *                     au niveau racine</strong> du jeton. Les chemins imbriqués (ex.
     *                     {@code realm_access.roles}) ne sont pas résolus : l'émetteur SSO
     *                     doit exposer la liste à la racine (ou via un mapper Keycloak).
     * @param roleMapping  correspondance <strong>rôle moteur → rôles du jeton</strong> :
     *                     un rôle moteur (celui employé dans {@code owners} des étapes)
     *                     est accordé dès que le jeton porte l'un des rôles listés.
     *                     <strong>Vide = aucun rôle accordé</strong> (jamais l'identité du
     *                     jeton). Les rôles du jeton non reconnus ne donnent aucun droit,
     *                     et le rôle réservé {@code ADMIN} n'est jamais dérivé du jeton.
     */
    public record IssuerProperties(
            String issuer,
            String audience,
            String hmacSecret,
            String jwksUri,
            String publicKeyPem,
            String rolesClaim,
            Map<String, List<String>> roleMapping) {
    }
}
