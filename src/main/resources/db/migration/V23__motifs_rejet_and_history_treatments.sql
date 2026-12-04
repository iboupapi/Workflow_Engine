-- ==============================================================================
-- V23 - Traitements du dossier et motifs de rejet administrables (Sprint 5).
--   motifs_rejet            referentiel administrable des motifs de rejet
--                           (code, libelle, portee DOSSIER/CIRCUIT/TOUS)
--   workflow_history        3 nouvelles colonnes optionnelles pour historiser
--                           les traitements : treatment_type (REJET, COMMISSION,
--                           LETTRE), observation (texte libre de l'agent) et
--                           rejection_reason_code (code du motif selectionne).
-- Idempotente et rejouable sans effet de bord.
-- ==============================================================================

CREATE TABLE IF NOT EXISTS motifs_rejet (
    id uuid NOT NULL,
    code varchar(64) NOT NULL,
    libelle varchar(255) NOT NULL,
    portee varchar(16) NOT NULL DEFAULT 'TOUS',
    definition_key varchar(128),
    active boolean NOT NULL DEFAULT true,
    created_at timestamp with time zone NOT NULL DEFAULT now(),
    CONSTRAINT motifs_rejet_pkey PRIMARY KEY (id),
    CONSTRAINT ck_motifs_rejet_portee CHECK (portee IN ('DOSSIER', 'CIRCUIT', 'TOUS')),
    CONSTRAINT ck_motifs_rejet_definition_key CHECK (
        (portee = 'CIRCUIT' AND definition_key IS NOT NULL)
        OR (portee IN ('DOSSIER', 'TOUS') AND definition_key IS NULL)
    )
);

-- Unicite du code par portee (definition_key traite comme chaine vide si NULL).
CREATE UNIQUE INDEX IF NOT EXISTS uk_motifs_rejet_code_scope
    ON motifs_rejet (code, portee, COALESCE(definition_key, ''));

CREATE INDEX IF NOT EXISTS idx_motifs_rejet_active ON motifs_rejet (active) WHERE active = true;
CREATE INDEX IF NOT EXISTS idx_motifs_rejet_definition ON motifs_rejet (definition_key);

-- Droits du compte applicatif : lecture pour resoudre un motif lors d'un rejet,
-- ecriture pour l'administration des motifs (API admin).
GRANT SELECT, INSERT, UPDATE, DELETE ON motifs_rejet TO workflow_app;

-- Colonnes de traitement sur l'historique (nullable : les transitions ordinaires
-- ne les renseignent pas).
ALTER TABLE workflow_history
    ADD COLUMN IF NOT EXISTS treatment_type varchar(16),
    ADD COLUMN IF NOT EXISTS observation text,
    ADD COLUMN IF NOT EXISTS rejection_reason_code varchar(64);

COMMENT ON COLUMN workflow_history.treatment_type IS
    'Type de traitement : REJET, COMMISSION ou LETTRE (null pour les transitions ordinaires)';
COMMENT ON COLUMN workflow_history.observation IS
    'Observation redigee par l''agent lors du traitement';
COMMENT ON COLUMN workflow_history.rejection_reason_code IS
    'Code du motif de rejet selectionne dans la table motifs_rejet (null si motif libre ou sans motif)';
