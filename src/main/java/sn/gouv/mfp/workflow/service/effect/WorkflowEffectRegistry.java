package sn.gouv.mfp.workflow.service.effect;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Registre générique des exécuteurs d'effets de transition.
 * Permet de retrouver l'exécuteur associé à un type d'effet de manière découplée.
 */
@Component
public class WorkflowEffectRegistry {

    private final Map<String, WorkflowEffectExecutor> executors;

    public WorkflowEffectRegistry(List<WorkflowEffectExecutor> executorList) {
        Map<String, WorkflowEffectExecutor> map = new HashMap<>();
        for (WorkflowEffectExecutor executor : executorList) {
            map.put(executor.effectType().toUpperCase(Locale.ROOT), executor);
        }
        this.executors = Map.copyOf(map);
    }

    public WorkflowEffectExecutor get(String type) {
        if (type == null) {
            return null;
        }
        return executors.get(type.trim().toUpperCase(Locale.ROOT));
    }

    public boolean isSupported(String type) {
        return type != null && executors.containsKey(type.trim().toUpperCase(Locale.ROOT));
    }
}
