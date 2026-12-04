# Écarts entre YAML Cibles (Sprint 1) et Capacités Actuelles du Moteur

## Résumé

Les YAML cibles introduisent **3 nouveaux blocs structurels** et **8 nouveaux effets** qui ne sont pas encore implémentés dans le moteur.

---

## Nouveaux Blocs Structurels (non implémentés)

### 1. Bloc `document` (niveau racine)

**Localisation** : Après le bloc `settings`, même niveau que `definition`, `entryPoints`, `variables`, `steps`, `transitions`

**Utilisation** : Configuration du document final rattachée au circuit (BF-30)

**Champs requis** :
- `templateId` : UUID du modèle DOCX déposé
- `numberPattern` : Masque de numérotation (ex: `ACTE-{YYYY}-{DIRECTION}-{SEQ:4}`)
- `numberScope` : Périmètre de numérotation
- `fieldMapping` : Correspondance placeholders → données du dossier
- `stamp` : Configuration du cachet

**État actuel** :
- ❌ Bloc non reconnu par le YAML parser (`WorkflowConfigDTO`)
- ❌ Pas de persistence en base (pas de colonne dans `workflow_definition`)
- ❌ Pas de lecture via API

**Impact** : BF-30 non satisfait

---

### 2. Bloc `effects` (dans transitions)

**Localisation** : Dans chaque transition, après `condition`, avant `ui`

**Utilisation** : Opérations ordonnées exécutées dans la même transaction (BF-07, BF-08)

**Effets requis** :
- `SET_HANDLER` : Marqueur interne (équivalent à `setsHandler: true`)
- `ASSIGN_NUMBER` : Numérotation automatique (BF-28)
- `GENERATE_DOCUMENT` : Génération document final (BF-29)
- `CREER_ENFANT` : Création workflow enfant (BF-20)
- `RECORD_REJECT` : Historisation des rejets (BF-16)
- `RECORD_COMMISSION` : Historisation des commissions (BF-16)
- `CLOTURE_PARENT` : Clôture du dossier parent (BF-25)

**État actuel** :
- ❌ Bloc non reconnu par le YAML parser
- ❌ Pas de registre d'exécuteurs d'effects
- ❌ Pas d'exécution d'effects lors des transitions
- ❌ `setsHandler` existe mais n'est pas traduit en effet interne

**Impact** : BF-07, BF-08 non satisfaits

---

### 3. Bloc `stamp` (dans document)

**Localisation** : Sous le bloc `document`

**Utilisation** : Cachet configurable sur le document final (BF-33)

**Champs requis** :
- `enabled` : Activation du cachet
- `imageKey` : Clé de stockage de l'image
- `position` : Position sur la page
- `stepKey` : Étape qui appose le cachet

**État actuel** :
- ❌ Bloc non reconnu
- ❌ Pas de support de cachet dans `ActPdfRenderer` ou `DocxTemplateRenderer`
- ❌ Pas de stockage d'images de cachet

**Impact** : BF-33 non satisfait

---

## Nouveaux Effets (non implémentés)

### ASSIGN_NUMBER

**Description** : Attribue automatiquement un numéro selon le pattern du bloc `document`

**Paramètres** : `scope` (facultatif) - périmètre de numérotation

**État actuel** :
- ✅ `DocumentNumberGenerator` existe et fonctionne atomiquement
- ❌ Pas d'intégration avec les transitions
- ❌ La variable `numeroOfficiel` est encore saisie manuellement dans Girafe v1

**Modification requise** :
- Ajouter l'effet au registre d'exécuteurs
- Exécuter `DocumentNumberGenerator.next()` lors de la transition
- Stocker le numéro dans les variables du dossier

---

### GENERATE_DOCUMENT

**Description** : Génère le document final (PDF) à la clôture

**Paramètres** : Aucun

**État actuel** :
- ✅ `FinalDocumentService` existe et fonctionne via événement `InstanceCompletedEvent`
- ✅ `ActPdfRenderer` et `DocxTemplateRenderer` existent
- ❌ Pas d'intégration avec les effects
- ❌ Génération uniquement sur événement, pas sur effet explicite

**Modification requise** :
- Ajouter l'effet au registre d'exécuteurs
- Appeler `FinalDocumentService.generate()` lors de la transition
- Utiliser la configuration du bloc `document` au lieu de `request_type_version`

---

### CREER_ENFANT

**Description** : Crée un workflow enfant (projet de lettre) lié au dossier parent

**Paramètres** :
- `workflowKey` : Clé du workflow enfant
- `startStep` : Étape de départ dans l'enfant

**État actuel** :
- ❌ Pas de notion de workflow enfant
- ❌ Pas de colonne `parent_instance_id` dans `workflow_instance`
- ❌ Pas de colonne `child_instance_id` dans `workflow_instance`
- ❌ Pas de cardinalité maximale (1 enfant par parent)

**Modifications requises** :
- Migration V21 : Ajouter `parent_instance_id` et `child_instance_id` à `workflow_instance`
- Contrainte d'unicité : un parent ne peut avoir qu'un enfant
- Logique de création d'instance avec lien parent
- Logique de clôture du parent quand l'enfant est délivré

---

### RECORD_REJECT

**Description** : Historise un rejet dans l'historique (BF-16)

**Paramètres** : Aucun

**État actuel** :
- ✅ `workflow_history` existe
- ❌ Pas de colonne `nature` pour distinguer transition vs événement
- ❌ Toutes les entrées sont des transitions (changement d'étape)

**Modifications requises** :
- Migration V21 : Ajouter colonne `nature` à `workflow_history` (enum : TRANSITION, EVENT)
- Logique d'écriture d'historique pour les événements sans changement d'étape

---

### RECORD_COMMISSION

**Description** : Historise une commission (BF-16)

**Paramètres** : Aucun

**État actuel** :
- ❌ Pas de statut `EN_COMMISSION` dans `InstanceStatus`
- ❌ Pas de support des événements sans changement d'étape

**Modifications requises** :
- Migration V21 : Ajouter `EN_COMMISSION` à `InstanceStatus`
- Utiliser `RECORD_COMMISSION` pour l'action COMMISSION

---

### CLOTURE_PARENT

**Description** : Clôture le dossier parent quand l'enfant est délivré (BF-25, BF-26)

**Paramètres** : Aucun

**État actuel** :
- ❌ Pas de workflow enfant
- ❌ Pas de lien parent/enfant

**Modifications requises** :
- Logique pour trouver le parent via `child_instance_id`
- Transition du parent vers `CLOTURE` ou statut équivalent
- Tout dans la même transaction (BF-25)

---

### SET_HANDLER

**Description** : Marqueur interne, équivalent à `setsHandler: true` (pour conversion)

**Paramètres** : Aucun

**État actuel** :
- ✅ `setsHandler` existe et fonctionne
- ❌ Pas traduit en effet interne

**Modification requise** :
- Ajouter l'effet au registre d'exécuteurs
- Réutiliser la logique existante de `setsHandler`

---

## Nouvelles Actions (non implémentées)

### LETTRE

**Description** : Crée le projet de lettre (BF-20)

**État actuel** :
- ❌ Action non reconnue
- ❌ Pas de workflow enfant

**Modification requise** :
- Ajouter l'action `LETTRE` aux actions valides
- Intégrer avec l'effet `CREER_ENFANT`

---

### COMMISSION

**Description** : Envoie le dossier en commission (BF-15)

**État actuel** :
- ❌ Action non reconnue
- ❌ Pas de statut `EN_COMMISSION`

**Modification requise** :
- Ajouter l'action `COMMISSION` aux actions valides
- Pas de changement d'étape (target = étape courante)
- Intégrer avec l'effet `RECORD_COMMISSION`

---

## Modifications de YAML Existant

### Girafe v1 → v2

**Changements** :
1. Ajout du bloc `document` (niveau racine)
2. Ajout de l'effet `ASSIGN_NUMBER` sur transition NUMEROTEUR
3. Ajout de l'effet `GENERATE_DOCUMENT` sur transition NUMEROTEUR
4. Retrait de `numeroOfficiel` de `requiredDataOnValidate` à NUMEROTEUR

**Impact** :
- Le numéro n'est plus saisi manuellement
- Le document est rattaché au circuit, plus au type de demande

---

### E-services v1 → v2

**Changements** :
1. Ajout de l'action `LETTRE` avec effet `CREER_ENFANT`
2. Ajout de l'action `COMMISSION` avec effet `RECORD_COMMISSION`
3. Ajout de l'effet `RECORD_REJECT` sur les transitions REJET
4. Nouveau workflow enfant : `PROJET_LETTRE`

**Impact** :
- Nouveau cycle : dossier → projet de lettre → lettre délivrée
- Historique enrichi avec événements de traitement

---

## Récapitulatif par Sprint

### Sprint 1 (Cible écrite)
- ✅ YAML cibles créés (Girafe v2, E-services v2, Projet de lettre)
- ✅ Documentation YAML v2 créée
- ✅ Liste des écarts identifiée

### Sprint 2 (Effets déclarés)
- ❌ Implémenter le bloc `effects` dans YAML parser
- ❌ Créer le registre d'exécuteurs d'effects
- ❌ Traduire `setsHandler` en effet interne
- ❌ Implémenter effets : SET_HANDLER, ASSIGN_NUMBER, GENERATE_DOCUMENT
- ❌ Tests : un effet qui échoue annule toute la transition

### Sprint 3 (Document attaché + Numérotation)
- ❌ Implémenter le bloc `document` dans YAML parser
- ❌ Persister la configuration document dans `workflow_definition`
- ❌ Lier la numérotation au NUMEROTEUR (effet ASSIGN_NUMBER)
- ❌ Retirer la saisie manuelle de `numeroOfficiel`
- ❌ Tests : dossier Girafe sort PDF numéroté sans saisie

### Sprint 4 (Cachet)
- ❌ Implémenter le bloc `stamp` dans YAML parser
- ❌ Implémenter le support du cachet dans les renderers
- ❌ Stockage des images de cachet
- ❌ Tests : PDF Girafe contient numéro et cachet

### Sprint 5 (Événements)
- ❌ Ajouter colonne `nature` à `workflow_history`
- ❌ Implémenter effets RECORD_REJECT, RECORD_COMMISSION
- ❌ Ajouter actions LETTRE, COMMISSION
- ❌ Tests : traitement historisé avec motif

### Sprint 6 (Workflow enfant)
- ❌ Migration V21 : parent_instance_id, child_instance_id
- ❌ Implémenter effet CREER_ENFANT
- ❌ Implémenter effet CLOTURE_PARENT
- ❌ Contrainte cardinalité maximale 1
- ❌ Tests : LETTRE crée projet, délivrance clôture dossier

### Sprint 7 (Référentiels)
- ❌ Enrichir `request_type` : délai, service, pièces, note
- ❌ Créer séquence de numérotation de dossier
- ❌ Tables de motifs administrables
- ❌ Tests : catalogue, numéro au dépôt

### Sprint 8 (Vérification)
- ❌ Implémenter code de vérification
- ❌ Implémenter génération QR code
- ❌ Endpoint public de contrôle
- ❌ Tests : code scanné valide

---

## Conclusion

Le moteur actuel est à **environ 60%** des exigences du cahier des charges. Les **40% restants** nécessitent des modifications architecturales significatives :

1. **Architecture des effects** (Sprint 2) - changement majeur du modèle d'exécution
2. **Workflow enfant** (Sprint 6) - changement architectural risqué
3. **Document rattaché au circuit** (Sprint 3) - déplacement de la configuration
4. **Événements de traitement** (Sprint 5) - enrichissement de l'historique
5. **Cachet et vérification** (Sprints 4 et 8) - nouvelles fonctionnalités

Les YAML cibles sont prêts et servent de spécification pour les sprints à venir.
