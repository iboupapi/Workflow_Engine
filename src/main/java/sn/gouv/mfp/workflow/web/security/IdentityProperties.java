package sn.gouv.mfp.workflow.web.security;

import java.time.LocalDate;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fenêtre de transition du format d'identité (SEC-03).
 * <p>
 * Les identités écrites par le moteur sont toujours des identités <strong>complètes</strong>
 * {@code nomEmetteur:sub} : c'est la seule forme acceptée pour le contrôle d'administrateur
 * et pour toute nouvelle écriture. Les dossiers créés <em>avant</em> le préfixe portent en
 * revanche un identifiant nu (sans émetteur) dans leur initiateur, leur personne désignée
 * et l'historique.
 * <p>
 * Pendant la migration, {@code legacy-format-until} fixe la <strong>date de retrait</strong>
 * (incluse) jusqu'à laquelle un identifiant nu est encore rapproché de l'identité complète
 * dont le {@code sub} est identique, en lecture comme pour le plafond de dossiers actifs.
 * Passé cette date — ou si aucune date n'est fixée — un identifiant nu ne correspond plus à
 * personne (refus par défaut) : les dossiers restent lisibles par rôle et par
 * administrateur, et l'historique n'est jamais modifié.
 * <p>
 * L'historique des dossiers antérieurs n'est <strong>jamais</strong> réécrit : il conserve
 * l'identifiant d'origine, qui reste lisible tel quel.
 */
@ConfigurationProperties(prefix = "workflow.identity")
public record IdentityProperties(LocalDate legacyFormatUntil) {
}
