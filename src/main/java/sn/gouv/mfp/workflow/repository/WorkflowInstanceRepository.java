package sn.gouv.mfp.workflow.repository;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import sn.gouv.mfp.workflow.domain.execution.InstanceStatus;
import sn.gouv.mfp.workflow.domain.execution.WorkflowInstance;

public interface WorkflowInstanceRepository extends JpaRepository<WorkflowInstance, UUID> {

    List<WorkflowInstance> findByDefinitionId(UUID definitionId);

    List<WorkflowInstance> findByStatus(InstanceStatus status);

    /**
     * Dossiers dont le statut appartient à la liste (Sprint 6) : la boîte collective
     * doit contenir les projets enfants en circuit ({@code EN_CIRCUIT}) au même titre
     * que les dossiers {@code ACTIVE}.
     */
    List<WorkflowInstance> findByStatusIn(Collection<InstanceStatus> statuses);

    long countByStatusIn(Collection<InstanceStatus> statuses);

    List<WorkflowInstance> findByInitiatorId(String initiatorId);

    List<WorkflowInstance> findByAssigneeId(String assigneeId);

    /**
     * Projet enfant rattaché à un dossier parent (Sprint 6, BF-20).
     * L'index unique partiel {@code uk_workflow_instance_one_child} garantit au plus un résultat.
     */
    Optional<WorkflowInstance> findByParentInstanceId(UUID parentInstanceId);

    /** Enfants directs d'un dossier (projection legere pour la visibilite). */
    List<WorkflowInstance> findByParentInstanceIdIn(Collection<UUID> parentInstanceIds);

    /**
     * Nombre de dossiers ACTIVE de l'initiateur pour une définition donnée.
     * Sert le contrôle du plafond maxActiveInstancesPerInitiator (module 6.1).
     * <p>
     * SEC-03 : le compte porte sur l'identité COMPLÈTE ({@code nomEmetteur:sub}). La liste
     * permet d'y ajouter, pendant la seule fenêtre de transition, l'identifiant nu des
     * dossiers antérieurs au préfixe.
     */
    long countByDefinitionIdAndInitiatorIdInAndStatus(
            UUID definitionId, Collection<String> initiatorIds, InstanceStatus status);

    /**
     * Nombre de dossiers ACTIVE de l'initiateur pour un type d'acte donné.
     * Utilisé par le contrôle de quota « par type » (module 6.1 — règle « un projet du même type en cours »).
     * Extrait la clé 'natureActe' depuis la colonne JSONB {@code variables}.
     * <p>
     * SEC-03 : compte par identité complète (liste = identité + identifiant nu éventuel
     * pendant la fenêtre de transition).
     */
    @Query(value = """
        SELECT COUNT(i) FROM WorkflowInstance i 
        WHERE i.initiatorId IN :initiatorIds 
          AND i.status = 'ACTIVE' 
          AND i.definition.key = :definitionKey
          AND FUNCTION('jsonb_extract_path_text', i.variables, 'natureActe') = :natureActe
    """)
    long countActiveInstancesByInitiatorAndNatureActe(
            @Param("initiatorIds") Collection<String> initiatorIds,
            @Param("definitionKey") String definitionKey,
            @Param("natureActe") String natureActe
    );

    /**
     * Récupère une instance en posant un verrou pessimiste en écriture (SELECT ... FOR UPDATE)
     * sur la ligne PostgreSQL : les transactions concurrentes sur le même dossier patientent
     * jusqu'à la fin de la transaction courante, ce qui prévient les race conditions
     * (double validation, par ex.). À appeler impérativement dans une transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM WorkflowInstance i WHERE i.id = :id")
    Optional<WorkflowInstance> findByIdWithLock(@Param("id") UUID id);

    /**
     * Pose un verrou consultatif transactionnel PostgreSQL (MOT-05) identifié par {@code key}.
     * <p>
     * Sert à sérialiser le contrôle du plafond de dossiers actifs par rôle initiateur et par
     * type d'acte lors d'une initiation : deux initiations concurrentes du même initiateur sur
     * le même circuit patientent l'une sur l'autre, la seconde comptant alors le dossier déjà
     * créé par la première. Le verrou est libéré automatiquement à la fin de la transaction ;
     * à appeler impérativement dans une transaction.
     */
    @Query(value = "SELECT pg_advisory_xact_lock(:key)", nativeQuery = true)
    void acquireQuotaLock(@Param("key") long key);
}
