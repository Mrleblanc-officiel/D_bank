# DAOBANK — DOCUMENT DE REPRISE ET DE PILOTAGE TECHNIQUE
## Instructions destinées à Google Antigravity IDE

**Projet :** DAOBANK  
**Domaine :** Génie logiciel — Architecture distribuée — Java — gRPC — JavaFX  
**Environnement :** Ubuntu / Windows  
**Langue de l'application :** Français  
**Version Java de référence :** JDK 21  
**Gestion de projet :** Maven multi-modules et Git

---

# 1. CONTEXTE GÉNÉRAL DU TP

Le projet DAOBANK est une application bancaire pédagogique développée dans le cadre d'un travail pratique portant sur les architectures distribuées et la communication entre applications.

L'objectif est de mettre en place un système bancaire dans lequel un serveur expose des opérations à plusieurs clients grâce à gRPC.

Le projet doit permettre de comprendre et de mettre en pratique :

- La communication entre processus et machines.
- L'architecture client-serveur.
- La définition de contrats de communication avec Protocol Buffers.
- Les appels de procédures distantes avec gRPC.
- La gestion des comptes et des transactions bancaires.
- La persistance des données.
- L'authentification et la sécurisation des opérations.
- Les communications réseau entre Ubuntu et Windows.
- La mesure et la comparaison des performances d'une communication distribuée.
- La conception d'interfaces graphiques utilisables.

**Attention :** le code existant et le sujet officiel du TP constituent les références prioritaires. Ne pas inventer des exigences académiques absentes du sujet. Si celui-ci n'est pas présent dans le dépôt, le signaler.

# 2. OBJECTIFS DU TP

Le travail doit couvrir les objectifs suivants.

## 2.1. Architecture distribuée

Mettre en place une architecture dans laquelle :

- Un serveur bancaire centralise les opérations.
- Plusieurs clients peuvent se connecter au serveur.
- Les clients communiquent avec le serveur à travers gRPC.
- Le serveur contrôle les opérations et accède à la base de données.
- Les clients peuvent fonctionner sur des machines différentes.

## 2.2. Communication gRPC

Utiliser Protocol Buffers pour définir les messages et les services.

Implémenter les opérations nécessaires à la gestion bancaire, notamment :

- Authentification.
- Consultation du solde.
- Consultation de l'historique.
- Dépôt.
- Retrait.
- Virement.
- Liste des comptes.

Les opérations doivent respecter les contrats définis dans `bank.proto`.

## 2.3. Gestion des données

Utiliser une base de données H2 pour conserver :

- Les utilisateurs.
- Les comptes.
- Les soldes.
- Les transactions.
- Les informations nécessaires à l'authentification.

Les opérations financières doivent être transactionnelles et cohérentes.

## 2.4. Interface graphique

Fournir une interface JavaFX permettant à l'utilisateur de :

- Se connecter.
- Consulter ses comptes.
- Consulter ses soldes.
- Effectuer des opérations bancaires.
- Consulter son historique.
- Comprendre les résultats des opérations.

## 2.5. Déploiement multiplateforme

Permettre l'exécution du serveur et du client sur Ubuntu et Windows.

Les scénarios à tester comprennent :

1. Serveur Ubuntu et client Ubuntu.
2. Serveur Windows et client Windows.
3. Serveur Windows et client Ubuntu à travers le réseau Wi-Fi.

## 2.6. Mesure des performances

Mesurer les performances des communications gRPC.

Le benchmark doit permettre de mesurer :

- La latence moyenne.
- La médiane.
- Le percentile 95 (p95).
- Le temps minimal.
- Le temps maximal.
- Le nombre d'appels par seconde.
- La variation des performances entre plusieurs séries.

Les mesures doivent être reproductibles et comparables.

# 3. ÉTAT ACTUEL DU PROJET

Le dépôt fourni contient déjà une application fonctionnelle organisée en trois modules Maven.

## 3.1. Modules existants

### `bank-proto`

Contient les contrats Protocol Buffers et la génération des classes gRPC.

Fichier principal :

`bank-proto/src/main/proto/bank.proto`

Le contrat contient déjà les opérations bancaires, notamment un RPC `GetHistory` qui utilise un flux serveur.

### `bank-server`

Contient le serveur bancaire et sa logique métier.

Principaux fichiers :

- `BankServer.java`
- `Database.java`
- `SeedDemoData.java`
- `BankGrpcService.java`
- `BankService.java`
- `GrpcBenchmark.java`

La persistance utilise H2.

Le serveur expose les opérations bancaires à travers gRPC.

### `bank-client`

Contient l'application cliente JavaFX.

Principaux éléments :

- `BankGrpcClient.java`
- `DashboardController.java`
- Les contrôleurs JavaFX.
- Les fichiers FXML.
- Les feuilles de style CSS.

L'application permet de consulter et de gérer les comptes à travers le serveur.

## 3.2. Fonctionnalités déjà réalisées

À conserver et à vérifier avant toute modification :

- Architecture Maven multi-modules.
- Communication gRPC.
- Contrats Protocol Buffers.
- Serveur bancaire.
- Client JavaFX.
- Authentification.
- Consultation du solde.
- Dépôt.
- Retrait.
- Virement.
- Historique des transactions.
- Persistance H2.
- Données de démonstration.
- Interface bancaire avec tableau de bord.
- Benchmark gRPC initial.
- Production de fichiers CSV de résultats.

Le transfert bancaire possède déjà une logique transactionnelle : verrouillage des comptes, vérification des fonds, mise à jour des deux soldes et création des mouvements associés.

**Ne pas réécrire cette logique sans avoir identifié un défaut précis.**

## 3.3. Configuration déjà corrigée

Le fichier `Database.java` contient désormais une URL H2 utilisant :

`DB_CLOSE_DELAY=-1`

Cette option permet de conserver la base en mémoire ouverte tant que la JVM fonctionne lorsque le mode mémoire est utilisé. Dans le cas actuel, l'URL utilise une base fichier ; vérifier précisément le comportement et ne pas modifier cette configuration sans raison.

## 3.4. État Git

L'archive source fournie contenait des modifications locales non encore validées dans Git, notamment autour :

- Du benchmark.
- De la configuration de la base.
- Des résultats de benchmark.
- De la documentation du benchmark.

Avant toute modification :

1. Examiner `git status`.
2. Examiner les différences avec `git diff`.
3. Identifier les fichiers suivis et non suivis.
4. Préserver les modifications existantes.
5. Ne jamais effectuer de reset, checkout destructif ou nettoyage automatique susceptible de supprimer le travail existant.

Ne pas supposer que les modifications présentes dans l'archive ont toutes été poussées sur GitHub.

# 4. PROBLÈMES ET AMÉLIORATIONS IDENTIFIÉS

## 4.1. Benchmark actuel

Le benchmark existe déjà dans :

`bank-server/src/main/java/com/banque/benchmark/GrpcBenchmark.java`

Il mesure actuellement les appels unary `GetBalance`.

Configuration observée dans la dernière archive :

- 3 000 appels d'échauffement.
- 1 000 appels mesurés par série.
- 5 séries.
- Compte de test `ACC0001`.
- Appels séquentiels.
- Connexion gRPC établie avant les mesures.
- Calcul de moyenne, médiane, p95, minimum et maximum.
- Export CSV.

Le benchmark mesure la latence de bout en bout côté client pour des appels gRPC séquentiels.

Ce n'est pas un test de charge concurrente.

### Problèmes à corriger

Les résultats précédents montrent une diminution importante de la latence d'une série à l'autre, même avec 3 000 appels d'échauffement.

Il faut donc examiner :

- La stabilité de la JVM.
- L'échauffement du JIT.
- Les effets du cache.
- La charge système.
- La stabilité de la base H2.
- Les variations réseau.
- Les éventuels effets de collecte des déchets mémoire.
- La méthode de calcul des statistiques.

Ne pas augmenter arbitrairement le nombre d'appels d'échauffement pour faire disparaître les variations.

Les résultats doivent être interprétés honnêtement.

Autre problème : la documentation `BENCHMARK-README.md` mentionne encore une configuration de 100 appels d'échauffement alors que le code utilise 3 000.

La documentation et le code doivent être synchronisés.

Enfin, l'enregistrement des résultats doit être fiabilisé : privilégier une écriture progressive des fichiers pour éviter de perdre toute une campagne en cas d'interruption.

## 4.2. Actualisation automatique du compte destinataire

Actuellement, lorsqu'un utilisateur A effectue un virement vers un compte appartenant à B :

- Le serveur exécute correctement le transfert.
- Les soldes sont mis à jour.
- Les mouvements sont enregistrés.
- Le client A peut actualiser ses données.
- Le client B ne reçoit pas automatiquement de notification.

Le RPC `GetHistory` existant est un flux serveur qui se termine après l'envoi de l'historique actuel.

Il ne s'agit donc pas d'un abonnement permanent aux nouveaux événements.

### Objectif

Mettre en place un mécanisme de notification gRPC.

Après un virement validé :

1. Le serveur confirme que la transaction bancaire est terminée.
2. Il publie un événement concernant le compte destinataire.
3. Le client B reçoit la notification.
4. Le client B recharge son solde et son historique depuis le serveur.
5. L'interface JavaFX est actualisée automatiquement.

La notification doit être émise uniquement après le commit de la transaction.

Le serveur ne doit jamais envoyer les informations bancaires d'un autre utilisateur.

Le mécanisme doit gérer :

- L'authentification.
- L'autorisation d'accès au compte.
- La fermeture des flux.
- Les déconnexions.
- La reconnexion.
- La sécurité des abonnements.
- La concurrence entre les événements.

Le contenu de la notification doit servir de signal d'actualisation. Les données bancaires affichées doivent être relues depuis le serveur.

# 5. ARCHITECTURE CIBLE

Conserver un seul dépôt Git et un seul projet Maven multi-modules.

Ajouter deux nouveaux modules.

```text
DAOBANK/
│
├── bank-proto/
│
├── bank-server/
│
├── bank-client/
│
├── benchmark-core/
│
├── benchmark-ui/
│
├── pom.xml
│
├── README.md
│
└── ...
```

## 5.1. `benchmark-core`

Ce module doit contenir toute la logique du moteur de benchmark :

- Connexion gRPC.
- Configuration d'une campagne.
- Gestion des appels.
- Échauffement.
- Chronométrage.
- Calcul des statistiques.
- Gestion des séries.
- Progression d'une campagne.
- Export CSV.
- Lecture et analyse des résultats.
- Gestion des erreurs.
- Métadonnées des campagnes.

Il dépend de `bank-proto` et des bibliothèques nécessaires au client gRPC.

Il ne doit pas dépendre de JavaFX.

Il doit être testable indépendamment de l'interface graphique.

## 5.2. `benchmark-ui`

Ce module constitue une application JavaFX indépendante.

Nom de l'application :

**DAOBANK Benchmark Studio**

Fonctionnalités :

- Tableau de bord.
- Configuration d'une campagne.
- Lancement d'un benchmark.
- Affichage de la progression.
- Analyse des résultats.
- Comparaison de campagnes.
- Import de fichiers CSV.
- Historique.
- Export de rapports.

Il dépend de `benchmark-core`.

Il doit pouvoir être lancé sans démarrer l'application bancaire `bank-client`.

# 6. OBJECTIFS DE DAOBANK BENCHMARK STUDIO

L'interface doit être moderne, professionnelle et intégralement en français.

Elle ne doit pas être une simple collection de tableaux.

## Écran 1 : Tableau de bord

Afficher :

- Nombre de campagnes.
- Nombre total d'appels mesurés.
- Dernière campagne.
- Dernier résultat.
- Statut du moteur.
- Résumé des performances.

## Écran 2 : Configuration du benchmark

Permettre de configurer :

- Adresse IP du serveur.
- Port gRPC.
- Identifiants de connexion.
- Scénario de test.
- Nombre d'appels d'échauffement.
- Nombre d'appels mesurés.
- Nombre de séries.
- Compte de test.
- Répertoire de sortie.

Ajouter une vérification de connexion avant le lancement.

Ne pas afficher les mots de passe en clair et éviter de les stocker dans les fichiers de résultats.

## Écran 3 : Exécution

Afficher :

- État de la campagne.
- Série en cours.
- Nombre d'appels effectués.
- Progression.
- Erreurs éventuelles.
- Temps écoulé.

L'exécution doit se faire hors du thread JavaFX.

Utiliser `Task`, `Service` ou un mécanisme d'exécution adapté.

Ne jamais bloquer l'interface pendant un benchmark.

## Écran 4 : Analyse

Présenter :

- Moyenne.
- Médiane.
- p95.
- Minimum.
- Maximum.
- Appels par seconde.

Graphiques attendus :

- Latence par série.
- Comparaison des scénarios.
- Distribution des latences.
- Évolution des performances.
- Comparaison entre campagnes.

Les graphiques doivent être compréhensibles sans devoir lire toutes les valeurs.

## Écran 5 : Historique

Permettre :

- D'ouvrir une campagne.
- D'importer un CSV.
- De comparer plusieurs campagnes.
- De consulter les métadonnées.
- D'exporter un rapport.

Les résultats doivent rester exploitables même après fermeture de l'application.

# 7. PLAN DE DÉVELOPPEMENT OBLIGATOIRE

Respecter strictement cet ordre.

## PHASE 0 — Audit et sauvegarde

Objectifs :

- Lire le projet entier.
- Lire les POM.
- Examiner les dépendances.
- Comprendre les contrats gRPC.
- Comprendre la base de données.
- Examiner les contrôleurs JavaFX.
- Examiner le benchmark actuel.
- Examiner les résultats CSV.
- Examiner l'état Git.

Livrables :

- Rapport d'audit.
- Liste des fichiers concernés.
- Liste des risques.
- Plan de modification.

Critère de validation :

Aucune modification avant d'avoir compris les dépendances et les fonctionnalités existantes.

## PHASE 1 — Fiabilisation du benchmark existant

Objectifs :

- Vérifier les statistiques.
- Examiner l'échauffement.
- Étudier la dérive des résultats entre séries.
- Fiabiliser l'export CSV.
- Enregistrer les métadonnées.
- Corriger la documentation.
- Séparer les responsabilités si nécessaire.

Métadonnées à enregistrer :

- Date et heure.
- Système d'exploitation client.
- Version Java client.
- Version Java serveur si disponible.
- Adresse et port du serveur.
- Type de scénario.
- Nombre d'appels d'échauffement.
- Nombre d'appels mesurés.
- Nombre de séries.
- Identifiant de compte de test.
- Résultats statistiques.
- Erreurs et interruptions.

Ne pas mélanger des résultats obtenus avec des paramètres différents sans les identifier.

Critère de validation :

Une campagne complète génère des résultats exploitables, cohérents et documentés.

## PHASE 2 — Création de `benchmark-core`

Créer le module et l'ajouter au POM parent.

Définir une architecture propre séparant :

- Configuration.
- Connexion.
- Exécution.
- Mesure.
- Statistiques.
- Export.
- Analyse.

Prévoir des tests unitaires pour les calculs statistiques et les traitements de résultats.

Réutiliser les contrats gRPC existants.

Ne pas dupliquer inutilement les définitions Protocol Buffers.

Critère de validation :

Le module compile et les tests unitaires passent sans dépendre de JavaFX.

## PHASE 3 — Création de `benchmark-ui`

Créer une application JavaFX indépendante.

Développer les écrans dans l'ordre suivant :

1. Structure de navigation.
2. Tableau de bord.
3. Configuration.
4. Exécution.
5. Analyse.
6. Historique.

Créer une identité visuelle cohérente.

Séparer les contrôleurs, services et vues.

Ne pas placer la logique de mesure dans les contrôleurs JavaFX.

Critère de validation :

L'application se lance indépendamment de `bank-client` et peut exécuter une campagne réelle.

## PHASE 4 — Notifications gRPC

Modifier `bank.proto` uniquement après avoir analysé les conventions existantes.

Ajouter un RPC d'abonnement aux événements d'un compte, distinct de `GetHistory`.

Mettre en place :

- Un gestionnaire d'abonnements côté serveur.
- Une publication après commit.
- Une vérification d'identité et de propriété du compte.
- Un nettoyage des abonnements.
- Une gestion des flux annulés.
- Une stratégie de reconnexion côté client.

Côté JavaFX :

- Démarrer l'abonnement après authentification.
- Écouter les événements en arrière-plan.
- Actualiser le compte et l'historique sur le thread JavaFX.
- Fermer l'abonnement à la déconnexion.

Critère de validation :

Lorsqu'A effectue un virement vers B, le solde et l'historique de B sont actualisés sans action manuelle.

Tester également les cas de déconnexion et de reconnexion.

## PHASE 5 — Reproductibilité Windows/Linux

Mettre en place :

- Maven Wrapper.
- Vérification de JDK 21.
- Scripts de compilation.
- Scripts de lancement du serveur.
- Scripts de lancement du client.
- Script de lancement de Benchmark Studio.
- Initialisation des données de démonstration.
- Documentation réseau.

Prévoir des scripts adaptés à Bash et PowerShell.

Vérifier que les chemins relatifs de la base H2 fonctionnent correctement quel que soit le répertoire depuis lequel le programme est lancé.

Ne pas laisser les mots de passe dans les commandes ou les fichiers versionnés.

Critère de validation :

Un autre étudiant peut cloner le dépôt, suivre le README et démarrer les applications sans configuration manuelle dans IntelliJ.

## PHASE 6 — Tests globaux

Effectuer les tests suivants :

### Scénario A

Serveur Ubuntu et client Ubuntu sur la même machine.

### Scénario B

Serveur Windows et client Windows sur la même machine.

### Scénario C

Serveur Windows et client Ubuntu sur le même réseau Wi-Fi.

### Tests fonctionnels

- Connexion.
- Consultation du solde.
- Dépôt.
- Retrait.
- Virement.
- Historique.
- Notifications du destinataire.
- Déconnexion.
- Reconnexion.

### Tests de benchmark

- Vérifier le nombre d'appels.
- Vérifier les temps mesurés.
- Comparer les séries.
- Vérifier les fichiers CSV.
- Comparer les scénarios sans confondre les conditions expérimentales.

Critère de validation :

Les fonctionnalités bancaires et les deux applications sont opérationnelles sur les environnements prévus.

## PHASE 7 — Documentation finale

Mettre à jour :

- README.
- Architecture technique.
- Guide d'installation Ubuntu.
- Guide d'installation Windows.
- Guide de lancement.
- Guide de benchmark.
- Description des RPC.
- Résultats expérimentaux.
- Limites connues.

Documenter les décisions techniques importantes.

# 8. CONTRAINTES TECHNIQUES

Respecter les règles suivantes :

1. Java 21 est la version de référence.
2. Conserver Maven comme système de build.
3. Conserver gRPC et Protocol Buffers.
4. Conserver JavaFX pour les interfaces.
5. Conserver H2 pour la persistance actuelle.
6. Ne pas casser les contrats existants sans justification.
7. Ne pas réécrire une fonctionnalité déjà fonctionnelle sans raison.
8. Ne pas mélanger interface graphique et logique métier.
9. Ne jamais exécuter les appels réseau bloquants sur le thread JavaFX.
10. Ne jamais publier une notification de virement avant le commit.
11. Ne jamais faire confiance au contenu d'une notification pour afficher un solde sans relecture serveur.
12. Ne jamais exposer les données d'un compte à un utilisateur non autorisé.
13. Ne pas committer de secrets, de données bancaires locales ou de résultats accidentels.
14. Préserver les modifications locales déjà présentes dans le dépôt.
15. Ne pas supprimer des fichiers ou des répertoires sans validation explicite.

# 9. MÉTHODE DE TRAVAIL AVEC ANTIGRAVITY

Travailler par lots indépendants.

Pour chaque lot :

1. Présenter le problème.
2. Présenter la solution proposée.
3. Énumérer les fichiers à créer ou modifier.
4. Expliquer les conséquences architecturales.
5. Effectuer les modifications.
6. Lancer les compilations et tests adaptés.
7. Présenter les résultats.
8. Signaler les limites et les risques.
9. Attendre la validation avant de passer au lot suivant.

Ne jamais prétendre qu'un test est réussi s'il n'a pas réellement été exécuté.

Ne pas réaliser plusieurs phases importantes en une seule modification massive.

Ne pas remplacer les fichiers existants intégralement si une modification ciblée suffit.

En cas d'erreur, identifier la cause avant d'appliquer un correctif.

Ne pas contourner les tests pour obtenir une compilation verte.

# 10. PREMIÈRE MISSION À EXÉCUTER

Commencer exclusivement par la PHASE 0 : AUDIT ET SAUVEGARDE.

Ne pas commencer immédiatement à coder.

Examiner le dépôt réel ouvert dans Antigravity.

Produire un rapport contenant :

- La structure exacte des modules.
- Les dépendances Maven.
- Les versions Java et gRPC.
- Les services gRPC existants.
- Les fonctionnalités bancaires réellement présentes.
- Le fonctionnement du transfert.
- Le fonctionnement de l'historique.
- Le fonctionnement du benchmark.
- Les résultats CSV disponibles.
- Les problèmes de cohérence documentaire.
- L'état Git.
- Les modifications locales non commitées.
- Les risques techniques.
- Les fichiers à modifier pour chaque phase.

Ensuite, présenter le plan détaillé de la PHASE 1.

**Attendre l'autorisation avant de modifier le code.**

# 11. OBJECTIF FINAL

À la fin du projet, DAOBANK doit disposer de :

1. Une application bancaire distribuée fonctionnelle.
2. Un serveur gRPC opérationnel.
3. Un client JavaFX opérationnel.
4. Une actualisation automatique du compte destinataire après un virement.
5. Une application indépendante de benchmark : DAOBANK Benchmark Studio.
6. Un moteur de benchmark réutilisable et testable.
7. Des analyses graphiques des performances.
8. Des résultats CSV exploitables.
9. Une exécution reproductible sur Ubuntu et Windows.
10. Une documentation technique complète.

L'objectif n'est pas seulement d'obtenir une application qui fonctionne.

Il faut obtenir un projet cohérent, compréhensible, testable, maintenable et suffisamment documenté pour qu'un autre étudiant puisse le récupérer et l'exécuter.

**Consigne finale : préserver l'existant, auditer avant de modifier, avancer par étapes et valider chaque étape.**
