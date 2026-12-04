-- ==============================================================================
-- V22 - Configuration du document final rattachée au circuit (bloc document:).
-- Ajoute une colonne JSONB 'document_config' à la table workflow_definition pour
-- stocker le modèle, le pattern de numérotation, le périmètre, le mapping et le cachet.
-- Idempotente et rejouable sans effet de bord.
-- ==============================================================================

ALTER TABLE workflow_definition
    ADD COLUMN IF NOT EXISTS document_config jsonb;

COMMENT ON COLUMN workflow_definition.document_config IS
    'Configuration du document final rattachée au circuit (templateId, numberPattern, numberScope, fieldMapping, stamp)';
