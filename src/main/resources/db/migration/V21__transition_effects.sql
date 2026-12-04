-- ==============================================================================
-- V21 - Effets déclaratifs sur les transitions de workflow.
-- Ajoute une colonne JSONB 'effects' à la table workflow_transition pour stocker
-- la liste ordonnée des effets déclarés (ex. SET_HANDLER, ASSIGN_NUMBER, GENERATE_DOCUMENT).
-- Idempotente et rejouable sans effet de bord.
-- ==============================================================================

ALTER TABLE workflow_transition
    ADD COLUMN IF NOT EXISTS effects jsonb;

COMMENT ON COLUMN workflow_transition.effects IS
    'Liste ordonnée des effets déclarés sur la transition (stockée en JSONB)';
