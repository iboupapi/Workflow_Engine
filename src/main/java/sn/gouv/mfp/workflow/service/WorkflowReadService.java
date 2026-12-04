package sn.gouv.mfp.workflow.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import sn.gouv.mfp.workflow.domain.definition.WorkflowStep;
import sn.gouv.mfp.workflow.domain.definition.WorkflowTransition;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowHistory;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;
import sn.gouv.mfp.workflow.domain.request.RequestSubmission;
import sn.gouv.mfp.workflow.exception.WorkflowForbiddenException;
import sn.gouv.mfp.workflow.exception.WorkflowInstanceNotFoundException;
import sn.gouv.mfp.workflow.repository.RequestSubmissionRepository;
import sn.gouv.mfp.workflow.repository.WorkflowHistoryRepository;
import sn.gouv.mfp.workflow.repository.WorkflowInstanceRepository;
import sn.gouv.mfp.workflow.repository.WorkflowStepRepository;
import sn.gouv.mfp.workflow.repository.WorkflowTransitionRepository;

/**
 * Lecture des dossiers (cahier de recette, section 3) : un seul prédicat de visibilité,
 * appliqué partout — un paramètre trafiqué n'élargit jamais le périmètre (recette 3.4).
 * <p>
 * Règle v1 (mappings métier du §14 en attente) : un dossier est visible s'il est à vous
 * (initiateur ou assigné), si vous êtes admin, ou s'il est ACTIF sur une étape dont un
 * de vos rôles est responsable ET non imputé à quelqu'un d'autre (boîte collective).
 * Invisible = 404 (aucune fuite d'existence).
 * <p>
 * Volume : filtrage en mémoire avec garde-fou (recette 11.5 : requêtes paginées côté
 * base + index à mesurer avec le volume cible).
 */
@Service
@Transactional(readOnly = true)
public class WorkflowReadService {

    /** Taille de page maximale imposée (recette 3.7 : size=100000 est rabattu). */
    public static final int MAX_PAGE_SIZE = 100;

    /** Garde-fou du balayage v1 (recette 11.5 : passer au SQL paginé avec le volume). */
    static final int MAX_SCAN = 2000;

    /** Tri stable : création décroissante, identifiant croissant en départage. */
    private static final Comparator<WorkflowInstance> BY_NEWEST = Comparator
            .comparing(WorkflowInstance::getCreatedAt)
            .reversed()
            .thenComparing(WorkflowInstance::getId);

    private final WorkflowInstanceRepository instances;
    private final WorkflowHistoryRepository histories;
    private final WorkflowStepRepository steps;
    private final WorkflowTransitionRepository transitions;
    private final IdentityPolicy identityPolicy;
    private final ConditionEvaluatorService conditionEvaluator;
    private final StepScopeResolver scopeResolver;
    private final RequestSubmissionRepository requestSubmissions;

    public WorkflowReadService(
            WorkflowInstanceRepository instances,
            WorkflowHistoryRepository histories,
            WorkflowStepRepository steps,
            WorkflowTransitionRepository transitions,
            IdentityPolicy identityPolicy,
            ConditionEvaluatorService conditionEvaluator,
            StepScopeResolver scopeResolver,
            RequestSubmissionRepository requestSubmissions) {
        this.instances = instances;
        this.histories = histories;
        this.steps = steps;
        this.transitions = transitions;
        this.identityPolicy = identityPolicy;
        this.conditionEvaluator = conditionEvaluator;
        this.scopeResolver = scopeResolver;
        this.requestSubmissions = requestSubmissions;
    }

    /** Règles d'une étape chargées une seule fois par définition (rôles + périmètre). */
    private record StepRules(List<String> owners, Map<String, Object> scopeConfig) {
    }

    /** Règles de toutes les étapes d'une définition, indexées par clé. */
    private record DefinitionRules(Map<String, StepRules> byStep) {
    }

    /** Demandeur : identité (sujet du jeton), rôles (sans préfixe), administration, audit et périmètre. */
    public record Viewer(
            String userId,
            Set<String> roles,
            boolean admin,
            boolean auditor,
            String direction,
            String bureau) {

        public Viewer(String userId, Set<String> roles, boolean admin) {
            this(userId, roles, admin, roles != null && roles.contains("AUDITEUR"), null, null);
        }

        public static Viewer from(Authentication authentication) {
            if (authentication instanceof JwtAuthenticationToken jwt) {
                Set<String> roles = jwt.getAuthorities().stream()
                        .map(a -> a.getAuthority().startsWith("ROLE_")
                                ? a.getAuthority().substring("ROLE_".length())
                                : a.getAuthority())
                        .collect(Collectors.toSet());
                boolean admin = roles.contains("ADMIN");
                boolean auditor = roles.contains("AUDITEUR");
                String direction = jwt.getToken().getClaimAsString("direction");
                String bureau = jwt.getToken().getClaimAsString("bureau");
                return new Viewer(jwt.getName(), roles, admin, auditor, direction, bureau);
            }
            return new Viewer(null, Set.of(), false, false, null, null);
        }
    }

    /** Vues de recherche : mes dossiers, ma boîte collective, tout (admin). */
    public enum InstanceView {
        MINE,
        INBOX,
        ALL
    }

    /** Critères de recherche (tous facultatifs, combinés par ET). */
    public record SearchCriteria(
            InstanceView view,
            String definitionKey,
            InstanceStatus status,
            String currentStepKey,
            String initiatorId) {
    }

    /** Ligne d'historique exposée (jamais d'entité JPA sérialisée directement). */
    public record HistoryResponse(
            UUID id,
            String action,
            String fromStep,
            String toStep,
            String actorId,
            String toActorId,
            java.time.Instant timestamp,
            String comment,
            String treatmentType,
            String observation,
            String rejectionReasonCode) {

        static HistoryResponse from(WorkflowHistory history) {
            return new HistoryResponse(
                    history.getId(),
                    history.getAction(),
                    history.getFromStep(),
                    history.getToStep(),
                    history.getActorId(),
                    history.getToActorId(),
                    history.getTimestamp(),
                    history.getComment(),
                    history.getTreatmentType(),
                    history.getObservation(),
                    history.getRejectionReasonCode());
        }
    }

    /** Action possible à l'étape courante (structurelle : droits fins au chantier D). */
    public record ActionOption(String action, List<String> targets, List<String> requiredData, Ui ui) {
    }

    /**
     * Présentation et comportement du bouton (studio no-code), avec valeurs par défaut
     * lorsqu'aucune configuration n'est déclarée : la console n'a aucune règle métier.
     */
    public record Ui(
            String label,
            String tone,
            String confirm,
            boolean commentRequired,
            List<String> commentChoices,
            boolean imputation) {
    }

    /** Dossier lisible par le demandeur, sinon 404. */
    public WorkflowInstance visibleOrThrow(UUID id, Viewer viewer) {
        WorkflowInstance instance = resolveInstance(id);
        if (!canRead(instance, viewer)) {
            throw new WorkflowInstanceNotFoundException(
                    "Aucun dossier pour l'id '" + id + "'");
        }
        return instance;
    }

    private WorkflowInstance resolveInstance(UUID id) {
        WorkflowInstance instance = instances.findById(id).orElse(null);
        if (instance != null) {
            return instance;
        }
        return requestSubmissions.findById(id)
                .map(RequestSubmission::getInstance)
                .orElseThrow(() -> new WorkflowInstanceNotFoundException(
                        "Aucun dossier pour l'id '" + id + "'"));
    }

    /** Historique chronologique d'un dossier lisible. */
    public List<HistoryResponse> history(UUID id, Viewer viewer) {
        WorkflowInstance instance = visibleOrThrow(id, viewer);
        return histories.findByInstanceIdOrderByTimestampAsc(instance.getId()).stream()
                .map(HistoryResponse::from)
                .toList();
    }

    /** Actions possibles à l'étape courante ; vide si le dossier est terminé (recette 3.10).
     * <p>
     * Même contrôle que l'exécution : une étape sans rôle responsable, ou dont aucun de vos
     * rôles n'est responsable, ne propose aucune action ; une transition dont la condition
     * SpEL est fausse sur les variables du dossier n'est pas proposée non plus.
     */
    public List<ActionOption> possibleActions(UUID id, Viewer viewer) {
        WorkflowInstance instance = visibleOrThrow(id, viewer);
        if (instance.getStatus() != InstanceStatus.ACTIVE) {
            return List.of();
        }
        WorkflowStep currentStep = steps
                .findByDefinitionIdAndStepKey(
                        instance.getDefinition().getId(), instance.getCurrentStepKey())
                .orElseThrow(() -> new WorkflowInstanceNotFoundException(
                        "Aucun dossier pour l'id '" + id + "'"));
        if (!StepRoleAuthority.isAllowed(currentStep, viewer.roles())) {
            return List.of();
        }
        if (!scopeResolver.resolve(currentStep, instance)
                .permits(viewer.direction(), viewer.bureau())) {
            return List.of();
        }
        Map<String, Object> variables = instance.getVariables();
        Map<String, List<String>> targetsByAction = transitions
                .findBySourceStepId(currentStep.getId()).stream()
                .filter(transition -> conditionEvaluator.evaluate(
                        transition.getConditionExpression(), variables))
                .collect(Collectors.groupingBy(
                        t -> t.getAction(),
                        Collectors.mapping(t -> t.getTargetStepKey(), Collectors.toList())));
        // La présentation d'un bouton est celle de ses transitions : l'import garantit
        // qu'elles partagent la même configuration 'ui'.
        Map<String, Map<String, Object>> uiByAction = transitions
                .findBySourceStepId(currentStep.getId()).stream()
                .filter(transition -> conditionEvaluator.evaluate(
                        transition.getConditionExpression(), variables))
                .filter(transition -> transition.getUiConfig() != null)
                .collect(Collectors.toMap(
                        WorkflowTransition::getAction,
                        WorkflowTransition::getUiConfig,
                        (first, second) -> first));
        List<String> requiredData = currentStep.getRequiredData() != null
                ? currentStep.getRequiredData()
                : List.of();
        return targetsByAction.entrySet().stream()
                .map(entry -> new ActionOption(
                        entry.getKey(),
                        entry.getValue().stream().distinct().sorted().toList(),
                        requiredData,
                        ui(entry.getKey(), uiByAction.get(entry.getKey()))))
                .sorted(Comparator.comparing(ActionOption::action))
                .toList();
    }

    /**
     * Présentation du bouton : configuration déclarée, complétée par les valeurs par défaut
     * (libellé lisible et tonalité déduite de la famille d'action).
     */
    private static Ui ui(String action, Map<String, Object> config) {
        String configuredLabel = config != null && config.get("label") != null
                ? String.valueOf(config.get("label"))
                : null;
        String configuredTone = config != null && config.get("tone") != null
                ? String.valueOf(config.get("tone"))
                : null;
        String confirm = config != null && config.get("confirm") != null
                ? String.valueOf(config.get("confirm"))
                : null;
        return new Ui(
                configuredLabel != null && !configuredLabel.isBlank()
                        ? configuredLabel
                        : defaultLabel(action),
                configuredTone != null && !configuredTone.isBlank()
                        ? configuredTone
                        : defaultTone(action),
                confirm,
                TransitionUiConfig.commentRequired(config),
                TransitionUiConfig.commentChoices(config),
                TransitionUiConfig.imputation(config));
    }

    /** Libellé par défaut : code d'action lisible ("REJET_USAGER" → "Rejet usager"). */
    private static String defaultLabel(String action) {
        if (action == null || action.isBlank()) {
            return "";
        }
        String text = action.toLowerCase().replace('_', ' ').trim();
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /** Tonalité par défaut : rejet = danger, transfert = info, validation = succès. */
    private static String defaultTone(String action) {
        String code = action == null ? "" : action.toUpperCase();
        if (code.contains("REJET") || code.contains("REFUS")) {
            return "danger";
        }
        if (code.contains("IMPUT") || code.contains("TRANSMETTRE") || code.contains("TRANSMET")) {
            return "info";
        }
        if (code.contains("VALID") || code.contains("SOUMETTRE") || code.contains("SIGN")) {
            return "success";
        }
        return "neutral";
    }

    /**
     * Recherche paginée, tri stable (création décroissante, identifiant croissant).
     * Taille rabattue à {@link #MAX_PAGE_SIZE} ; {@code initiatorId} ignoré sauf admin ;
     * {@code ALL} réservé à l'admin (403 sinon).
     */
    public Page<WorkflowInstance> search(
            Viewer viewer, SearchCriteria criteria, Pageable pageable) {
        if (criteria.view() == InstanceView.ALL && !viewer.admin() && !viewer.auditor()) {
            throw new WorkflowForbiddenException(
                    "La vue complète est réservée aux administrateurs et auditeurs.");
        }
        int size = Math.min(Math.max(pageable.getPageSize(), 1), MAX_PAGE_SIZE);
        // Cache des rôles responsables par définition : une seule requête d'étapes par
        // définition, et AUCUNE requête d'historique (liste = étape courante seule), ce qui
        // supprime le N+1 par instance (recette 11.5).
        Map<UUID, DefinitionRules> rulesCache = new HashMap<>();
        List<WorkflowInstance> candidates = candidates(viewer, criteria.view(), rulesCache);
        List<WorkflowInstance> filtered = candidates.stream()
                .filter(instance -> matches(instance, viewer, criteria, rulesCache))
                .sorted(BY_NEWEST)
                .toList();
        int total = filtered.size();
        int from = Math.min(pageable.getPageNumber() * size, total);
        int to = Math.min(from + size, total);
        List<WorkflowInstance> page = filtered.subList(from, to);
        return new PageImpl<>(
                page,
                org.springframework.data.domain.PageRequest.of(
                        pageable.getPageNumber(), size, pageable.getSort()),
                total);
    }

    private List<WorkflowInstance> candidates(
            Viewer viewer, InstanceView view, Map<UUID, DefinitionRules> rulesCache) {
        // Triés avant plafonnement : sans cela, les dossiers récents seraient invisibles
        // dès que la table dépasse le garde-fou.
        return switch (view) {
            case ALL -> instances.findAll().stream()
                    .sorted(BY_NEWEST)
                    .limit(MAX_SCAN)
                    .toList();
            case MINE -> {
                List<WorkflowInstance> own = new ArrayList<>();
                if (viewer.userId() != null) {
                    // SEC-03 : identité complète ; pendant la fenêtre de transition, son
                    // identifiant nu est aussi interrogé (dossiers antérieurs au préfixe).
                    for (String stored : identityPolicy.storedCandidates(viewer.userId())) {
                        own.addAll(instances.findByInitiatorId(stored));
                        own.addAll(instances.findByAssigneeId(stored));
                    }
                }
                yield dedupe(own);
            }
            case INBOX -> instances.findByStatusIn(
                    java.util.List.of(InstanceStatus.ACTIVE, InstanceStatus.EN_CIRCUIT)).stream()
                    .filter(instance -> isCurrentStepPooled(instance, viewer, rulesCache))
                    .sorted(BY_NEWEST)
                    .limit(MAX_SCAN)
                    .toList();
        };
    }

    private boolean matches(
            WorkflowInstance instance,
            Viewer viewer,
            SearchCriteria criteria,
            Map<UUID, DefinitionRules> rulesCache) {
        // Liste : étape courante seule (pas d'historique) — voit le dossier en boîte mais
        // pas les étapes traversées, réservées à la consultation directe.
        if (!canRead(instance, viewer, rulesCache, false)) {
            return false;
        }
        if (criteria.definitionKey() != null
                && !criteria.definitionKey().equals(instance.getDefinition().getKey())) {
            return false;
        }
        if (criteria.status() != null && criteria.status() != instance.getStatus()) {
            return false;
        }
        if (criteria.currentStepKey() != null
                && !criteria.currentStepKey().equals(instance.getCurrentStepKey())) {
            return false;
        }
        // Recette 3.4 : le filtre initiateur d'un non-admin est sans effet.
        if (criteria.initiatorId() != null
                && viewer.admin()
                && !criteria.initiatorId().equals(instance.getInitiatorId())) {
            return false;
        }
        return true;
    }

    /** Consultation directe : étape courante OU traversée (historique). */
    private boolean canRead(WorkflowInstance instance, Viewer viewer) {
        return canRead(instance, viewer, new HashMap<>(), true);
    }

    private boolean canRead(
            WorkflowInstance instance,
            Viewer viewer,
            Map<UUID, DefinitionRules> rulesCache,
            boolean includeTraversed) {
        if (viewer.admin() || viewer.auditor()) {
            return true;
        }
        if (viewer.userId() != null
                && (identityPolicy.matches(viewer.userId(), instance.getInitiatorId())
                        || identityPolicy.matches(viewer.userId(), instance.getAssigneeId()))) {
            return true;
        }
        // Règle de lecture : rôle de l'étape courante (ou traversée en direct) dans le même
        // périmètre. Un dossier clos reste consultable par ceux qui l'ont traité : seule la
        // boîte collective (INBOX) est bornée aux dossiers ACTIVE.
        if (readableByRole(instance, viewer, rulesCache, includeTraversed)) {
            return true;
        }
        // Sprint 6 : visibilité parent <-> projet enfant. Celui qui lit le dossier parent
        // lit le projet enfant, et réciproquement (un seul niveau de récursion).
        return canReadLinked(instance, viewer, rulesCache, includeTraversed);
    }

    /** Lecture en cascade sur le lien parent-enfant (Sprint 6), bornée à un niveau. */
    private boolean canReadLinked(
            WorkflowInstance instance,
            Viewer viewer,
            Map<UUID, DefinitionRules> rulesCache,
            boolean includeTraversed) {
        // Vers le parent : lisible si le parent l'est (aucune requête supplémentaire —
        // la relation est déjà chargée paresseusement).
        WorkflowInstance parent = instance.getParentInstance();
        if (parent != null && linkedAllows(parent, viewer, rulesCache, includeTraversed)) {
            return true;
        }
        // Vers les enfants : uniquement en lecture directe (includeTraversed) pour ne pas
        // introduire de requête par ligne dans les listes filtrées (recette 11.5).
        if (includeTraversed) {
            List<WorkflowInstance> children = instances.findByParentInstanceIdIn(
                    java.util.List.of(instance.getId()));
            for (WorkflowInstance child : children) {
                if (linkedAllows(child, viewer, rulesCache, includeTraversed)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Les mêmes primitives de lecture que {@code canRead}, sans réentrée sur le lien. */
    private boolean linkedAllows(
            WorkflowInstance linked,
            Viewer viewer,
            Map<UUID, DefinitionRules> rulesCache,
            boolean includeTraversed) {
        if (viewer.admin() || viewer.auditor()) {
            return true;
        }
        if (viewer.userId() != null
                && (identityPolicy.matches(viewer.userId(), linked.getInitiatorId())
                        || identityPolicy.matches(viewer.userId(), linked.getAssigneeId()))) {
            return true;
        }
        return readableByRole(linked, viewer, rulesCache, includeTraversed);
    }

    /** Dossier en boîte collective : étape courante dont un rôle du demandeur est responsable. */
    private boolean isCurrentStepPooled(
            WorkflowInstance instance, Viewer viewer,
            Map<UUID, DefinitionRules> rulesCache) {
        // La bannette ne contient que le travail encore à prendre : un dossier déjà imputé à
        // un collègue reste lisible en consultation directe, mais sort de la boîte collective.
        if (instance.getAssigneeId() != null
                && !identityPolicy.matches(viewer.userId(), instance.getAssigneeId())) {
            return false;
        }
        return readableByRole(instance, viewer, rulesCache, false);
    }

    /**
     * Lecture autorisée par rôle et par périmètre. {@code includeTraversed} étend la portée aux
     * étapes traversées (historique) — pour la consultation directe, la boîte collective ne
     * retenant que l'étape courante. Chaque étape est évaluée avec son propre périmètre
     * ({@code scope:}) : un rôle suffit seulement si l'agent appartient aussi à la
     * direction/bureau effectif de cette étape.
     * Le rôle réservé {@code ADMIN} n'est jamais compté comme responsable d'étape.
     */
    private boolean readableByRole(
            WorkflowInstance instance,
            Viewer viewer,
            Map<UUID, DefinitionRules> rulesCache,
            boolean includeTraversed) {
        if (viewer.roles().isEmpty()) {
            return false;
        }
        DefinitionRules definitionRules = rulesCache.computeIfAbsent(
                instance.getDefinition().getId(), this::rulesByDefinition);
        Set<String> keys = relevantStepKeys(instance, includeTraversed);
        for (String key : keys) {
            StepRules rules = definitionRules.byStep().get(key);
            if (rules == null || rules.owners() == null) {
                continue;
            }
            boolean owner = rules.owners().stream()
                    .filter(role -> role != null && !"ADMIN".equalsIgnoreCase(role))
                    .anyMatch(viewer.roles()::contains);
            if (!owner) {
                continue;
            }
            StepScopeResolver.Scope scope = scopeResolver.resolve(
                    rules.scopeConfig(),
                    instance.getVariables(),
                    instance.getScopeDirection(),
                    instance.getScopeBureau());
            if (scope.permits(viewer.direction(), viewer.bureau())) {
                return true;
            }
        }
        return false;
    }

    /** Étapes dont les responsables peuvent lire le dossier (courante, et traversées si demandé). */
    private Set<String> relevantStepKeys(WorkflowInstance instance, boolean includeTraversed) {
        Set<String> keys = new HashSet<>();
        keys.add(instance.getCurrentStepKey());
        if (includeTraversed) {
            for (WorkflowHistory history :
                    histories.findByInstanceIdOrderByTimestampAsc(instance.getId())) {
                if (history.getFromStep() != null) {
                    keys.add(history.getFromStep());
                }
                if (history.getToStep() != null) {
                    keys.add(history.getToStep());
                }
            }
        }
        return keys;
    }

    private DefinitionRules rulesByDefinition(UUID definitionId) {
        Map<String, StepRules> byStep = steps.findByDefinitionId(definitionId).stream()
                .collect(Collectors.toMap(
                        WorkflowStep::getStepKey,
                        step -> new StepRules(step.getOwners(), step.getScopeConfig()),
                        (first, second) -> first));
        return new DefinitionRules(byStep);
    }

    private List<WorkflowInstance> dedupe(List<WorkflowInstance> instances) {
        return instances.stream()
                .collect(Collectors.toMap(
                        WorkflowInstance::getId, instance -> instance, (first, second) -> first))
                .values()
                .stream()
                .toList();
    }
}
