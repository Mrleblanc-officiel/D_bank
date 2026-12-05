# DAOBANK — Guide de lancement local et déploiement réseau Windows 11 ↔ Ubuntu

Ce guide décrit pas à pas comment compiler, initialiser et tester **DAOBANK** :
1. En **local** sur une seule machine (Ubuntu ou Windows 11) ;
2. En **architecture distribuée** : **Serveur gRPC sous Windows 11** et **Clients / Benchmark sous Ubuntu** via le réseau Wi-Fi / LAN privé.

> **Rappel sécurité :** l'application utilise `usePlaintext()` (sans chiffrement TLS). Utilisez ce déploiement uniquement sur un réseau privé de TP (Wi-Fi personnel ou laboratoire de confiance) et ne réutilisez jamais un vrai mot de passe.

---

## 1. Prérequis sur chaque machine

- **JDK 21** (obligatoire ; vérifié automatiquement par les scripts) :
  - **Ubuntu :** `sudo apt update && sudo apt install -y openjdk-21-jdk git netcat-openbsd`
  - **Windows 11 :** installer **Eclipse Temurin JDK 21** (ou Oracle JDK 21) et **Git for Windows**, puis vérifier dans PowerShell :
    ```powershell
    java -version
    git --version
    ```
- **Maven n'a pas besoin d'être installé manuellement** : le dépôt embarque le **Maven Wrapper** (`./mvnw` sous Linux, `.\mvnw.cmd` sous Windows).
- Aucun paramètre de chemin manuel n'est nécessaire : `Database` détecte automatiquement `<racine_du_depot>/data/daobank`, quel que soit le dossier depuis lequel vous lancez un script.

---

## 2. Scénario A — Démarrer et tout tester en local (Ubuntu)

Depuis la racine du dépôt `banque-grpc/` :

### Étape 1 — Compiler et exécuter tous les tests automatisés
```bash
./scripts/build.sh
```

### Étape 2 — Initialiser les comptes de démonstration (saisie masquée)
> Arrêtez `BankServer` s'il tourne déjà (H2 embarquée ouvre le fichier dans un seul processus à la fois).
```bash
./scripts/seed-demo.sh
```
Le script vous demande un mot de passe **sans l'afficher** puis crée :
- `demo` → `ACC0001` (100 000,00 FCFA) et `ACC0003` (25 000,00 FCFA)
- `demo2` → `ACC0002` (50 000,00 FCFA)

### Étape 3 — Démarrer le serveur gRPC (Terminal 1)
```bash
./scripts/start-server.sh
```
Vérifiez l'affichage du port `50051` et de l'URL H2 résolue.

### Étape 4 — Tester le virement + notification temps réel (Terminaux 2 et 3)
1. **Terminal 2 (Client A — `demo`) :**
   ```bash
   ./scripts/start-client.sh
   ```
   Connectez-vous avec `demo`.
2. **Terminal 3 (Client B — `demo2`) :**
   ```bash
   ./scripts/start-client.sh
   ```
   Connectez-vous avec `demo2` sur `ACC0002` (solde initial `50 000,00 FCFA`).
3. Dans la fenêtre de `demo`, cliquez sur **Virement**, sélectionnez ou saisissez `ACC0002`, virez `1000` (FCFA) et validez.
4. **Résultat attendu :** sans cliquer sur « Actualiser », la fenêtre de `demo2` affiche le bandeau *« Nouveau virement reçu sur le compte ACC0002 — solde et historique actualisés. »*, son solde passe à `51 000,00 FCFA` et la ligne `VIREMENT_ENTRANT` apparaît automatiquement dans l'historique.

### Étape 5 — Tester DAOBANK Benchmark Studio (Terminal 4)
```bash
./scripts/start-benchmark-studio.sh
```
Ou en ligne de commande (saisie masquée) :
```bash
./scripts/run-benchmark-cli.sh localhost demo local-ubuntu-chaud --server-state chaud
```

---

## 3. Scénario B — Architecture distribuée : Serveur Windows 11 ↔ Client Ubuntu

### Partie 1 — Sur le PC Windows 11 (Serveur)

1. **Cloner la branche de travail dans PowerShell** (ne pas utiliser `main`/`master`) :
   ```powershell
   git clone -b feature/daobank-ui-refresh https://github.com/laurencelle14/banque-grpc.git
   cd banque-grpc
   ```
   *(Si la machine Windows 11 utilise un pare-feu bloquant l'exécution de scripts PowerShell locaux, autorisez uniquement pour la session courante : `Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass`.)*

2. **Compiler et vérifier JDK 21 + tests** :
   ```powershell
   .\scripts\build.ps1
   ```

3. **Initialiser la base de démonstration (saisie masquée)** :
   ```powershell
   .\scripts\seed-demo.ps1
   ```

4. **Ouvrir le port TCP `50051` dans le pare-feu Windows 11 (profil réseau Privé uniquement)** :
   Dans un PowerShell **Exécuté en tant qu'administrateur** :
   ```powershell
   New-NetFirewallRule -DisplayName "DAOBANK gRPC 50051" -Direction Inbound -Protocol TCP -LocalPort 50051 -Profile Private -Action Allow
   ```
   > **Important :** vérifiez dans *Paramètres Windows → Réseau et Internet → Wi-Fi* que le réseau Wi-Fi actuel est bien classé en **Réseau privé** (et non Public), sinon Windows bloquera le trafic entrant.
   > Pour supprimer cette règle après le TP :
   > `Remove-NetFirewallRule -DisplayName "DAOBANK gRPC 50051"`

5. **Démarrer le serveur bancaire gRPC** :
   ```powershell
   .\scripts\start-server.ps1
   ```
   Au démarrage, `BankServer` affiche directement les adresses IPv4 locales actives détectées (ex. `192.168.1.25:50051`). Vous pouvez aussi vérifier avec `ipconfig` (ligne *Adresse IPv4* de l'adaptateur Wi-Fi).

---

### Partie 2 — Sur le PC Ubuntu (Client JavaFX & Benchmark)

1. **Cloner la même révision sur Ubuntu** (si ce n'est pas déjà fait) :
   ```bash
   git clone -b feature/daobank-ui-refresh https://github.com/laurencelle14/banque-grpc.git
   cd banque-grpc
   ./scripts/build.sh
   ```

2. **Tester la connectivité TCP vers Windows 11** (remplacer `192.168.1.25` par l'IP affichée par Windows 11) :
   ```bash
   nc -vz 192.168.1.25 50051
   ```
   Vous devez obtenir `Connection to 192.168.1.25 50051 port [tcp/*] succeeded!`.

3. **Démarrer le client bancaire JavaFX vers le serveur Windows 11** :
   ```bash
   ./scripts/start-client.sh 192.168.1.25
   ```
   (Vous pouvez lancer deux clients : l'un sous Ubuntu connecté en `demo`, l'autre soit sur Windows 11 en local `.\scripts\start-client.ps1`, soit dans un second terminal Ubuntu connecté en `demo2`, afin de valider les notifications temps réel à travers le Wi-Fi.)

4. **Lancer la campagne de benchmark Wi-Fi (Ubuntu → Windows 11)** :
   - Via **DAOBANK Benchmark Studio** :
     ```bash
     ./scripts/start-benchmark-studio.sh
     ```
     Dans l'onglet **Configuration**, saisissez l'IP Windows (`192.168.1.25`), port `50051`, utilisateur `demo`, scénario `wifi-ubuntu-vers-windows`, cliquez sur **Tester la connexion au serveur**, puis lancez la campagne.
   - Ou en **CLI** :
     ```bash
     ./scripts/run-benchmark-cli.sh 192.168.1.25 demo wifi-ubuntu-vers-windows --server-state chaud
     ```

5. **Importer / comparer les résultats dans Benchmark Studio** :
   Dans l'onglet **Historique**, sélectionnez la campagne locale (`local-ubuntu`) comme référence et la campagne distante (`wifi-ubuntu-vers-windows`) comme comparée pour obtenir la différence exacte de latence et exporter le rapport Markdown.
