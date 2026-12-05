package com.banque.benchmark.ui.view;

import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.config.RpcOperation;
import com.banque.benchmark.ui.service.StudioBenchmarkService;
import com.banque.benchmark.ui.state.StudioState;
import io.grpc.StatusRuntimeException;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Écran 2 : Configuration d'une campagne de benchmark et vérification préalable de connexion gRPC.
 *
 * <p>Sécurité : le mot de passe est saisi dans un {@link PasswordField} (jamais affiché en clair),
 * effacé dès le lancement de la campagne, et n'est jamais écrit dans les fichiers de résultats.
 */
public final class ConfigurationView {

    private final StudioState state;
    private final StudioBenchmarkService service;

    private final TextField hostField = new TextField("localhost");
    private final TextField portField = new TextField(Integer.toString(BenchmarkConfig.DEFAULT_PORT));
    private final TextField usernameField = new TextField("demo");
    private final PasswordField passwordField = new PasswordField();
    private final ComboBox<String> scenarioPresetCombo = new ComboBox<>();
    private final ComboBox<RpcOperation> rpcCombo = new ComboBox<>();
    private final ComboBox<String> serverStateCombo = new ComboBox<>();
    private final TextField warmupField = new TextField(Integer.toString(BenchmarkConfig.DEFAULT_WARMUP_CALLS));
    private final TextField callsField = new TextField(Integer.toString(BenchmarkConfig.DEFAULT_CALLS_PER_RUN));
    private final TextField runsField = new TextField(Integer.toString(BenchmarkConfig.DEFAULT_RUNS));
    private final TextField accountField = new TextField(BenchmarkConfig.DEFAULT_ACCOUNT_ID);
    private final TextField deadlineField = new TextField(Integer.toString(BenchmarkConfig.DEFAULT_DEADLINE_SECONDS));
    private final TextField outputDirField = new TextField(BenchmarkConfig.DEFAULT_OUTPUT_DIR);

    private final Label feedbackBanner = new Label();
    private final Button testConnectionBtn = new Button("Tester la connexion au serveur");
    private final Button launchCampaignBtn = new Button("Lancer la campagne de benchmark");

    private final ScrollPane root;

    public ConfigurationView(StudioState state, StudioBenchmarkService service) {
        this.state = state;
        this.service = service;
        this.root = buildLayout();
        bindState();
    }

    public Node getView() {
        return root;
    }

    private ScrollPane buildLayout() {
        Label title = new Label("Configuration d'une campagne");
        title.getStyleClass().add("page-title");
        Label subtitle = new Label(
                "Paramétrez la cible réseau gRPC, le scénario expérimental et les volumes d'appels. "
                        + "Testez la connexion avant de lancer les mesures.");
        subtitle.getStyleClass().add("page-subtitle");
        subtitle.setWrapText(true);

        passwordField.setPromptText("Mot de passe masqué (jamais enregistré sur disque)");

        scenarioPresetCombo.setEditable(true);
        scenarioPresetCombo.getItems().addAll(
                "local-ubuntu",
                "local-ubuntu-froid",
                "local-ubuntu-chaud",
                "local-windows",
                "wifi-ubuntu-vers-windows"
        );
        scenarioPresetCombo.setValue("local-ubuntu");
        scenarioPresetCombo.setMaxWidth(Double.MAX_VALUE);

        rpcCombo.getItems().addAll(RpcOperation.values());
        rpcCombo.setValue(RpcOperation.GET_BALANCE);
        rpcCombo.setMaxWidth(Double.MAX_VALUE);
        rpcCombo.valueProperty().addListener((obs, oldV, op) -> {
            if (op != null) {
                accountField.setDisable(!op.requiresAccountId());
            }
        });

        serverStateCombo.getItems().addAll("non-precise", "froid", "chaud");
        serverStateCombo.setValue("chaud");
        serverStateCombo.setMaxWidth(Double.MAX_VALUE);

        // Carte 1 : Connexion serveur & authentification
        GridPane netGrid = createTwoColumnGrid();
        netGrid.add(labeledField("Adresse IP ou hôte du serveur", hostField), 0, 0);
        netGrid.add(labeledField("Port TCP gRPC", portField), 1, 0);
        netGrid.add(labeledField("Identifiant utilisateur", usernameField), 0, 1);
        netGrid.add(labeledField("Mot de passe (masqué)", passwordField), 1, 1);

        Label netTitle = new Label("1. Serveur gRPC et authentification");
        netTitle.getStyleClass().add("section-title");
        VBox netCard = new VBox(14, netTitle, netGrid);
        netCard.getStyleClass().add("card");

        // Carte 2 : Paramètres scientifiques de la campagne
        GridPane expGrid = createTwoColumnGrid();
        expGrid.add(labeledField("Étiquette du scénario expérimental", scenarioPresetCombo), 0, 0);
        expGrid.add(labeledField("Opération RPC de lecture mesurée", rpcCombo), 1, 0);
        expGrid.add(labeledField("Appels d'échauffement avant chaque série", warmupField), 0, 1);
        expGrid.add(labeledField("Appels mesurés par série (sujet TP : 1000)", callsField), 1, 1);
        expGrid.add(labeledField("Nombre de séries indépendantes", runsField), 0, 2);
        expGrid.add(labeledField("Compte bancaire cible", accountField), 1, 2);
        expGrid.add(labeledField("État connu de la JVM serveur", serverStateCombo), 0, 3);
        expGrid.add(labeledField("Délai maximal (deadline) par appel (s)", deadlineField), 1, 3);

        Button browseBtn = new Button("Parcourir…");
        browseBtn.getStyleClass().add("btn-secondary");
        browseBtn.setOnAction(e -> chooseOutputDirectory());
        HBox outRow = new HBox(10, outputDirField, browseBtn);
        HBox.setHgrow(outputDirField, Priority.ALWAYS);
        VBox outFieldBox = labeledField("Répertoire d'enregistrement des fichiers CSV", outRow);

        Label expTitle = new Label("2. Protocole expérimental et persistance CSV");
        expTitle.getStyleClass().add("section-title");
        VBox expCard = new VBox(14, expTitle, expGrid, outFieldBox);
        expCard.getStyleClass().add("card");

        // Bandeau de retour (connexion / validation)
        feedbackBanner.setWrapText(true);
        feedbackBanner.setMaxWidth(Double.MAX_VALUE);
        feedbackBanner.setVisible(false);
        feedbackBanner.setManaged(false);

        // Barre d'actions
        testConnectionBtn.getStyleClass().add("btn-secondary");
        testConnectionBtn.setOnAction(e -> handleTestConnection());

        launchCampaignBtn.getStyleClass().add("btn-primary");
        launchCampaignBtn.setOnAction(e -> handleLaunchCampaign());

        Button resetDefaultsBtn = new Button("Valeurs de référence (TP)");
        resetDefaultsBtn.getStyleClass().add("btn-secondary");
        resetDefaultsBtn.setOnAction(e -> applyReferenceDefaults());

        HBox actionBar = new HBox(12, testConnectionBtn, resetDefaultsBtn, launchCampaignBtn);
        actionBar.setAlignment(Pos.CENTER_LEFT);

        VBox container = new VBox(18, new VBox(4, title, subtitle), netCard, expCard, feedbackBanner, actionBar);
        container.getStyleClass().add("screen-container");

        ScrollPane sp = new ScrollPane(container);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("screen-scroll");
        return sp;
    }

    private void bindState() {
        state.engineRunningProperty().addListener((obs, oldV, running) -> {
            launchCampaignBtn.setDisable(running);
            testConnectionBtn.setDisable(running);
        });
    }

    private void applyReferenceDefaults() {
        portField.setText("50051");
        warmupField.setText("3000");
        callsField.setText("1000");
        runsField.setText("5");
        accountField.setText("ACC0001");
        deadlineField.setText("5");
        rpcCombo.setValue(RpcOperation.GET_BALANCE);
        showFeedback("Paramètres rétablis aux valeurs de référence (3 000 appels d'échauffement, 5 × 1 000 appels GetBalance).",
                "banner-info");
    }

    private void chooseOutputDirectory() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Choisir le répertoire de sortie des résultats CSV");
        File current = Path.of(outputDirField.getText().trim()).toFile();
        if (current.isDirectory()) {
            chooser.setInitialDirectory(current);
        }
        Window win = root.getScene() != null ? root.getScene().getWindow() : null;
        File chosen = chooser.showDialog(win);
        if (chosen != null) {
            outputDirField.setText(chosen.toPath().toString());
            state.setWorkspaceResultsDirectory(chosen.toPath());
        }
    }

    private void handleTestConnection() {
        BenchmarkConfig cfg;
        try {
            cfg = buildValidatedConfig(false);
        } catch (IllegalArgumentException ex) {
            showFeedback(ex.getMessage(), "banner-error");
            return;
        }

        testConnectionBtn.setDisable(true);
        showFeedback("Vérification de la connexion gRPC vers " + cfg.host() + ":" + cfg.port() + " en cours…",
                "banner-info");

        char[] pw = passwordField.getText().toCharArray();
        cfg.clearPassword();

        service.probeServerAsync(
                cfg.host(),
                cfg.port(),
                cfg.username(),
                pw,
                cfg.operation().requiresAccountId() ? cfg.accountId() : "",
                cfg.deadlineSeconds(),
                probe -> {
                    java.util.Arrays.fill(pw, '\0');
                    testConnectionBtn.setDisable(state.isEngineRunning());
                    double rttMs = probe.probeRoundTripNs() / 1_000_000.0;
                    if (!probe.targetAccountAccessible()) {
                        showFeedback(String.format(Locale.ROOT,
                                "Connecté en tant que '%s' (%s), mais le compte '%s' n'est pas accessible pour cet utilisateur. "
                                        + "Comptes disponibles : %s.",
                                probe.authenticatedUsername(), probe.fullName(), cfg.accountId(), probe.ownedAccountIds()),
                                "banner-warning");
                    } else {
                        showFeedback(String.format(Locale.ROOT,
                                "Connexion réussie en %.2f ms — Utilisateur : %s (%s) · Comptes détectés : %s · Compte '%s' prêt.",
                                rttMs, probe.authenticatedUsername(), probe.fullName(),
                                probe.ownedAccountIds(), cfg.accountId()),
                                "banner-info");
                    }
                },
                err -> {
                    java.util.Arrays.fill(pw, '\0');
                    testConnectionBtn.setDisable(state.isEngineRunning());
                    showFeedback(describeGrpcError(err), "banner-error");
                }
        );
    }

    private void handleLaunchCampaign() {
        BenchmarkConfig cfg;
        try {
            cfg = buildValidatedConfig(true);
        } catch (IllegalArgumentException ex) {
            showFeedback(ex.getMessage(), "banner-error");
            return;
        }

        // Efface le champ visuel de mot de passe dès l'envoi au moteur en tâche de fond
        passwordField.clear();
        state.setWorkspaceResultsDirectory(cfg.outputDirectory());
        state.navigateTo(StudioState.Screen.EXECUTION);

        service.startCampaignAsync(cfg, () -> {
            // La campagne achevée est automatiquement sélectionnée pour analyse
        });
    }

    private BenchmarkConfig buildValidatedConfig(boolean forLaunch) {
        String host = hostField.getText().trim();
        int port = parsePositiveInt(portField.getText(), "Port gRPC");
        String user = usernameField.getText().trim();
        String pw = passwordField.getText();
        if (pw == null || pw.isEmpty()) {
            throw new IllegalArgumentException("Saisissez le mot de passe de l'utilisateur '" + user + "'.");
        }
        String scenarioText = scenarioPresetCombo.getEditor().getText().trim();
        if (scenarioText.isEmpty() && scenarioPresetCombo.getValue() != null) {
            scenarioText = scenarioPresetCombo.getValue().trim();
        }
        RpcOperation op = rpcCombo.getValue();
        int warmup = parseNonNegativeInt(warmupField.getText(), "Appels d'échauffement");
        int calls = parsePositiveInt(callsField.getText(), "Appels mesurés par série");
        int runs = parsePositiveInt(runsField.getText(), "Nombre de séries");
        int deadline = parsePositiveInt(deadlineField.getText(), "Délai maximal (deadline)");
        String account = accountField.getText().trim();
        String outText = outputDirField.getText().trim();
        if (outText.isEmpty()) {
            throw new IllegalArgumentException("Indiquez un répertoire de sortie valide pour les fichiers CSV.");
        }

        return BenchmarkConfig.builder()
                .host(host)
                .port(port)
                .username(user)
                .password(pw.toCharArray())
                .scenario(scenarioText)
                .operation(op)
                .warmupCalls(warmup)
                .callsPerRun(calls)
                .runs(runs)
                .accountId(account)
                .deadlineSeconds(deadline)
                .outputDirectory(Path.of(outText))
                .serverState(serverStateCombo.getValue())
                .passwordPassedOnCli(false)
                .build();
    }

    private static int parsePositiveInt(String raw, String label) {
        try {
            int v = Integer.parseInt(raw.trim());
            if (v <= 0) throw new IllegalArgumentException(label + " doit être strictement positif.");
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " invalide : saisissez un nombre entier.");
        }
    }

    private static int parseNonNegativeInt(String raw, String label) {
        try {
            int v = Integer.parseInt(raw.trim());
            if (v < 0) throw new IllegalArgumentException(label + " doit être >= 0.");
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " invalide : saisissez un nombre entier.");
        }
    }

    private static String describeGrpcError(Throwable error) {
        if (error instanceof StatusRuntimeException ex) {
            return switch (ex.getStatus().getCode()) {
                case UNAUTHENTICATED -> "Authentification refusée : identifiant ou mot de passe incorrect.";
                case UNAVAILABLE -> "Serveur gRPC injoignable : vérifiez que BankServer écoute sur l'adresse et le port indiqués (et le pare-feu).";
                case DEADLINE_EXCEEDED -> "Délai d'attente dépassé (DEADLINE_EXCEEDED) : serveur ou réseau trop lent.";
                default -> "Erreur gRPC (" + ex.getStatus().getCode() + ") : "
                        + (ex.getStatus().getDescription() == null ? "" : ex.getStatus().getDescription());
            };
        }
        return "Échec de vérification : " + (error == null ? "inconnu" : error.getMessage());
    }

    private void showFeedback(String message, String bannerClass) {
        feedbackBanner.setText(message);
        feedbackBanner.getStyleClass().removeAll("banner-info", "banner-warning", "banner-error");
        feedbackBanner.getStyleClass().add(bannerClass);
        feedbackBanner.setManaged(true);
        feedbackBanner.setVisible(true);
    }

    private static GridPane createTwoColumnGrid() {
        GridPane gp = new GridPane();
        gp.setHgap(16);
        gp.setVgap(12);
        for (int i = 0; i < 2; i++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(50);
            cc.setHgrow(Priority.ALWAYS);
            gp.getColumnConstraints().add(cc);
        }
        return gp;
    }

    private static VBox labeledField(String labelText, Node input) {
        Label l = new Label(labelText);
        l.getStyleClass().add("field-label");
        return new VBox(5, l, input);
    }
}
