-- ==============================================================================
-- V24 - Lien dossier parent -> projet enfant (Sprint 6, BF-20/BF-25/BF-26).
--   parent_instance_id   cle etrangere auto-referencee vers workflow_instance :
--                        le dossier cree par l'effet CREER_ENFANT rattache son
--                        projet de lettre au dossier d'origine.
--   uk_..._one_child     index unique partiel : un dossier parent ne possede
--                        qu'un seul projet enfant (quelles que soient les
--                        tentatives concurrentes, la contrainte arbitre).
-- Idempotente et rejouable sans effet de bord.
-- ==============================================================================

ALTER TABLE workflow_instance
    ADD COLUMN IF NOT EXISTS parent_instance_id uuid;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_workflow_instance_parent'
    ) THEN
        ALTER TABLE workflow_instance
            ADD CONSTRAINT fk_workflow_instance_parent
            FOREIGN KEY (parent_instance_id) REFERENCES workflow_instance (id);
    END IF;
END $$;

-- PostgreSQL n'indexe pas les cles etrangeres par defaut (cf. V4).
CREATE INDEX IF NOT EXISTS idx_workflow_instance_parent
    ON workflow_instance (parent_instance_id);

-- Un seul projet enfant par dossier parent (valeurs non nulles uniquement).
CREATE UNIQUE INDEX IF NOT EXISTS uk_workflow_instance_one_child
    ON workflow_instance (parent_instance_id)
    WHERE parent_instance_id IS NOT NULL;

COMMENT ON COLUMN workflow_instance.parent_instance_id IS
    'Dossier parent dont ce dossier est le projet enfant (CREER_ENFANT) ; null pour un dossier ordinaire';

-- Etend la contrainte de statuts (V8, chk_workflow_instance_status) aux nouveaux
-- statuts du Sprint 6 : EN_CIRCUIT (projet enfant en circulation), LETTRE (parent
-- en attente de delivrance), DELIVRE (projet delivre) et CLOTURE (parent cloture).
ALTER TABLE workflow_instance DROP CONSTRAINT IF EXISTS chk_workflow_instance_status;
ALTER TABLE workflow_instance
    ADD CONSTRAINT chk_workflow_instance_status
    CHECK (status IN ('ACTIVE', 'COMPLETED', 'CANCELLED', 'REJECTED_FINAL',
                      'EN_CIRCUIT', 'LETTRE', 'DELIVRE', 'CLOTURE'));
