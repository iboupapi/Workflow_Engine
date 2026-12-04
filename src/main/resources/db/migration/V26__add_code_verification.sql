-- ==============================================================================
-- V26 - Code de vérification publique pour les documents (Sprint 8).
--   - generated_document : ajout de code_verification pour la vérification publique
--   - Index unique sur code_verification pour garantir l'unicité
-- Idempotente et rejouable sans effet de bord.
-- ==============================================================================

ALTER TABLE generated_document
    ADD COLUMN IF NOT EXISTS code_verification varchar(64);

CREATE UNIQUE INDEX IF NOT EXISTS idx_generated_document_verification_code
    ON generated_document(code_verification);

COMMENT ON COLUMN generated_document.code_verification IS
    'Code unique de vérification publique pour authentifier un document via QR code';

GRANT SELECT ON generated_document TO workflow_app;
