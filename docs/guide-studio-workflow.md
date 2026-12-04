# Guide du Studio de workflow

Ce guide explique les champs de l’onglet **Workflows** de la Console d’administration MFPTSP. Le Studio dessine un graphe : les boîtes représentent les étapes, les flèches les transitions. Il génère le YAML v2 puis le publie dans le moteur.

Références : [format YAML v2](yaml-format-schema-v2.md), [authentification et rôles](authentification.md), exemples de circuits dans `src/main/resources/workflows/`.

## 1. Se repérer dans le Studio

- **Barre du haut** : retour à la bibliothèque, clé/libellé du circuit, aperçu YAML, export YAML et import.
- **Colonne gauche** : ajoute des étapes préconfigurées.
- **Canevas central** : visualise les étapes et les flèches. Cliquez sur une boîte pour modifier une étape, sur une flèche pour modifier son action et ses routes.
- **Inspecteur droit** : montre le formulaire de l’élément sélectionné. Sans sélection, il montre les réglages généraux (paramètres, variables, points d’entrée, document).
- **Erreurs** : bloquent l’import. **Avertissements** : signalent une chose à vérifier sans nécessairement empêcher l’import.
- **Voir le YAML** : aperçu en lecture seule. **Exporter YAML** : télécharge le YAML produit. Pour modifier, revenez à la vue visuelle.

Un nouveau circuit contient déjà un exemple simple : `DEPOT_USAGER` (START) → `INSTRUCTION` (TASK) → `CLOTURE` (END), avec les actions `SOUMETTRE` puis `VALIDER`. La clé et le libellé du circuit sont initialement vides : il faut les renseigner.

### Identification du circuit

| Champ | À quoi il sert |
|---|---|
| **Clé du circuit** | Identifiant technique unique utilisé par les API et les liens entre workflows. Exemple `DEMANDE_CONGE`. Le Studio met en majuscules et remplace les espaces par `_`. En édition, la clé est verrouillée. |
| **Libellé** | Nom lisible affiché dans l’interface, par exemple `Demande de congé`. À renseigner avant l’import. |
| **Version** | Attribuée par le serveur, pas par l’utilisateur. Le premier import crée la version 1 ; une modification crée la version suivante. Un import identique ne crée pas de nouvelle version. |

## 2. Étapes : ajout et configuration

### Modèles proposés

| Modèle | Valeurs initiales |
|---|---|
| **Dépôt usager** | START, clé `DEPOT_USAGER`, propriétaire `CITOYEN`. |
| **Instruction** | TASK, clé `INSTRUCTION`, propriétaire `AGENT_TRAITEMENT`. |
| **Avis** | TASK, clé `AVIS`, propriétaire `CHEF_BUREAU`. |
| **Validation** | TASK, clé `VALIDATION`, propriétaire `CHEF_DIVISION`. |
| **Signature** | TASK, clé `SIGNATURE`, propriétaire `DGFP`. |
| **Clôture** | END, clé `CLOTURE`, propriétaire initial `DGFP`. |
| **Étape vide** | TASK, sans rôle propriétaire : à configurer. |

Les clés de modèle sont rendues uniques (`AVIS`, `AVIS_2`, etc.). Si une étape autre que END est sélectionnée avant d’ajouter une nouvelle étape, le Studio crée automatiquement une flèche vers elle : `SOUMETTRE` depuis START, `VALIDER` depuis TASK. Vérifiez toujours cette transition. Une étape END termine le dossier ; un propriétaire n’est utile que si une action doit être effectuée depuis cette étape.

### Types d’étape

- **START — initiation** : point où une nouvelle instance commence. Les rôles responsables et, s’ils existent, les points d’entrée déterminent qui peut la démarrer.
- **TASK — traitement** : étape de travail où un ou plusieurs rôles examinent le dossier et exécutent une action.
- **END — clôture** : état final du circuit. Il faut au moins une étape END. Les effets qui finalisent le document sont configurés sur une transition qui mène à cette clôture.

### Champs de l’inspecteur d’étape

| Champ | Explication |
|---|---|
| **Clé** | Identifiant technique de l’étape, unique dans le circuit, par exemple `CHEF_DIVISION`. Les transitions et les points d’entrée la référencent. Le renommage répercute les références que le Studio connaît. |
| **Libellé** | Nom compréhensible par l’agent, par exemple `Validation par le chef de division`. Recommandé même s’il est facultatif côté moteur. |
| **Type** | START, TASK ou END, décrits ci-dessus. Le circuit doit contenir START et END. |
| **Rôles responsables** | Rôles séparés par des virgules, par exemple `AGENT_TRAITEMENT, CHEF_BUREAU`. La liste de suggestions du Studio est : `AGENT_BUREAU`, `AGENT_TRAITEMENT`, `CHEF_BUREAU`, `CHEF_DIVISION`, `CITOYEN`, `DGFP`, `DLEC`, `DPB`, `DPR`, `DS`, `MINISTRE`, `NUMEROTEUR`, `SG`, `SGG`, `SG_CABINET`, `S_VISA`. Ils contrôlent la bannette et le droit d’agir et doivent correspondre aux rôles métier configurés dans la sécurité. `ADMIN` est interdit : l’administrateur règle le moteur, il n’est pas validateur. Une liste vide n’accorde le traitement à aucun rôle. |
| **Données requises à la validation** | Clés de variables séparées par des virgules, par exemple `nomDemandeur, natureActe`. Elles doivent être déclarées dans **Variables**. Une action positive est refusée si l’une est absente, nulle ou vide. Cette vérification n’est pas appliquée à l’action `REJETER`. |
| **Périmètre de traitement** | Restreint l’accès à une direction ou à un bureau. Il sert au filtrage de la bannette et au contrôle du droit d’agir. Voir les modes ci-après. |
| **Actions sortantes** | Actions proposées depuis l’étape. Sans action sortante, le dossier ne peut pas avancer. Cliquez **Action** pour en ajouter une. Des routes de même nom partagent un seul bouton. |

### Périmètre (`scope`)

- **Hérité** : pas de restriction dédiée à cette étape ; le périmètre du dossier est conservé. C’est le choix par défaut.
- **Statique** : fixe le destinataire de l’étape. **Direction** est le code obligatoire (ex. `DGFP`) ; **Bureau** est facultatif (ex. `BUREAU_ACTES`).
- **Dynamique** : calcule le destinataire à partir des variables du dossier. **Expression de direction** est obligatoire ; **Expression de bureau** est facultative. Exemple `#variables['directionDestinataire']`.

Les codes sont comparés au périmètre porté par le jeton de l’agent. Les expressions suivent les règles SpEL de la section 6.

## 3. Transitions : actions, routes et boutons

Une **action** est l’événement demandé par l’utilisateur (`VALIDER`, `REJETER`, `IMPUTER`, etc.). Une **route** associe cette action à une cible, éventuellement avec une condition. Plusieurs routes de même action sont évaluées dans l’ordre ; la première condition vraie est prise. Créez donc les routes spécifiques avant la route générale sans condition. Le panneau n’a pas de commande de réordonnancement : si les routes existent déjà dans le mauvais ordre, supprimez-les et recréez-les dans le bon ordre.

| Champ | Explication |
|---|---|
| **Action** | Code libre, converti en majuscules. `REJETER` a un comportement métier particulier ; `IMPUTER` nécessite un destinataire `assignee` ; `REJET_DEFINITIF` termine le dossier en rejet final. |
| **Libellé du bouton** | Texte affiché, maximum 80 caractères. Vide : l’action brute est affichée. Ex. `Transmettre au secrétariat`. |
| **Tonalité** | Couleur du bouton : automatique, vert `success`, rouge `danger`, orange `warning`, bleu `info`, gris `neutral`. C’est visuel, ce n’est pas une permission. |
| **Confirmation** | Texte de confirmation avant l’action, maximum 200 caractères. Vide : pas de confirmation. |
| **Commentaire obligatoire** | Refuse l’action si aucun commentaire n’est fourni ; cette règle s’applique également aux appels API hors console. |
| **Motifs proposés** | Un motif par ligne. L’utilisateur peut choisir un motif ou saisir un autre commentaire. Motifs non vides, sans doublons et jusqu’à 120 caractères chacun. Sans liste, le commentaire est libre. |
| **Ouvrir la modale d’imputation** | Visible seulement si l’action est `IMPUTER`. Ouvre le choix du destinataire et renseigne `assignee`. Sans cette case, le Studio ne propose pas cette modale. |
| **Cible** | Étape suivante ou cible virtuelle ci-dessous. |
| **Condition (facultative)** | Expression SpEL évaluée avant d’utiliser cette route. Vide signifie route inconditionnelle. Une erreur d’évaluation refuse l’action, elle ne rend pas la condition vraie. |
| **Pose le responsable du traitement (`setsHandler`)** | Enregistre l’acteur et l’étape comme responsable du traitement. Nécessaire si une route cible ensuite `RESPONSABLE_TRAITEMENT`. L’effet `SET_HANDLER` est équivalent. |
| **Effets** | Opérations métier ordonnées, exécutées dans la transaction de la transition. Si un effet échoue, le changement de transition est annulé. |
| **Route** | Ajoute un chemin supplémentaire à la même action en reprenant la présentation du bouton. Supprimer une route n’efface que ce chemin ; supprimer l’action efface tous ses chemins. |

### Cibles possibles

- **Étape du circuit** : étape nommée de ce workflow.
- **`INITIATEUR`** : retourne à l’étape de démarrage trouvée dans l’historique du dossier.
- **`ETAPE_PRECEDENTE`** : retourne à la dernière étape traversée.
- **`RESPONSABLE_TRAITEMENT`** : retourne à l’étape où le responsable a été mémorisé par `setsHandler`/`SET_HANDLER`.
- **`CREER_ENFANT`** : cible définie par le format YAML ; dans le Studio, configurez plutôt l’effet `CREER_ENFANT` avec une clé de workflow enfant et son étape de départ. Un dossier parent ne peut avoir qu’un projet enfant.

### Effets disponibles

| Effet | Utilité / paramètres |
|---|---|
| **`ASSIGN_NUMBER`** | Génère le numéro officiel selon le masque du bloc document et le range sous `numeroOfficiel`. Configurez le masque, et éventuellement le périmètre de numérotation. |
| **`GENERATE_DOCUMENT`** | Génère le PDF final à partir du modèle DOCX et de ses options. À placer sur la transition de finalisation prévue, généralement vers END. |
| **`SET_HANDLER`** | Mémorise l’acteur et l’étape responsable ; équivaut à `setsHandler: true`. |
| **`RECORD_REJECT`** | Marque la trace comme traitement de type rejet et peut mémoriser le code motif. À employer sur les chemins de rejet qui doivent apparaître comme tels dans l’historique. |
| **`RECORD_COMMISSION`** | Marque la trace comme traitement de type commission. |
| **`CREER_ENFANT`** | Crée un workflow enfant lié au dossier parent. **Clé du workflow enfant** doit désigner un workflow publié ; **Étape de départ enfant** doit exister (souvent `START`). |
| **`CLOTURE_PARENT`** | Sur la fin du projet enfant, délivre l’enfant et clôt le parent. Nécessite un parent existant dans un statut qui autorise la clôture. |
| **`FAIL_EFFECT`** | Provoque volontairement un échec afin de vérifier le rollback. Réservé aux tests : ne pas le laisser dans un circuit métier. |

Le Studio expose les deux paramètres de `CREER_ENFANT`. Il n’a pas d’éditeur générique de paramètres pour les autres effets ; certaines options YAML avancées doivent être configurées en dehors du formulaire visuel.

## 4. Paramètres généraux

Ils apparaissent dans le panneau droit lorsqu’aucune boîte ni flèche n’est sélectionnée.

### Limites et reprise

| Champ | Explication |
|---|---|
| **Dossiers actifs / initiateur** | Nombre maximal (> 0) de dossiers ACTIVE simultanés par initiateur pour cette version du circuit. Vide : aucune limite. |
| **Dossiers actifs / type** | Limite par initiateur et par type d’acte (`natureActe`). Peut se cumuler avec la limite initiateur ; la plus stricte s’applique. Vide : désactivée. |
| **Reprise après rejet** | `FROM_START` reprend au début ; `FROM_REJECTING_STEP` reprend à l’étape qui a rejeté. Vide : valeur par défaut du Studio (`FROM_START`). |
| **Plafonds par rôle** | Ajoutez une ligne par rôle initiateur. Renseignez `maxPerType` (par type d’acte) et/ou `maxPerInitiator` (par initiateur) ; laissez vide si la limite n’est pas voulue. Les plafonds se cumulent avec les limites générales. Corbeille : supprime la ligne. |

Les paramètres avancés inconnus du Studio ne sont pas éditables ici. Quand ils existent dans la définition chargée, le Studio les conserve et affiche leurs clés sous **Paramètres avancés conservés**.

### Variables

Cliquez **+ Variable**. **Clé** est le nom technique utilisé par les expressions et les données requises ; chaque clé doit être unique. **Type** accepte `string` (texte), `number` (nombre), `boolean` (vrai/faux) ou `date`. **requis** déclare la variable obligatoire à la saisie selon le flux de dépôt. L’icône de suppression retire la variable : vérifiez d’abord ses usages dans les conditions, les données requises et le document.

La liste est aussi la liste blanche des variables accessibles à SpEL. Toute variable utilisée dans une condition doit d’abord être déclarée ici.

### Points d’entrée

Cliquez **+ Entrée** pour autoriser un rôle à démarrer à une étape donnée.

- **Rôle** : rôle métier du demandeur (ex. `CITOYEN`, `AGENT_BUREAU`). Il doit correspondre à la sécurité et aux rôles de l’étape ; `ADMIN` n’est pas un rôle d’initiation métier.
- **Étape de départ** : START est toujours admissible ; TASK doit être explicitement déclarée comme entrée ; END est refusée.
- **Condition SpEL (facultative)** : règle d’éligibilité évaluée avec les variables au moment du démarrage. Faux entraîne un refus ; variable nécessaire absente entraîne un message de donnée manquante.
- **Corbeille** : supprime l’entrée.

Sans point d’entrée, le moteur retombe sur la première étape START et vérifie ses propriétaires. Un seul point d’entrée éligible est sélectionné automatiquement ; si plusieurs sont éligibles, le client doit choisir explicitement.

## 5. Document final, numérotation, cachet et QR code

Ces champs sont facultatifs, à configurer si le workflow produit un document. Le format YAML `document` propose plus de paramètres que le formulaire visuel.

| Champ | Explication |
|---|---|
| **Identifiant du modèle DOCX** | UUID d’un modèle DOCX déjà importé dans l’administration. Le modèle fournit la mise en page et les emplacements à renseigner. |
| **Masque de numérotation** | Format du numéro, ex. `ACTE-{YYYY}-{DIRECTION}-{SEQ:4}` : année, direction, compteur sur quatre chiffres. Variables reconnues : `{YYYY}`, `{DIRECTION}`, `{BUREAU}` et `{SEQ:N}`. Pour attribuer un numéro, ajoutez `ASSIGN_NUMBER` à une transition. |
| **Périmètre de numérotation** | Code fixe séparant les séquences, ex. `DGFP`. Il remplace la direction comme périmètre de séquence lorsqu’il est renseigné. |
| **Activer le cachet** | Ajoute un cachet au PDF produit. |
| **Clé image du cachet** | Clé d’image configurée côté serveur. Vide : image par défaut si disponible. |
| **Position du cachet** | `top-left`, `top-right`, `bottom-left`, `bottom-right` ; défaut `bottom-right`. |
| **Étape de cachet** | Étape qui déclenche l’apposition ; vide signifie END. |
| **Activer la vérification publique par QR code** | Ajoute un code unique et un QR pointant vers la vérification publique. Nécessite la génération du document. |
| **Position du QR code** | Un des quatre coins de la page ; défaut `bottom-right`. |

Le mapping DOCX (`fieldMapping`) et certains paramètres de document ne sont pas éditables dans le panneau actuel. Consultez le schéma YAML v2 ou faites évoluer le Studio pour les configurer. Les valeurs inconnues du bloc `document` d’un workflow existant sont conservées par le modèle chargé, mais non présentées comme champs dédiés.

## 6. Conditions SpEL

Utilisées pour les routes, les points d’entrée et les périmètres dynamiques. Forme canonique : `#variables['cle']`. Exemples courts : `#variables['accord'] == true`, `#variables['natureActe'] == 'NOMINATION'`, `#variables['montant'] >= 1000000`.

Sont autorisés : littéraux, `#variables` et ses accès par clé, comparaisons (`==`, `!=`, `<`, `<=`, `>`, `>=`), logique (`and`, `or`, `!`), ternaire et Elvis. Sont refusés : variables non déclarées, identifiants nus, appels de méthode, `T(...)`, `new`, affectation, accès `.class`, sélection/projection de collections et `matches`. Longueur maximale 500 caractères et profondeur 10. Toute erreur d’évaluation bloque l’action.

## 7. Import et validation

1. Renseignez la **Clé du circuit** et le **Libellé** en haut.
2. Ajoutez les étapes, sélectionnez chaque boîte pour régler ses champs, puis sélectionnez chaque flèche pour régler l’action et ses routes.
3. Sans sélection, configurez les limites, variables, points d’entrée et options document nécessaires.
4. Corrigez les erreurs rouges : exemples courants, clé/libellé vides, START ou END absent, clé d’étape doublée, action vide, source/cible inconnue, rôle `ADMIN`, variable non déclarée ou `RESPONSABLE_TRAITEMENT` sans `setsHandler`.
5. Relisez **Voir le YAML** ou téléchargez-le avec **Exporter YAML**.
6. Cliquez **Importer le circuit**, vérifiez la confirmation puis cliquez **Confirmer l’import**. L’API contrôle aussi le schéma, les champs inconnus, les droits et les contraintes métier.

L’import exige un administrateur déclaré dans `auth.admin.subjects`. Une nouvelle version ne remplace pas les définitions déjà utilisées par les dossiers en cours : ceux-ci conservent leur version. Un contenu identique est réimporté sans créer de version supplémentaire.

> Le Studio est un éditeur visuel du format YAML v2, mais il ne couvre pas encore chaque paramètre avancé. Pour la liste exhaustive du format et les cas non exposés par l’interface, voir [yaml-format-schema-v2.md](yaml-format-schema-v2.md).
