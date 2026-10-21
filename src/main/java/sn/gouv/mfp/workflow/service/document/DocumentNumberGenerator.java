package sn.gouv.mfp.workflow.service.document;

import jakarta.persistence.EntityManager;
import java.time.Year;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Numérotation officielle des documents finaux (FRM-06) : {@code ACT-<année>-<périmètre>-<n>}.
 * <p>
 * L'incrément est atomique en base ({@code INSERT ... ON CONFLICT ... RETURNING}) : deux
 * clôtures simultanées sur le même périmètre et la même année reçoivent deux numéros
 * distincts, y compris sur deux instances de l'application.
 */
@Component
public class DocumentNumberGenerator {

    private final EntityManager entityManager;

    public DocumentNumberGenerator(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public String next(String scope, Year year) {
        String normalizedScope = normalize(scope);
        Number last = (Number) entityManager
                .createNativeQuery("""
                        INSERT INTO document_sequence (number_scope, seq_year, last_value)
                        VALUES (:scope, :year, 1)
                        ON CONFLICT (number_scope, seq_year)
                        DO UPDATE SET last_value = document_sequence.last_value + 1
                        RETURNING last_value
                        """)
                .setParameter("scope", normalizedScope)
                .setParameter("year", year.getValue())
                .getSingleResult();
        return "ACT-" + year.getValue() + "-" + normalizedScope + "-"
                + String.format(Locale.ROOT, "%04d", last.longValue());
    }

    /** Segment de numéro : majuscules, chiffres et tirets uniquement. */
    private static String normalize(String scope) {
        String cleaned = scope == null ? "" : scope.trim().toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9-]", "");
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("Périmètre de numérotation vide.");
        }
        return cleaned.length() > 16 ? cleaned.substring(0, 16) : cleaned;
    }
}
