-- ==============================================================================
-- V18 - Studio no-code : configuration d'interface des actions de transition.
-- Chaque transition peut porter un bloc 'ui' (libelle du bouton, tonalite,
-- confirmation, motif obligatoire ou liste de choix, modale d'imputation).
-- Le moteur continue de fonctionner sans ce bloc : l'interface retombe alors sur
-- le code d'action et sur une tonalite derivee du type d'action.
--   ui_config  jsonb nullable : aucune regle metier figee dans le schema SQL.
-- Idempotente et rejouable sans effet de bord.
-- ==============================================================================

ALTER TABLE workflow_transition
    ADD COLUMN IF NOT EXISTS ui_config jsonb;

COMMENT ON COLUMN workflow_transition.ui_config IS
    'Configuration d''affichage de l''action (label, tone, confirm, comment, imputation)';
