-- Studio no-code : périmètre déclaré sur une étape (INHERITED, STATIC, PAYLOAD_DYNAMIC).
-- Le bloc est conservé avec la définition ; le moteur d'exécution ne le consomme pas encore.
ALTER TABLE workflow_step
    ADD COLUMN IF NOT EXISTS scope_config jsonb;

COMMENT ON COLUMN workflow_step.scope_config IS
    'Périmètre de l''étape (studio no-code) : mode + direction/bureau ou expressions SpEL.';
