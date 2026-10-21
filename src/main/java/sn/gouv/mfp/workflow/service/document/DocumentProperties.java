package sn.gouv.mfp.workflow.service.document;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Paramètres du document final (FRM-06).
 * <p>
 * {@code numberScope} forme le segment périmètre du numéro ({@code ACT-2026-DGFP-0042}) :
 * il est remplacé, dossier par dossier, par la direction de portée du dossier lorsqu'elle
 * est connue. {@code ministry} et {@code country} composent l'en-tête du PDF.
 */
@ConfigurationProperties(prefix = "workflow.documents")
public record DocumentProperties(String numberScope, String ministry, String country) {

    /** Périmètre par défaut : la direction qui émet les actes (à confirmer par le métier). */
    public static final String DEFAULT_SCOPE = "DGFP";

    public DocumentProperties {
        if (numberScope == null || numberScope.isBlank()) {
            numberScope = DEFAULT_SCOPE;
        }
        if (ministry == null || ministry.isBlank()) {
            ministry = "Ministère de la Fonction Publique";
        }
        if (country == null || country.isBlank()) {
            country = "République du Sénégal";
        }
    }
}
