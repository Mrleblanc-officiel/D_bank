# DAOBANK — Journal des décisions techniques (`DECISIONS-TECHNIQUE.md`)

Ce document recense et justifie les décisions d'architecture et d'implémentation prises sur le dépôt DAOBANK.

---

## DT-01 — Maintien de `DB_CLOSE_DELAY=-1` sur la base H2 fichier embarquée
- **Contexte :** `BankService` ouvre et referme une connexion JDBC via `DriverManager.getConnection(...)` à chaque opération, sans pool de connexions.
- **Problème observé :** par défaut en mode embarqué (`jdbc:h2:file:./data/daobank`), H2 ferme complètement la base dès que la dernière connexion active se ferme. Chaque appel `GetBalance` rouvrait donc le fichier `.mv.db`, portant la latence moyenne à ~227 ms (soit ~4,4 appels/s).
- **Décision :** conserver `jdbc:h2:file:./data/daobank;DB_CLOSE_DELAY=-1` dans `Database.java`.
- **Conséquence :** la base reste ouverte en mémoire tant que le processus `BankServer` tourne (latence ramenée entre ~0,4 ms et ~1,8 ms en local) et H2 la ferme proprement à l'extinction de la JVM.

## DT-02 — Non-versionnement des résultats bruts CSV et conservation de l'historique Git existant
- **Décision :** ignorer `benchmark-results/`, `benchmark-results-archives-avant-correction/` et les fichiers de verrouillage `.~lock.*#` dans `.gitignore`, tout en conservant tous les fichiers existants sur le disque local. Ne pas réécrire l'historique Git pour purger l'ancien fichier `data/daobank.mv.db` des premiers commits.
- **Justification :**
  1. Les campagnes locales génèrent des milliers de lignes dépendantes de la machine ; seuls les tableaux synthétiques retenus pour le rapport final ont vocation à être documentés (Phase 7).
  2. La base historique ne contenait que des comptes fictifs (`demo` / `demo2`) avec empreintes PBKDF2-SHA256 (600 000 itérations). Une réécriture d'historique (`git filter-repo` / `push --force`) serait destructive et casserait les clones des autres membres du groupe sans gain de sécurité réel.

## DT-03 — Saisie masquée du mot de passe pour le benchmark
- **Contexte :** passer le mot de passe en argument positionnel l'exposait dans l'historique du shell, dans la liste des processus (`ps aux`) et dans les captures d'écran de terminal.
- **Décision :** la syntaxe principale `GrpcBenchmark <hote> <identifiant> <scenario> [options]` demande désormais le mot de passe en saisie masquée (`Console.readPassword`). Pour les exécutions sans terminal interactif (ex. lancement depuis un IDE), la variable d'environnement `DAOBANK_BENCH_PASSWORD` ou la lecture sur l'entrée standard sert de repli. Le mot de passe est stocké dans un `char[]` immédiatement effacé (`Arrays.fill(..., '\0')`) après l'appel `Login`, et n'est jamais écrit dans les CSV ni dans les métadonnées. L'ancienne syntaxe à 4/5 arguments reste acceptée par rétrocompatibilité avec un avertissement explicite.

## DT-04 — Conventions statistiques (`BenchmarkStats`) et tests unitaires JUnit 5 dès la Phase 1
- **Décision :** introduire JUnit 5 (`5.10.2`) et `maven-surefire-plugin` (`3.5.4`) dès la Phase 1 et isoler les formules dans `BenchmarkStats` :
  - Médiane exacte pour tout effectif `n >= 1` (pair comme impair).
  - Percentile 95 (`p95`) par la méthode du rang le plus proche (*nearest-rank*) : `ceil(0,95 * n) - 1`, sans interpolation artificielle entre deux appels réseau distincts.
  - Écart-type d'échantillon corrigé de Bessel (`n - 1`) et coefficient de variation (`CV %`), appliqués à la fois aux appels d'une série et aux moyennes des séries entre elles.
- **Justification :** garantit l'exactitude mathématique avant la migration de ces classes vers `benchmark-core` en Phase 2.

## DT-05 — Écriture progressive et suivi de l'état de campagne (`CampaignWriter`)
- **Décision :** créer `samples-<id>.csv`, `summary-<id>.csv` et `metadata-<id>.properties` dès le début de la campagne (`status=EN_COURS`), effectuer un `flush()` après chaque série terminée, et enregistrer un crochet d'arrêt JVM (*shutdown hook*) passant automatiquement le statut à `INTERROMPUE` si le processus reçoit `SIGINT` (Ctrl+C) ou `SIGTERM`. En cas d'exception réseau gRPC, le statut passe à `ERREUR` avec le code gRPC exact et le nombre de séries validées.
- **Justification :** aucune série achevée n'est perdue lors d'un incident réseau Wi-Fi ou d'un arrêt manuel, et un fichier incomplet ne peut plus être confondu avec une campagne complète.

## DT-06 — Instrumentation JIT/GC et interprétation honnête de la dérive inter-séries
- **Décision :** ne pas augmenter arbitrairement l'échauffement au-delà de 3 000 appels par série ; enregistrer plutôt dans chaque série les deltas `CompilationMXBean` (temps de compilation JIT client) et `GarbageCollectorMXBean` (nombre et durée des GC), ainsi que l'attribut déclaratif `--server-state` (`froid` / `chaud`), sans modifier `bank.proto` en Phase 1.
- **Justification :** les mesures démontrent que la baisse de latence entre la série 1 et la série 5 provient principalement de la compilation JIT progressive (côté client et côté serveur). Documenter et mesurer ce phénomène est scientifiquement plus rigoureux pour le rapport de TP que de chercher à le dissimuler.
