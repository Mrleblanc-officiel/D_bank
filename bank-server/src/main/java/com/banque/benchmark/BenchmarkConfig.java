package com.banque.benchmark;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Configuration d'une campagne de benchmark gRPC et analyse des arguments CLI.
 *
 * <p>Gestion sécurisée du mot de passe :
 * <ol>
 *   <li>Par défaut, saisie masquée interactive via {@link Console#readPassword(String, Object...)}.</li>
 *   <li>Repli par variable d'environnement {@code DAOBANK_BENCH_PASSWORD} (pour exécution sans terminal TTY, ex. IntelliJ Run ou script).</li>
 *   <li>Rétrocompatibilité avec l'ancienne syntaxe positionnelle à 4 ou 5 arguments (avec avertissement explicite de sécurité).</li>
 * </ol>
 * Le mot de passe est conservé sous forme de {@code char[]} effaçable ({@link #clearPassword()}) et n'est jamais
 * inclus dans {@link #toString()} ni exporté dans les fichiers CSV ou métadonnées.
 */
public final class BenchmarkConfig {

    public static final int DEFAULT_PORT = 50051;
    public static final int DEFAULT_WARMUP_CALLS = 3_000;
    public static final int DEFAULT_CALLS_PER_RUN = 1_000;
    public static final int DEFAULT_RUNS = 5;
    public static final String DEFAULT_ACCOUNT_ID = "ACC0001";
    public static final int DEFAULT_DEADLINE_SECONDS = 5;
    public static final String DEFAULT_OUTPUT_DIR = "benchmark-results";
    public static final String DEFAULT_SERVER_STATE = "non-precise";
    public static final String ENV_PASSWORD = "DAOBANK_BENCH_PASSWORD";

    @FunctionalInterface
    public interface PasswordPrompt {
        char[] prompt(String username) throws IOException;
    }

    private final String host;
    private final int port;
    private final String username;
    private final char[] password;
    private final String scenario;
    private final int warmupCalls;
    private final int callsPerRun;
    private final int runs;
    private final String accountId;
    private final int deadlineSeconds;
    private final Path outputDirectory;
    private final String serverState;
    private final boolean passwordPassedOnCli;

    public BenchmarkConfig(
            String host,
            int port,
            String username,
            char[] password,
            String scenario,
            int warmupCalls,
            int callsPerRun,
            int runs,
            String accountId,
            int deadlineSeconds,
            Path outputDirectory,
            String serverState,
            boolean passwordPassedOnCli
    ) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("L'hôte du serveur est obligatoire.");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port invalide : " + port + " (attendu : 1..65535).");
        }
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("L'identifiant utilisateur est obligatoire.");
        }
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Le mot de passe ne peut pas être vide.");
        }
        if (scenario == null || scenario.isBlank()) {
            throw new IllegalArgumentException("Le nom du scénario est obligatoire.");
        }
        if (warmupCalls < 0) {
            throw new IllegalArgumentException("Le nombre d'appels d'échauffement doit être >= 0.");
        }
        if (callsPerRun < 1) {
            throw new IllegalArgumentException("Le nombre d'appels mesurés par série doit être >= 1.");
        }
        if (runs < 1) {
            throw new IllegalArgumentException("Le nombre de séries doit être >= 1.");
        }
        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException("L'identifiant du compte de test est obligatoire.");
        }
        if (deadlineSeconds < 1) {
            throw new IllegalArgumentException("Le délai maximal (deadline) par appel doit être >= 1 seconde.");
        }
        if (outputDirectory == null) {
            throw new IllegalArgumentException("Le répertoire de sortie est obligatoire.");
        }

        this.host = host.trim();
        this.port = port;
        this.username = username.trim();
        this.password = password.clone();
        this.scenario = sanitizeScenario(scenario);
        this.warmupCalls = warmupCalls;
        this.callsPerRun = callsPerRun;
        this.runs = runs;
        this.accountId = accountId.trim();
        this.deadlineSeconds = deadlineSeconds;
        this.outputDirectory = outputDirectory;
        this.serverState = (serverState == null || serverState.isBlank())
                ? DEFAULT_SERVER_STATE
                : serverState.trim();
        this.passwordPassedOnCli = passwordPassedOnCli;
    }

    public static String sanitizeScenario(String raw) {
        String cleaned = raw.trim().replaceAll("[^a-zA-Z0-9._-]", "_");
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("Le scénario ne contient aucun caractère valide.");
        }
        return cleaned;
    }

    public static boolean isHelpRequested(String[] args) {
        if (args == null) return false;
        for (String a : args) {
            if ("-h".equals(a) || "--help".equals(a)) {
                return true;
            }
        }
        return false;
    }

    public static String usageText() {
        return """
                Usage recommandé (saisie masquée du mot de passe) :
                  GrpcBenchmark <hote_serveur> <identifiant> <scenario> [options]
                  GrpcBenchmark --host <hote> --user <identifiant> --scenario <scenario> [options]

                Exemples :
                  GrpcBenchmark localhost demo local-ubuntu
                  GrpcBenchmark 192.168.1.20 demo wifi-ubuntu-vers-windows --server-state froid

                Options :
                  --host <hote>              Adresse IP ou nom d'hôte du serveur gRPC
                  --port <port>              Port TCP gRPC (défaut : 50051)
                  --user <identifiant>       Utilisateur de test (ex. demo)
                  --scenario <nom>           Étiquette du scénario expérimental (ex. local-ubuntu)
                  --warmup <n>               Appels d'échauffement avant chaque série (défaut : 3000)
                  --calls <n>                Appels mesurés par série (défaut : 1000)
                  --runs <n>                 Nombre de séries mesurées (défaut : 5)
                  --account <id>             Compte interrogé par GetBalance (défaut : ACC0001)
                  --deadline-sec <s>         Délai maximal par appel gRPC en secondes (défaut : 5)
                  --out <dossier>            Dossier de sortie des fichiers CSV (défaut : benchmark-results)
                  --server-state <etat>      État connu du serveur : froid, chaud, non-precise (défaut : non-precise)
                  -h, --help                 Affiche cette aide

                Mot de passe :
                  1. Par défaut : demandé en saisie masquée sur le terminal (recommandé).
                  2. Sans terminal interactif (ex. IDE) : variable d'environnement DAOBANK_BENCH_PASSWORD,
                     ou saisie sur l'entrée standard.
                  3. Rétrocompatibilité : l'ancienne forme à 4 ou 5 arguments positionnels
                     (<hote> <identifiant> <mot_de_passe> <scenario> [dossier]) reste acceptée avec avertissement.
                """;
    }

    /**
     * Analyse les arguments CLI en utilisant la console système (ou la variable d'environnement) pour le mot de passe.
     */
    public static BenchmarkConfig parse(String[] args) throws IOException {
        return parse(args, System.getenv(ENV_PASSWORD), BenchmarkConfig::promptPasswordInteractive);
    }

    /**
     * Analyse les arguments CLI avec injection de la source de mot de passe (testable unitairement).
     */
    static BenchmarkConfig parse(String[] args, String envPassword, PasswordPrompt passwordPrompt) throws IOException {
        if (args == null || args.length == 0) {
            throw new IllegalArgumentException("Arguments manquants.\n\n" + usageText());
        }

        String host = null;
        int port = DEFAULT_PORT;
        String username = null;
        String scenario = null;
        int warmup = DEFAULT_WARMUP_CALLS;
        int calls = DEFAULT_CALLS_PER_RUN;
        int runs = DEFAULT_RUNS;
        String account = DEFAULT_ACCOUNT_ID;
        int deadlineSec = DEFAULT_DEADLINE_SECONDS;
        Path outDir = null;
        String serverState = DEFAULT_SERVER_STATE;

        List<String> positionals = new ArrayList<>();
        boolean hasNamedOptions = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith("--")) {
                hasNamedOptions = true;
                switch (arg) {
                    case "--host" -> host = requireOptionValue(args, ++i, "--host");
                    case "--port" -> port = parseIntOption(requireOptionValue(args, ++i, "--port"), "--port");
                    case "--user" -> username = requireOptionValue(args, ++i, "--user");
                    case "--scenario" -> scenario = requireOptionValue(args, ++i, "--scenario");
                    case "--warmup" -> warmup = parseIntOption(requireOptionValue(args, ++i, "--warmup"), "--warmup");
                    case "--calls" -> calls = parseIntOption(requireOptionValue(args, ++i, "--calls"), "--calls");
                    case "--runs" -> runs = parseIntOption(requireOptionValue(args, ++i, "--runs"), "--runs");
                    case "--account" -> account = requireOptionValue(args, ++i, "--account");
                    case "--deadline-sec" -> deadlineSec = parseIntOption(
                            requireOptionValue(args, ++i, "--deadline-sec"), "--deadline-sec");
                    case "--out" -> outDir = Path.of(requireOptionValue(args, ++i, "--out"));
                    case "--server-state" -> serverState = requireOptionValue(args, ++i, "--server-state");
                    default -> throw new IllegalArgumentException("Option inconnue : " + arg + "\n\n" + usageText());
                }
            } else {
                positionals.add(arg);
            }
        }

        char[] password = null;
        boolean cliPasswordUsed = false;

        if (!hasNamedOptions && (positionals.size() == 4 || positionals.size() == 5)) {
            // Ancienne syntaxe positionnelle : <hote> <identifiant> <mot_de_passe> <scenario> [dossier_sortie]
            host = positionals.get(0);
            username = positionals.get(1);
            password = positionals.get(2).toCharArray();
            scenario = positionals.get(3);
            if (positionals.size() == 5) {
                outDir = Path.of(positionals.get(4));
            }
            cliPasswordUsed = true;
        } else if (positionals.size() == 3 || (positionals.size() == 4 && outDir == null && hasNamedOptions)) {
            // Nouvelle syntaxe recommandée sans mot de passe en clair : <hote> <identifiant> <scenario> [options]
            if (host == null) host = positionals.get(0);
            if (username == null) username = positionals.get(1);
            if (scenario == null) scenario = positionals.get(2);
            if (positionals.size() == 4) {
                outDir = Path.of(positionals.get(3));
            }
        } else if (!positionals.isEmpty()) {
            throw new IllegalArgumentException(
                    "Nombre d'arguments positionnels invalide (" + positionals.size() + ").\n\n" + usageText());
        }

        if (host == null || username == null || scenario == null) {
            throw new IllegalArgumentException(
                    "Paramètres obligatoires manquants (hôte, identifiant et scénario requis).\n\n" + usageText());
        }

        if (outDir == null) {
            outDir = Path.of(DEFAULT_OUTPUT_DIR);
        }

        if (password == null) {
            if (envPassword != null && !envPassword.isEmpty()) {
                password = envPassword.toCharArray();
            } else {
                password = passwordPrompt.prompt(username);
            }
        }

        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Aucun mot de passe saisi : lancement annulé.");
        }

        return new BenchmarkConfig(
                host, port, username, password, scenario,
                warmup, calls, runs, account, deadlineSec, outDir, serverState, cliPasswordUsed
        );
    }

    private static char[] promptPasswordInteractive(String username) throws IOException {
        Console console = System.console();
        if (console != null) {
            char[] entered = console.readPassword("Mot de passe pour '%s' (saisie masquée) : ", username);
            return entered == null ? new char[0] : entered;
        }
        System.out.print("Console non interactive détectée. Mot de passe pour '" + username + "' : ");
        System.out.flush();
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line = reader.readLine();
        return line == null ? new char[0] : line.toCharArray();
    }

    private static String requireOptionValue(String[] args, int index, String option) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Valeur manquante après l'option " + option);
        }
        return args[index];
    }

    private static int parseIntOption(String raw, String option) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Entier invalide pour " + option + " : " + raw);
        }
    }

    public String host() { return host; }
    public int port() { return port; }
    public String username() { return username; }
    public String passwordAsString() { return new String(password); }
    public String scenario() { return scenario; }
    public int warmupCalls() { return warmupCalls; }
    public int callsPerRun() { return callsPerRun; }
    public int runs() { return runs; }
    public String accountId() { return accountId; }
    public int deadlineSeconds() { return deadlineSeconds; }
    public Path outputDirectory() { return outputDirectory; }
    public String serverState() { return serverState; }
    public boolean passwordPassedOnCli() { return passwordPassedOnCli; }

    /** Efface le mot de passe en mémoire dès que l'authentification initiale a réussi. */
    public void clearPassword() {
        Arrays.fill(password, '\0');
    }

    @Override
    public String toString() {
        return "BenchmarkConfig{host='" + host + "', port=" + port
                + ", username='" + username + "', scenario='" + scenario
                + "', warmupCalls=" + warmupCalls + ", callsPerRun=" + callsPerRun
                + ", runs=" + runs + ", accountId='" + accountId
                + "', deadlineSeconds=" + deadlineSeconds
                + ", outputDirectory='" + outputDirectory
                + "', serverState='" + serverState + "'}";
    }
}
