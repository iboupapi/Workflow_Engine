package sn.gouv.mfp.workflow.domain.definition;

import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Type;
import org.hibernate.type.SqlTypes;

/**
 * Chemin orienté entre deux étapes, déclenché par une action.
 * La règle de routage est une expression SpEL optionnelle évaluée contre les variables du dossier :
 * si null, la transition est inconditionnelle.
 */
@Entity
@Table(name = "workflow_transition")
@Getter
@Setter
@NoArgsConstructor
public class WorkflowTransition {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Étape d'origine du chemin. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_step_id", nullable = false)
    private WorkflowStep sourceStep;

    /** Code de l'étape de destination (ex. "DGFP"). */
    @Column(name = "target_step_key", nullable = false)
    private String targetStepKey;

    /** Déclencheur de la transition (ex. "VALIDER", "REJETER"). */
    @Column(nullable = false)
    private String action;

    /**
     * Expression SpEL optionnelle (ex. "#variables['circuit'] == 'COURT'").
     * Null = transition inconditionnelle.
     */
    @Column(name = "condition_expression", columnDefinition = "TEXT")
    private String conditionExpression;

    /**
     * Marqueur de transition de traitement (setsHandler: true) : son franchissement enregistre l'acteur
     * dans handler_actor_id et l'étape d'origine dans handler_step_key sur l'instance.
     */
    @Column(name = "sets_handler", nullable = false)
    private boolean setsHandler = false;

    /**
     * Présentation et comportement du bouton d'action (libellé, tonalité, confirmation,
     * motif obligatoire ou liste de choix, modale d'imputation), issu du YAML et
     * persisté en JSONB. Null = valeurs par défaut dérivées du code d'action.
     */
    @Type(JsonType.class)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "ui_config", columnDefinition = "jsonb")
    private Map<String, Object> uiConfig;

    /**
     * Liste ordonnée des effets déclarés sur la transition, persistée en JSONB.
     */
    @Type(JsonType.class)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "effects", columnDefinition = "jsonb")
    private List<Map<String, Object>> effects;
}
