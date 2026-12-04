package sn.gouv.mfp.workflow.service.effect;

import java.time.Instant;
import java.time.Year;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import sn.gouv.mfp.workflow.domain.definition.WorkflowDefinition;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.service.document.DocumentNumberGenerator;
import sn.gouv.mfp.workflow.service.document.DocumentProperties;

/**
 * Exécuteur de l'effet {@code ASSIGN_NUMBER} : génère un numéro officiel unique
 * (via {@link DocumentNumberGenerator} et le pattern du bloc {@code document}) et le stocke
 * dans les variables du dossier sous la clé {@code numeroOfficiel}.
 */
@Component
public class AssignNumberEffectExecutor implements WorkflowEffectExecutor {

    private static final ZoneId DAKAR = ZoneId.of("Africa/Dakar");
    private final DocumentNumberGenerator numberGenerator;
    private final DocumentProperties documentProperties;

    public AssignNumberEffectExecutor(
            DocumentNumberGenerator numberGenerator,
            DocumentProperties documentProperties) {
        this.numberGenerator = numberGenerator;
        this.documentProperties = documentProperties;
    }

    @Override
    public String effectType() {
        return "ASSIGN_NUMBER";
    }

    @Override
    public void execute(
            WorkflowInstance instance,
            WorkflowTransition transition,
            Map<String, Object> params,
            String actorId) {
        Instant now = Instant.now();
        Year year = Year.from(now.atZone(DAKAR));

        WorkflowDefinition definition = instance.getDefinition();
        Map<String, Object> docConfig = definition != null ? definition.getDocumentConfig() : null;

        String pattern = null;
        String scopeConfig = null;
        if (docConfig != null) {
            pattern = (String) docConfig.get("numberPattern");
            scopeConfig = (String) docConfig.get("numberScope");
        }

        String scopeParam = params != null ? (String) params.get("scope") : null;
        String scope = scopeParam != null && !scopeParam.isBlank()
                ? scopeParam
                : (instance.getScopeDirection() != null && !instance.getScopeDirection().isBlank()
                        ? instance.getScopeDirection()
                        : (scopeConfig != null && !scopeConfig.isBlank()
                                ? scopeConfig
                                : documentProperties.numberScope()));

        String bureau = instance.getScopeBureau() != null && !instance.getScopeBureau().isBlank()
                ? instance.getScopeBureau()
                : null;

        String effectivePattern = (pattern != null && !pattern.isBlank())
                ? pattern
                : DocumentNumberGenerator.DEFAULT_PATTERN;

        String number = numberGenerator.next(scope, bureau, year, effectivePattern);
        if (instance.getVariables() == null) {
            instance.setVariables(new HashMap<>());
        }
        instance.getVariables().put("numeroOfficiel", number);
    }
}
