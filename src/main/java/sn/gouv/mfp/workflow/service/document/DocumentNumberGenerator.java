package sn.gouv.mfp.workflow.service.document;

import jakarta.persistence.EntityManager;
import java.time.Year;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * NumÃ©rotation officielle des documents finaux (FRM-06) : {@code ACT-<annÃ©e>-<pÃ©rimÃ¨tre>-<n>}.
 * <p>
 * L'incrÃ©ment est atomique en base ({@code INSERT ... ON CONFLICT ... RETURNING}) : deux
 * clÃ´tures simultanÃ©es sur le mÃªme pÃ©rimÃ¨tre et la mÃªme annÃ©e reÃ§oivent deux numÃ©ros
 * distincts, y compris sur deux instances de l'application.
 */
@Component
public class DocumentNumberGenerator {

    private final EntityManager entityManager;

    public DocumentNumberGenerator(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** Format par défaut : ACT-<année>-<direction>-<séquence>. */
    public static final String DEFAULT_PATTERN = "ACT-{YYYY}-{DIRECTION}-{SEQ:4}";

    public String next(String scope, Year year) {
        return next(scope, null, year, DEFAULT_PATTERN);
    }

    /**
     * Numéro suivant pour un périmètre et une année, affiché selon le format demandé.
     * La séquence reste unique par (périmètre, année), quel que soit le format.
     */
    public String next(String scope, String bureau, Year year, String pattern) {
        String normalizedScope = normalize(scope);
        String normalizedBureau = normalizeOptional(bureau);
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
        String number = format(pattern, normalizedScope, normalizedBureau, year, last.longValue());
        if (number.length() > 64 || !number.matches("^[A-Z0-9]+([-/][A-Z0-9]+)*$")) {
            throw new IllegalArgumentException(
                    "Format de numéro invalide : " + number + " (attendu : segments majuscules, "
                            + "chiffres, '-' ou '/').");
        }
        return number;
    }

    private static String format(
            String pattern, String scope, String bureau, Year year, long sequence) {
        String format = pattern == null || pattern.isBlank() ? DEFAULT_PATTERN : pattern.trim();
        String withYear = format.replace("{YYYY}", String.valueOf(year.getValue()))
                .replace("{DIRECTION}", scope)
                .replace("{BUREAU}", bureau);
        Matcher matcher = Pattern.compile("\\{SEQ(?::(\\d{1,2}))?}").matcher(withYear);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            int width = matcher.group(1) == null ? 4 : Integer.parseInt(matcher.group(1));
            String value = String.format(Locale.ROOT, "%0" + Math.min(12, Math.max(1, width)) + "d",
                    sequence);
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(out);
        return out.toString().toUpperCase(Locale.ROOT);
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

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return "GENERAL";
        }
        String cleaned = value.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return cleaned.isEmpty()
                ? "GENERAL"
                : (cleaned.length() > 16 ? cleaned.substring(0, 16) : cleaned);
    }
}



