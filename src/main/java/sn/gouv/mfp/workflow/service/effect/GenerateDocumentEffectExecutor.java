package sn.gouv.mfp.workflow.service.effect;

import java.util.Map;
import org.springframework.stereotype.Component;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.service.document.FinalDocumentService;

/**
 * Exécuteur de l'effet {@code GENERATE_DOCUMENT} : déclenche la production du document
 * final (PDF) via {@link FinalDocumentService}.
 */
@Component
public class GenerateDocumentEffectExecutor implements WorkflowEffectExecutor {

    private final FinalDocumentService finalDocumentService;

    public GenerateDocumentEffectExecutor(FinalDocumentService finalDocumentService) {
        this.finalDocumentService = finalDocumentService;
    }

    @Override
    public String effectType() {
        return "GENERATE_DOCUMENT";
    }

    @Override
    public void execute(
            WorkflowInstance instance,
            WorkflowTransition transition,
            Map<String, Object> params,
            String actorId) {
        finalDocumentService.generate(instance.getId());
    }
}
