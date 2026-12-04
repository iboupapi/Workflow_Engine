# Dossier d'évaluation — Sprint 9 / Jalon C

**Objet :** éléments de recette et démonstration du moteur de workflow pour Girafe v2 et E-services.  
**Périmètre :** définitions YAML livrées dans `src/main/resources/workflows/`, exécution Java, persistance PostgreSQL, génération documentaire et tests Maven.  
**Référence de comparaison :** 433 tests annoncés au Sprint 0. Ce chiffre historique n'est pas assimilé à la même liste de tests qu'au Sprint 9.

## 1. Résumé exécutif et architecture générale

Le moteur sépare les règles de parcours configurables du code d'exécution générique. Les workflows décrivent les étapes, points d'entrée, rôles, variables, conditions, transitions, contrôles de saisie, effets et paramètres documentaires. Le chargeur YAML valide et persiste les définitions versionnées; le moteur Java choisit les transitions applicables, contrôle les acteurs et exécute leurs effets dans le contexte transactionnel. PostgreSQL conserve définitions, dossiers, historique, demandes et documents émis.

Girafe v2 couvre le circuit administratif depuis l'agent de bureau jusqu'à `OFFICIEL_VALIDE`. Le chemin du S-Visa est conditionné par `circuit` (`COURT`, `LONG`, `PLUS_LONG`). La dernière transition attribue le numéro officiel, génère un PDF, applique le cachet configuré et crée un code de vérification.

E-services expose le catalogue et le dépôt des demandes, puis orchestre l'instruction par rôles. L'action `LETTRE` crée un workflow enfant `PROJET_LETTRE`; la délivrance de la lettre génère son PDF et clôt le parent. Un endpoint public permet de vérifier le document au moyen du code associé au QR.

Les tests E2E chargent les vrais fichiers YAML v2. Ils isolent les définitions par test pour E-services et utilisent PostgreSQL avec les migrations du profil de test. Les appels métier simulés utilisent les services Spring; la vérification publique passe par MockMvc.

## 2. Matrice de couverture des règles réelles

Les statuts de cette matrice sont strictement limités à `Couverte par configuration` et `A exigé du code`. Le premier signifie que la règle métier est exprimée dans une définition ou un référentiel de configuration. Le second signale un mécanisme que le YAML déclare mais dont l'exécution dépend d'un composant Java, ou une règle portée par l'API et le modèle générique plutôt que par une expression YAML.

### 2.1 Girafe v2

| Règle métier | Mise en œuvre constatée | Statut | Justification / écart |
|---|---|---|---|
| Entrée au bureau, au chef de bureau ou au chef de division | `entryPoints` | Couverte par configuration | Les trois rôles et étapes initiales sont déclarés dans le YAML. |
| Limite d'un dossier actif par initiateur `AGENT_BUREAU` | `settings.activeInstanceLimits` | A exigé du code | Le seuil est déclaratif, mais son contrôle et son verrouillage concurrents sont exécutés par le service d'exécution et la base. |
| Données d'acte (`circuit`, `natureActe`) | `variables` et données obligatoires de l'étape d'initiation | Couverte par configuration | Le type et les exigences de saisie sont déclarés. |
| Validation agent → chef bureau → chef division → S-Visa | Transitions `VALIDER` | Couverte par configuration | Le graphe et ses responsables sont entièrement décrits dans le YAML. |
| Aiguillage S-Visa court vers DGFP | Condition sur `circuit == COURT` | Couverte par configuration | La condition SpEL et sa cible sont configurées. |
| Aiguillage long via DS puis DPB | Condition `LONG`, puis transitions DS/DPB | Couverte par configuration | La sélection et la séquence sont déclarées. |
| Aiguillage très long via DPR, DS puis DPB | Condition `PLUS_LONG`, puis transitions | Couverte par configuration | La sélection et la séquence sont déclarées. |
| Visa final DGFP → SG cabinet → Ministre → SGG → Numéroteur | Transitions `VALIDER` | Couverte par configuration | L'ordre et les étapes sont déclarés. |
| Contrôle du rôle propriétaire de chaque étape | `steps[].owners` | A exigé du code | Le YAML fournit les rôles; l'autorisation effective est appliquée par le moteur Java et sa politique d'identité. |
| Rejet du S-Visa vers le chef de division | Transition `REJETER` | Couverte par configuration | La cible de reprise est configurée. |
| Rejets des autres niveaux vers l'initiateur | Transitions `REJETER` vers `INITIATEUR` | A exigé du code | Le YAML déclare le marqueur symbolique; la résolution vers l'étape et l'identité de l'initiateur relève du moteur. |
| Attribution automatique du numéro à la validation finale | Effet `ASSIGN_NUMBER`, modèle `numberPattern` / `numberScope` | A exigé du code | Le motif est paramétré, mais séquence atomique et substitution du numéro sont exécutées en Java. |
| Génération PDF en fin de circuit | Effet `GENERATE_DOCUMENT`, mapping des champs | A exigé du code | Le choix des paramètres est configurable; le rendu, stockage, empreinte et persistance sont des services Java. |
| Cachet du PDF | `document.stamp` (`enabled`, image, position, étape) | A exigé du code | Le YAML active le cachet et choisit son image/placement; `PdfStampService` l'incruste dans le PDF. |
| Code et QR de vérification | `document.verification` | A exigé du code | Le paramètre est déclaré; génération du code, encodage QR et endpoint de contrôle sont des adaptateurs Java. |
| Historique des actions et des étapes | Transitions déclarées | A exigé du code | Les règles de transition sont en YAML; l'écriture append-only, les horodatages et les empreintes sont fournis par le moteur et PostgreSQL. |

**Écart résiduel à faire confirmer à la recette :** `templateId` reste nul dans le YAML fourni. Le rendu observé utilise le PDF intégré. Le cachet activé dans Girafe utilise `stamps/stamp-test.png`, qui est un visuel de démonstration; il doit être remplacé par le cachet institutionnel validé avant une mise en production.

### 2.2 E-services et projet de lettre

| Règle métier | Mise en œuvre constatée | Statut | Justification / écart |
|---|---|---|---|
| Catalogue des démarches visibles et triées | Référentiel `RequestType` publié | A exigé du code | Le statut et les données sont configurés en base; filtrage, tri et endpoint catalogue sont implémentés dans le service Java. |
| Formulaire publié associé au circuit | Version de type, schéma JSON et définition liée | A exigé du code | Les métadonnées sont configurables; versionnement, publication et sélection de version sont des services Java. |
| Validation de la saisie et dépôt du dossier | Schéma JSON de formulaire et mapping de champs | A exigé du code | Le schéma est configurable; validation, transaction de dépôt et création du dossier sont génériques en Java. |
| Entrée citoyenne et soumission | `entryPoints` et transition `SOUMETTRE` de `DEPOT_CITOYEN` à `CHEF_DIVISION` | Couverte par configuration | La route de workflow est déclarée. |
| Imputation du chef de division à un agent | Transition `IMPUTER`, variable `assignee` | Couverte par configuration | L'action, la cible et la variable de routage sont configurées. |
| Traitement par l'agent puis retour chef | `VALIDER` avec `setsHandler: true` | A exigé du code | Le YAML indique le retour et la mémorisation; l'affectation du responsable est exécutée en Java. |
| Orientation conditionnelle selon présence de `assignee` | Deux transitions conditionnelles vers DLEC | Couverte par configuration | Les expressions et les cibles sont dans le YAML. |
| Circuit chef → DLEC → DGFP → SG | Transitions `VALIDER` | Couverte par configuration | Le graphe et les rôles propriétaires sont configurés. |
| Création du projet de lettre sur `LETTRE` | Effet `CREER_ENFANT` vers `PROJET_LETTRE` | A exigé du code | Le workflow enfant est sélectionné en YAML; création, lien parent-enfant et atomicité sont implémentés en Java. |
| Parcours des stations 1 à 5 | Transitions `VALIDER` de `projet-lettre-workflow.yaml` | Couverte par configuration | Les étapes et leur ordre sont déclarés. |
| Rejet d'une station vers la précédente ou vers l'initiateur | Transitions `REJETER` et marqueur `INITIATEUR` | A exigé du code | Les cibles sont configurées; résolution du marqueur, historisation et mise à jour sont des fonctions du moteur. |
| Numérotation et génération de la lettre | Effets sur la transition de délivrance, configuration `document` | A exigé du code | Séquence de numérotation et production PDF sont des services Java. |
| Délivrance de la lettre et statut `DELIVRE` | Étape terminale et statut de workflow | A exigé du code | L'étape terminale est configurée; la conversion en statut métier est exécutée par le moteur. |
| Clôture du dossier parent après délivrance | Effet `CLOTURE_PARENT` | A exigé du code | Le lien enfant-parent et l'effet transactionnel sont gérés en Java. |
| Rejet interne vers le responsable du traitement | Transitions `REJET` avec effet `RECORD_REJECT` | A exigé du code | Les actions et effets sont déclarés; événement, motif et historique sont enregistrés en Java. |
| Rejet usager pour correction | Transitions `REJET_USAGER` vers `INITIATEUR` | A exigé du code | La reprise du dossier et le retour au citoyen sont traités par le moteur. |
| Passage en commission sans changement de station | Transition `COMMISSION` sur DGFP avec `RECORD_COMMISSION` | A exigé du code | La règle est configurée; la persistance de l'événement est exécutée en Java. |
| Vérification publique par QR | `document.verification` du workflow lettre et `/api/public/verify/{code}` | A exigé du code | L'activation est configurée; génération du code, QR et réponse publique sont des composants Java. |
| Protection des données de vérification publique | Réponse limitée aux métadonnées publiques | A exigé du code | Le filtrage des données exposées et l'accès public en lecture seule sont définis dans le contrôleur. |

Les libellés et confirmations d'action présents dans les blocs `ui` guident l'interface; ils ne remplacent pas les contrôles d'autorisation serveur. La matrice décrit les workflows v2 livrés, et non des règles légales non fournies dans le dépôt.

## 3. Résultats des tests de non-régression et scénarios E2E

### 3.1 Scénarios E2E

| Parcours | Résultat | Contrôles principaux |
|---|---|---|
| Girafe v2 | Réussi | Initiation bureau, circuit court complet, `OFFICIEL_VALIDE`, statut `COMPLETED`, numéro `ACTE-…`, PDF non vide, empreinte SHA-256, cachet et code de vérification. Les autres tests de la classe couvrent les circuits long/très long, les rejets et les points d'entrée alternatifs. |
| E-services v2 | Réussi | Catalogue et formulaire publiés, dépôt `SUBMITTED`, imputation, instruction, création `LETTRE`, stations 1 à 5, `DELIVRE`, PDF numéroté, parent `CLOTURE`, vérification de code en base et réponse HTTP publique `VALID`. Les tests complémentaires couvrent les rejets, retours usager, commission et historique. |

Commandes exécutées pendant le Sprint 9 :

```powershell
.\mvnw.cmd test '-Dtest=*EndToEndTest'
.\mvnw.cmd test
```

### 3.2 Bilan consolidé

| Indicateur | Résultat |
|---|---:|
| Tests Maven exécutés | 484 |
| Réussis | 483 |
| Échecs | 0 |
| Erreurs | 0 |
| Ignorés | 1 |
| Tests E2E Girafe / E-services | 14 / 14 réussis |
| Tests initiaux annoncés au Sprint 0 | 433 |
| Évolution du nombre de tests | +51 par rapport aux 433 tests annoncés au Sprint 0 (+11,8 %) |
| Couverture JaCoCo — instructions | 87,4 % (16 463 / 18 838) |
| Couverture JaCoCo — lignes | 88,0 % (3 537 / 4 019) |
| Couverture JaCoCo — branches | 70,6 % (1 598 / 2 264) |

Le décompte Surefire inclut le test ignoré. Les 433 tests du Sprint 0 constituent un repère; sans inventaire du lot initial, le delta de 51 ne prouve pas à lui seul que chacun des tests d'origine est inchangé. Les résultats proviennent de `target/surefire-reports/`. Le rapport HTML JaCoCo a été généré après `mvn test` par `mvn jacoco:report` et se trouve dans `target/site/jacoco/index.html`.

## 4. Limites identifiées, risques et besoins pour une troisième application

- Le cachet Girafe activé ici est un visuel de fixture. La recette doit fournir et approuver le fichier de cachet officiel, puis configurer son emplacement sécurisé.
- Les YAML de démonstration laissent `templateId` nul. La personnalisation DOCX du document n'est donc pas démontrée par ces parcours; le PDF intégré prouve le flux de génération, le numéro et l'empreinte.
- Le catalogue E-services est alimenté par des types/versionnements en base. Le test E2E crée un type publié isolé et valide la chaîne métier en mémoire de test; il n'utilise pas un catalogue métier de production.
- Le flux est vérifié sur la base et l'environnement local de test. La disponibilité et la configuration d'un fournisseur d'identité, du scanner antivirus, du stockage de pièces jointes, des sauvegardes et de la supervision restent à valider sur la plateforme de recette.
- La comparaison Sprint 0 → Sprint 9 doit être complétée par l'identification des tests de référence, pas uniquement par la différence de décompte.
- Pour une troisième application, il faudra cartographier ses acteurs, statuts, données requises, embranchements, règles de rejet, événements, exigences documentaires, volumes et contraintes d'identité. Les écarts qui ne se décrivent pas avec les primitives YAML actuelles nécessiteront un effet/adaptateur Java générique, documenté et couvert par test; aucune règle spécifique ne doit être présumée avant cette analyse.

## 5. Procédure pas à pas de démonstration

### 5.1 Préparation

1. Installer Java 21 et rendre PostgreSQL disponible sur l'URL et la base de test configurées dans `src/test/resources/application.yml`.
2. Fournir les secrets de connexion `SPRING_DATASOURCE_PASSWORD` et `FLYWAY_OWNER_PASSWORD` selon la configuration locale. Les migrations de test doivent s'appliquer avec le profil `migrate`.
3. Depuis la racine du projet, exécuter les E2E :

   ```powershell
   .\mvnw.cmd test '-Dtest=*EndToEndTest'
   ```

4. Pour rejouer l'ensemble de la recette automatisée, exécuter `.\mvnw.cmd test`.

### 5.2 Démonstration Girafe v2

1. Charger `src/main/resources/workflows/girafe-workflow-v2.yaml` dans l'administration du moteur ou laisser `GirafeEndToEndTest` le charger.
2. Démarrer un dossier avec le rôle `AGENT_BUREAU` et les variables `circuit=COURT`, `natureActe=AVANCEMENT_GRADE`.
3. Exécuter `VALIDER` dans l'ordre : `AGENT_BUREAU`, `CHEF_BUREAU`, `CHEF_DIVISION`, `S_VISA`, `DGFP`, `SG_CABINET`, `MINISTRE`, `SGG`, `NUMEROTEUR`.
4. Constater l'étape `OFFICIEL_VALIDE` et le statut `COMPLETED`.
5. Consulter le document final lié au dossier : vérifier le numéro `ACTE-…`, le type `application/pdf`, sa taille, son empreinte SHA-256 et le code de vérification. Le YAML utilise le cachet de démonstration `stamp-test.png`.
6. Vérifier le code par `GET /api/public/verify/{code}` et contrôler la réponse `status=VALID` ainsi que le numéro du document.
7. Pour illustrer les embranchements, relancer la classe E2E ou démarrer deux dossiers avec `circuit=LONG` et `circuit=PLUS_LONG`; ils passent respectivement par DS/DPB et DPR/DS/DPB.

### 5.3 Démonstration E-services

1. Charger `eservice-workflow-v2.yaml` et `projet-lettre-workflow.yaml`.
2. Publier un type de demande lié au circuit E-services et à un schéma de formulaire. La classe `EServicesEndToEndTest` crée un type publié isolé pour garantir un parcours reproductible.
3. Consulter le catalogue publié (`GET /api/request-types`) et le formulaire du type (`GET /api/request-types/{typeKey}/form`).
4. Déposer la saisie validée (`POST /api/requests/submit`) puis relever l'identifiant de dossier créé en `DEPOT_CITOYEN`, statut de soumission `SUBMITTED`.
5. Soumettre le dossier vers `CHEF_DIVISION`, l'imputer à `AGENT_TRAITEMENT`, faire traiter puis valider successivement par le chef, DLEC, DGFP et SG.
6. Au SG, exécuter `LETTRE`. Vérifier la création du workflow enfant `PROJET_LETTRE` et son rattachement au parent.
7. Faire progresser `STATION_1` à `STATION_5`; à `STATION_1`, fournir `stationType=STANDARD`. À `STATION_5`, exécuter la délivrance.
8. Vérifier le statut enfant `DELIVRE`, le PDF et son numéro `LETTRE-…`, puis le statut parent `CLOTURE`.
9. Scanner le QR ou appeler `GET /api/public/verify/{code}` et vérifier le statut `VALID` sans exposition des données personnelles.

### 5.4 Rapport de tests

Après exécution complète, consulter `target/surefire-reports/` pour les décomptes par classe. Pour régénérer la couverture, exécuter `mvn jacoco:report`, puis consulter `target/site/jacoco/index.html`.
