# DAOBANK — application bancaire distribuée (Java / gRPC)

DAOBANK est un projet pédagogique de modernisation d'une application bancaire. Il met en œuvre une architecture client-serveur Java : le serveur expose des opérations bancaires au moyen de gRPC et le client propose une interface graphique JavaFX.

> **Projet de TP — ne pas utiliser pour gérer de l'argent réel.** La configuration actuelle utilise gRPC sans TLS (`usePlaintext()`), une base H2 locale et une authentification de démonstration. Elle n'est pas adaptée à un déploiement bancaire réel.

## 1. Architecture

Le dépôt est organisé en cinq modules Maven :

```text
banque-grpc/
├── bank-proto/       # Contrat Protocol Buffers partagé
│   └── src/main/proto/bank.proto
├── benchmark-core/   # Moteur de benchmark gRPC réutilisable (sans JavaFX ni H2)
├── benchmark-ui/     # DAOBANK Benchmark Studio (application JavaFX d'analyse indépendante)
├── bank-server/      # Serveur gRPC, règles métier, authentification et H2
├── bank-client/      # Client bancaire JavaFX, contrôleurs, FXML et CSS
├── data/             # Données H2 locales (non versionnées)
├── pom.xml           # Projet Maven parent / agrégateur
└── README.md
```

Flux général :

```text
Client JavaFX  ── gRPC / HTTP/2 ──>  Serveur Java
     │                                  │
     └── FXML + CSS                     ├── Authentification / règles métier
                                        └── JDBC ──> Base H2
```

### Modules

- **`bank-proto`** : contient `bank.proto`. Maven génère les classes Java Protobuf et les stubs gRPC à partir de ce contrat.
- **`bank-server`** : démarre le serveur sur le port TCP `50051`, applique l'intercepteur d'authentification et traite les demandes bancaires.
- **`bank-client`** : application JavaFX. `BankGrpcClient` centralise les appels réseau ; les contrôleurs exécutent les appels bloquants dans des tâches en arrière-plan pour éviter de figer l'interface.

## 2. Fonctionnalités présentes dans le contrat gRPC

Le service `BankService` expose actuellement :

| RPC | Rôle | Type gRPC |
|---|---|---|
| `Login` | Authentifier l'utilisateur et obtenir un jeton | Unary |
| `ListAccounts` | Lister les comptes de l'utilisateur connecté | Unary |
| `GetBalance` | Consulter le solde d'un compte | Unary |
| `Deposit` | Effectuer un dépôt | Unary |
| `Withdraw` | Effectuer un retrait | Unary |
| `Transfer` | Transférer entre deux comptes | Unary |
| `GetHistory` | Recevoir l'historique transaction par transaction | Server streaming (fini) |
| `SubscribeAccountEvents` | Recevoir en temps réel les signaux d'actualisation après commit (notamment lors d'un virement reçu) | Server streaming (continu) |

**Montants :** le contrat transporte les montants en centimes dans des champs `int64`. Exemple : `10000` représente `100,00 FCFA`. Le client utilise `Money` pour convertir les saisies et les affichages sans passer par `double`.

**Streaming :** `GetHistory` est un RPC de type *server streaming*. Le client envoie une seule demande et le serveur peut retourner plusieurs messages `Transaction` successifs.

## 3. Prérequis

- JDK 21 (avec `java` et `javac` disponibles dans le terminal ; vérifié automatiquement par les scripts `scripts/`).
- Maven est **inclus via le Maven Wrapper** (`./mvnw` sous Linux, `.\mvnw.cmd` sous Windows) : aucune installation manuelle de Maven n'est requise.
- Connexion Internet au premier build pour télécharger le wrapper et les dépendances Maven.
- Un environnement graphique pour exécuter JavaFX (`bank-client` et `benchmark-ui`).
- Pour un test sur deux machines : les deux ordinateurs doivent pouvoir communiquer sur le réseau et le port TCP `50051` doit être autorisé sur la machine serveur.

Vérifier les versions :

```bash
java -version
./mvnw -version
```

JavaFX est fourni ici par les dépendances Maven OpenJFX ; il n'est pas nécessaire de l'installer séparément dans le JDK.

## 4. Construction et scripts prêts à l'emploi (Ubuntu & Windows 11)

Depuis la racine `banque-grpc/`, le projet fournit des scripts reproductibles pour **Bash** (`scripts/*.sh`) et **Windows 11** (`scripts/*.cmd` — recommandés car non bloqués par `ExecutionPolicy` — et `scripts/*.ps1`) ainsi que le **Maven Wrapper** :

| Action | Ubuntu (Bash) | Windows 11 (PowerShell / CMD) |
|---|---|---|
| Compiler + tests (`mvnw clean install`) | `./scripts/build.sh` | `.\scripts\build.cmd` |
| Initialiser la base de démo (saisie masquée) | `./scripts/seed-demo.sh` | `.\scripts\seed-demo.cmd` |
| Démarrer le serveur gRPC (`50051`) | `./scripts/start-server.sh` | `.\scripts\start-server.cmd` |
| Démarrer le client JavaFX (local) | `./scripts/start-client.sh` | `.\scripts\start-client.cmd` |
| Démarrer le client vers un serveur distant | `./scripts/start-client.sh <IP_SERVEUR>` | `.\scripts\start-client.cmd -ServerHost <IP_SERVEUR>` |
| Démarrer **DAOBANK Benchmark Studio** | `./scripts/start-benchmark-studio.sh` | `.\scripts\start-benchmark-studio.cmd` |
| Lancer le benchmark CLI (saisie masquée) | `./scripts/run-benchmark-cli.sh <ip> demo <scenario>` | `.\scripts\run-benchmark-cli.cmd <ip> demo <scenario>` |

Pour la procédure complète pas à pas (local + architecture distribuée **Serveur Windows 11 ↔ Client Ubuntu** avec pare-feu et tests réseau), consulter [docs/GUIDE-RESEAU-WINDOWS11-UBUNTU.md](docs/GUIDE-RESEAU-WINDOWS11-UBUNTU.md).

Le module `bank-proto` utilise le plugin Maven Protobuf pour générer les sources Java dans `bank-proto/target/generated-sources/`. Ne modifiez pas manuellement ces fichiers générés : modifiez `bank.proto`, puis relancez `./mvnw clean install`.

## 5. Préparer les données de démonstration

Le serveur utilise une base H2 fichier, configurée par défaut avec `DB_CLOSE_DELAY=-1` (`jdbc:h2:file:<racine>/data/daobank;DB_CLOSE_DELAY=-1`). L'option `DB_CLOSE_DELAY=-1` maintient la base ouverte tant que la JVM du serveur fonctionne (sans elle, H2 refermerait et rouvrirait le fichier sur disque à chaque connexion JDBC, dégradant chaque appel d'environ 225 ms). `Database` détecte automatiquement la racine du dépôt, quel que soit le répertoire courant depuis lequel le programme est lancé (et accepte aussi `DAOBANK_DB_PATH` ou `-Ddaobank.jdbc.url`).

Le projet contient `SeedDemoData`, qui crée les utilisateurs et comptes de démonstration s'ils n'existent pas déjà. **Arrêtez le serveur avant de lancer cette initialisation**, car la base H2 fichier est prévue ici pour être ouverte par un seul processus à la fois.

En ligne de commande (recommandé, saisie masquée) :

```bash
./scripts/seed-demo.sh          # Ubuntu / Bash
.\scripts\seed-demo.cmd         # Windows 11 (PowerShell / CMD)
```

Comptes créés par le seed :

| Utilisateur | Comptes de démonstration |
|---|---|
| `demo` | `ACC0001`, `ACC0003` |
| `demo2` | `ACC0002` |

Les soldes initiaux sont définis dans `SeedDemoData.java`. Si la base existe déjà, le seed conserve les utilisateurs et comptes déjà présents.

## 6. Démarrer le serveur

Sur l'ordinateur qui héberge le serveur :

1. Ouvrir le projet Maven dans IntelliJ IDEA.
2. Vérifier que le JDK du projet est Java 21.
3. Exécuter `com.banque.BankServer` dans le module `bank-server`.
4. Vérifier le message `Serveur gRPC démarré sur le port 50051`.

Le serveur doit rester lancé pendant l'utilisation du client.

Pour vérifier l'écoute du port sous Linux :

```bash
sudo ss -lntp | grep ':50051'
```

Sous Windows PowerShell :

```powershell
Get-NetTCPConnection -LocalPort 50051 -State Listen
```

## 7. Démarrer le client JavaFX

Après le `mvn clean install` initial, depuis la racine du projet :

```bash
mvn -pl bank-client javafx:run
```

Le client utilise par défaut `localhost:50051`. Le serveur doit donc être sur la même machine pour cette configuration par défaut.

### Client et serveur sur deux machines

Sur la machine serveur, relever son adresse IPv4 sur le réseau local.

Linux :

```bash
hostname -I
```

Windows PowerShell :

```powershell
ipconfig
```

Le serveur actuel est créé avec `ServerBuilder.forPort(50051)`, sans adresse d'écoute explicitement limitée à `127.0.0.1`. Autoriser le port entrant TCP `50051` dans le pare-feu de la machine serveur, uniquement sur le réseau de laboratoire de confiance.

Sur la machine cliente, définir l'adresse IP du serveur avant de lancer JavaFX.

Linux :

```bash
# Remplacer par l'adresse IPv4 réelle de l'ordinateur serveur
export BANK_HOST=192.168.1.20
export BANK_PORT=50051
mvn -pl bank-client javafx:run
```

Windows PowerShell :

```powershell
# Remplacer par l'adresse IPv4 réelle de l'ordinateur serveur
$env:BANK_HOST = "192.168.1.20"
$env:BANK_PORT = "50051"
mvn -pl bank-client javafx:run
```

`BANK_HOST` et `BANK_PORT` sont lus par `GrpcConfig`. Ne conservez pas l'adresse d'exemple : utilisez l'adresse réelle de la machine serveur. Si les deux ordinateurs ne sont pas sur le même réseau local, il faut une solution réseau adaptée ; n'exposez pas directement le port gRPC sur Internet.

## 8. Dépannage rapide

| Symptôme | Vérifications |
|---|---|
| `UNAVAILABLE: Connection refused` | Le serveur est-il démarré ? Écoute-t-il sur `50051` ? L'adresse `BANK_HOST` est-elle correcte ? |
| Délai dépassé | Vérifier le réseau, le pare-feu et l'adresse IP serveur. |
| `UNAUTHENTICATED` | Vérifier l'identifiant, le mot de passe et la validité du jeton de session. |
| Classes gRPC introuvables | Depuis la racine, relancer `mvn clean install` et vérifier que `bank-proto` compile. |
| JavaFX ne démarre pas | Vérifier Java 21, l'environnement graphique et les dépendances Maven. |
| Erreur H2 / fichier verrouillé | Arrêter toute autre instance utilisant le même fichier `data/daobank`. |

## 9. Mesure de performance — protocole expérimental

Le sujet officiel du TP demande de mesurer le temps moyen de 1 000 appels sur la même machine puis sur deux machines (et d'appuyer la note de recommandation sur ces mesures).

Le programme dédié `com.banque.benchmark.GrpcBenchmark` (documenté en détail dans `bank-server/src/main/java/com/banque/benchmark/BENCHMARK-README.md`) automatise ce protocole :

1. Utiliser le même JDK 21, la même révision Git, le même contrat `.proto` et le même compte de test (`ACC0001`).
2. Exclure du chronométrage l'ouverture du canal HTTP/2 et l'authentification `Login` (avec saisie masquée du mot de passe).
3. Exécuter par défaut 3 000 appels d'échauffement avant chacune des 5 séries de 1 000 appels `GetBalance` séquentiels.
4. Chronométrer chaque appel avec `System.nanoTime()`, calculer moyenne, médiane, minimum, maximum, p95, écart-type et coefficient de variation, et suivre l'activité JIT/GC de la JVM cliente.
5. Écrire progressivement les résultats à chaque série terminée (`samples-*.csv`, `summary-*.csv` et `metadata-*.properties`) dans `benchmark-results/` afin de ne perdre aucune donnée en cas d'interruption et de tracer tous les paramètres expérimentaux (dont l'état `froid` ou `chaud` du serveur).

Formule de la moyenne :

```text
temps_moyen = somme des durées des 1 000 appels / 1 000
```

Ne pas mesurer le rendu JavaFX dans le temps RPC : le benchmark appelle le moteur `benchmark-core` directement sur un thread dédié hors interface graphique.

### Lancer DAOBANK Benchmark Studio (interface graphique dédiée)

L'application **DAOBANK Benchmark Studio** (`benchmark-ui`) se lance indépendamment du client bancaire :

```bash
mvn -pl benchmark-ui javafx:run
```

Elle propose cinq écrans en français : **Tableau de bord**, **Configuration** (avec test préalable de connexion et mot de passe masqué), **Exécution** (suivi temps réel non bloquant et arrêt coopératif), **Analyse** (moyenne, médiane, p95, min, max, appels/s et 4 graphiques) et **Historique** (ouverture, import de CSV d'autres machines, comparateur scientifique et export de rapport Markdown).

## 10. Limites et sécurité connues

- Le client utilise actuellement `usePlaintext()` : les échanges ne sont pas chiffrés par TLS. Réserver ce mode à un réseau de TP isolé.
- Le mot de passe de démonstration ne doit jamais être partagé ni réutilisé sur un vrai service.
- Le fichier H2 local contient des données utilisateurs et des empreintes de mots de passe : ne pas le publier ni le committer.
- Le jeton d'authentification est conservé en mémoire côté client et transmis dans les métadonnées gRPC.
- Cette application est un prototype pédagogique ; elle ne constitue pas une architecture bancaire de production.

## 11. Répartition du travail

- **Contrat partagé :** `bank-proto/src/main/proto/bank.proto` et génération Protobuf/gRPC.
- **Serveur :** module `bank-server` (services, règles métier, base de données, authentification et streaming).
- **Client :** module `bank-client` (JavaFX, affichage, appels gRPC, réception du flux d'historique).

Toute modification du contrat `.proto` doit être coordonnée entre les deux développeurs, puis les deux côtés doivent reconstruire le projet.
