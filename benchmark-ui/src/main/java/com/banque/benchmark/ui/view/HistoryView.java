package com.banque.benchmark.ui.view;

import com.banque.benchmark.core.analysis.CampaignAnalyzer;
import com.banque.benchmark.core.model.CampaignMetadata;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.ui.service.ReportExporter;
import com.banque.benchmark.ui.service.StudioBenchmarkService;
import com.banque.benchmark.ui.state.StudioState;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.util.Locale;

/**
 * Écran 5 : Historique des campagnes, import de fichiers CSV externes, inspection des métadonnées,
 * comparaison scientifique contrôlée entre deux campagnes et export de rapports.
 */
public final class HistoryView {

    private final StudioState state;
    private final StudioBenchmarkService service;

    private final TableView<CampaignReport> campaignsTable = new TableView<>();
    private final TextArea metadataArea = new TextArea();

    private final ComboBox<CampaignReport> baselineCombo = new ComboBox<>();
    private final ComboBox<CampaignReport> candidateCombo = new ComboBox<>();
    private final Label comparisonHeadline = new Label("Sélectionnez deux campagnes ci-dessus pour les comparer.");
    private final Label comparisonWarnings = new Label();
    private final Label statusNotice = new Label();

    private CampaignAnalyzer.ComparisonResult lastComparison;
    private final ScrollPane root;

    public HistoryView(StudioState state, StudioBenchmarkService service) {
        this.state = state;
        this.service = service;
        this.root = buildLayout();
        bindState();
    }

    public Node getView() {
        return root;
    }

    private ScrollPane buildLayout() {
        Label title = new Label("Historique, import CSV et comparaison de campagnes");
        title.getStyleClass().add("page-title");
        Label subtitle = new Label(
                "Ouvrez les campagnes enregistrées sur disque, importez un CSV d'une autre machine (ex. Windows) "
                        + "et comparez scientifiquement deux scénarios.");
        subtitle.getStyleClass().add("page-subtitle");
        subtitle.setWrapText(true);

        Button importCsvBtn = new Button("Importer un CSV (summary-*.csv)…");
        importCsvBtn.getStyleClass().add("btn-secondary");
        importCsvBtn.setOnAction(e -> handleImportCsv());

        Button scanFolderBtn = new Button("Ouvrir un dossier…");
        scanFolderBtn.getStyleClass().add("btn-secondary");
        scanFolderBtn.setOnAction(e -> handleChooseDirectory());

        Button openInAnalysisBtn = new Button("Ouvrir dans Analyse");
        openInAnalysisBtn.getStyleClass().add("btn-primary");
        openInAnalysisBtn.setOnAction(e -> {
            CampaignReport sel = campaignsTable.getSelectionModel().getSelectedItem();
            if (sel != null) {
                state.setSelectedCampaign(sel);
                state.navigateTo(StudioState.Screen.ANALYSIS);
            }
        });

        Button exportReportBtn = new Button("Exporter un rapport (.md)…");
        exportReportBtn.getStyleClass().add("btn-secondary");
        exportReportBtn.setOnAction(e -> handleExportReport());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actionHeader = new HBox(10, importCsvBtn, scanFolderBtn, spacer, exportReportBtn, openInAnalysisBtn);
        actionHeader.setAlignment(Pos.CENTER_LEFT);

        statusNotice.getStyleClass().add("banner-info");
        statusNotice.setVisible(false);
        statusNotice.setManaged(false);
        statusNotice.setMaxWidth(Double.MAX_VALUE);

        // Tableau principal des campagnes
        configureCampaignsTable();
        campaignsTable.setItems(state.campaigns());
        campaignsTable.setPrefHeight(235);
        campaignsTable.setPlaceholder(new Label("Aucune campagne détectée. Importez un fichier summary-*.csv."));

        Label listTitle = new Label("Campagnes disponibles");
        listTitle.getStyleClass().add("section-title");
        VBox tableCard = new VBox(10, listTitle, actionHeader, campaignsTable);
        tableCard.getStyleClass().add("card");

        // Carte de comparaison contrôlée entre deux campagnes
        configureCampaignCombo(baselineCombo, "Campagne de référence (baseline)");
        configureCampaignCombo(candidateCombo, "Campagne comparée (candidat)");

        Button runCompareBtn = new Button("Comparer les deux campagnes");
        runCompareBtn.getStyleClass().add("btn-primary");
        runCompareBtn.setOnAction(e -> handleCompare());

        HBox compareControls = new HBox(12,
                new VBox(4, fieldLabel("Campagne de référence (ex. local)"), baselineCombo),
                new VBox(4, fieldLabel("Campagne comparée (ex. Wi-Fi ou chaud)"), candidateCombo),
                runCompareBtn);
        compareControls.setAlignment(Pos.BOTTOM_LEFT);

        comparisonHeadline.getStyleClass().add("banner-info");
        comparisonHeadline.setWrapText(true);
        comparisonHeadline.setMaxWidth(Double.MAX_VALUE);

        comparisonWarnings.getStyleClass().add("banner-warning");
        comparisonWarnings.setWrapText(true);
        comparisonWarnings.setMaxWidth(Double.MAX_VALUE);
        comparisonWarnings.setVisible(false);
        comparisonWarnings.setManaged(false);

        Label cmpTitle = new Label("Comparateur scientifique de campagnes");
        cmpTitle.getStyleClass().add("section-title");
        VBox compareCard = new VBox(12, cmpTitle, compareControls, comparisonHeadline, comparisonWarnings);
        compareCard.getStyleClass().add("card");

        // Panneau d'inspection des métadonnées complètes
        metadataArea.setEditable(false);
        metadataArea.setWrapText(true);
        metadataArea.setPrefRowCount(9);
        metadataArea.setStyle("-fx-font-family: 'Monospaced'; -fx-font-size: 12px;");

        Label metaTitle = new Label("Métadonnées expérimentales de la campagne sélectionnée");
        metaTitle.getStyleClass().add("section-title");
        VBox metaCard = new VBox(10, metaTitle, metadataArea);
        metaCard.getStyleClass().add("card");

        VBox container = new VBox(16, new VBox(4, title, subtitle), statusNotice, tableCard, compareCard, metaCard);
        container.getStyleClass().add("screen-container");

        ScrollPane sp = new ScrollPane(container);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("screen-scroll");
        return sp;
    }

    private void configureCampaignsTable() {
        TableColumn<CampaignReport, String> cId = new TableColumn<>("Identifiant de campagne");
        cId.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().metadata().campaignId()));
        cId.setPrefWidth(250);

        TableColumn<CampaignReport, String> cScen = new TableColumn<>("Scénario");
        cScen.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().metadata().scenario()));
        cScen.setPrefWidth(150);

        TableColumn<CampaignReport, String> cStatus = new TableColumn<>("Statut");
        cStatus.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().metadata().status().name()));
        cStatus.setPrefWidth(135);

        TableColumn<CampaignReport, String> cHost = new TableColumn<>("Serveur");
        cHost.setCellValueFactory(d -> new SimpleStringProperty(
                d.getValue().metadata().serverHost() + ":" + d.getValue().metadata().serverPort()));
        cHost.setPrefWidth(140);

        TableColumn<CampaignReport, String> cWarmup = new TableColumn<>("Échauffement");
        cWarmup.setCellValueFactory(d -> {
            int w = d.getValue().metadata().warmupCallsPerRun();
            return new SimpleStringProperty(w >= 0 ? Integer.toString(w) : "n/d (archive)");
        });
        cWarmup.setPrefWidth(115);

        TableColumn<CampaignReport, String> cCalls = new TableColumn<>("Appels mesurés");
        cCalls.setCellValueFactory(d -> new SimpleStringProperty(
                Long.toString(d.getValue().metadata().totalMeasuredCalls())));
        cCalls.setPrefWidth(115);

        TableColumn<CampaignReport, String> cMean = new TableColumn<>("Moyenne (ms)");
        cMean.setCellValueFactory(d -> new SimpleStringProperty(
                d.getValue().interRunSummary()
                        .map(s -> String.format(Locale.ROOT, "%.4f", s.meanOfMeansMs()))
                        .orElse("—")));
        cMean.setPrefWidth(120);

        campaignsTable.getColumns().setAll(java.util.List.of(
                cId, cScen, cStatus, cHost, cWarmup, cCalls, cMean));
        campaignsTable.getSelectionModel().selectedItemProperty().addListener((obs, oldV, sel) -> {
            if (sel != null) {
                state.setSelectedCampaign(sel);
                displayMetadata(sel);
            }
        });
    }

    private void configureCampaignCombo(ComboBox<CampaignReport> combo, String prompt) {
        combo.setPromptText(prompt);
        combo.setPrefWidth(290);
        combo.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(CampaignReport item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.metadata().campaignId());
            }
        });
        combo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(CampaignReport item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? prompt : item.metadata().campaignId());
            }
        });
    }

    private void bindState() {
        state.campaigns().addListener((ListChangeListener<CampaignReport>) c -> {
            baselineCombo.getItems().setAll(state.campaigns());
            candidateCombo.getItems().setAll(state.campaigns());
            if (state.campaigns().size() >= 2) {
                if (baselineCombo.getValue() == null) baselineCombo.setValue(state.campaigns().get(1));
                if (candidateCombo.getValue() == null) candidateCombo.setValue(state.campaigns().get(0));
            }
        });
        state.selectedCampaignProperty().addListener((obs, oldV, sel) -> {
            if (sel != null) {
                campaignsTable.getSelectionModel().select(sel);
                displayMetadata(sel);
            }
        });
    }

    private void displayMetadata(CampaignReport report) {
        CampaignMetadata m = report.metadata();
        StringBuilder sb = new StringBuilder(512);
        sb.append("ID Campagne        : ").append(m.campaignId()).append('\n');
        sb.append("Statut             : ").append(m.status()).append('\n');
        sb.append("Scénario           : ").append(m.scenario()).append('\n');
        sb.append("Opération RPC      : ").append(m.rpcMethod())
                .append("  [Mode : ").append(m.measurementMode()).append("]\n");
        sb.append("Serveur            : ").append(m.serverHost()).append(':').append(m.serverPort())
                .append("  (État déclaré : ").append(m.serverStateDeclared()).append(")\n");
        sb.append("Compte de test     : ").append(m.accountId())
                .append("  |  Utilisateur : ").append(m.username()).append('\n');
        sb.append("Client OS / CPU    : ").append(m.clientOs()).append(" (").append(m.clientArch())
                .append(", cœurs : ").append(m.clientCpuCores()).append(")\n");
        sb.append("Java client        : ").append(m.clientJavaVersion()).append(" — ").append(m.clientJvm()).append('\n');
        sb.append("Commit Git         : ").append(m.gitCommit()).append('\n');
        sb.append("Échauffement/série : ").append(m.warmupCallsPerRun() >= 0 ? m.warmupCallsPerRun() : "Non enregistré (archive)").append('\n');
        sb.append("Séries validées    : ").append(m.completedRuns()).append(" / ").append(m.plannedRuns())
                .append("  (").append(m.totalMeasuredCalls()).append(" appels mesurés)\n");
        if (report.summaryFile() != null) {
            sb.append("Fichier synthèse   : ").append(report.summaryFile().toAbsolutePath()).append('\n');
        }
        if (m.errorDetail() != null && !m.errorDetail().isBlank()) {
            sb.append("Incident signalé   : ").append(m.errorDetail()).append('\n');
        }
        metadataArea.setText(sb.toString());
    }

    private void handleImportCsv() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Importer un fichier CSV de synthèse (summary-*.csv)");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Fichier CSV (*.csv)", "*.csv"));
        Window win = root.getScene() != null ? root.getScene().getWindow() : null;
        File chosen = chooser.showOpenDialog(win);
        if (chosen != null) {
            service.importSummaryCsvAsync(chosen.toPath(),
                    loaded -> showNotice("Campagne importée : " + loaded.metadata().campaignId()),
                    err -> showNotice("Échec de l'import CSV : " + err.getMessage()));
        }
    }

    private void handleChooseDirectory() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Sélectionner un dossier contenant des campagnes CSV");
        Window win = root.getScene() != null ? root.getScene().getWindow() : null;
        File dir = chooser.showDialog(win);
        if (dir != null) {
            state.setWorkspaceResultsDirectory(dir.toPath());
            service.refreshWorkspaceCampaignsAsync(err -> showNotice("Erreur de lecture : " + err.getMessage()));
            showNotice("Dossier chargé : " + dir.getAbsolutePath());
        }
    }

    private void handleCompare() {
        CampaignReport base = baselineCombo.getValue();
        CampaignReport cand = candidateCombo.getValue();
        if (base == null || cand == null) {
            comparisonHeadline.setText("Veuillez choisir une campagne de référence et une campagne comparée.");
            return;
        }
        try {
            lastComparison = CampaignAnalyzer.compare(base, cand);
            comparisonHeadline.setText(lastComparison.summaryFr());
            if (lastComparison.methodologicalWarnings().isEmpty()) {
                comparisonWarnings.setManaged(false);
                comparisonWarnings.setVisible(false);
            } else {
                String joined = "Précautions méthodologiques détectées :\n• "
                        + String.join("\n• ", lastComparison.methodologicalWarnings());
                comparisonWarnings.setText(joined);
                comparisonWarnings.setManaged(true);
                comparisonWarnings.setVisible(true);
            }
        } catch (IllegalArgumentException ex) {
            comparisonHeadline.setText("Comparaison impossible : " + ex.getMessage());
        }
    }

    private void handleExportReport() {
        CampaignReport report = state.getSelectedCampaign();
        if (report == null) {
            showNotice("Sélectionnez d'abord une campagne dans le tableau.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Exporter le rapport Markdown");
        chooser.setInitialFileName("rapport-" + report.metadata().campaignId() + ".md");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Markdown (*.md)", "*.md"));
        Window win = root.getScene() != null ? root.getScene().getWindow() : null;
        File target = chooser.showSaveDialog(win);
        if (target != null) {
            try {
                CampaignAnalyzer.ComparisonResult cmpForReport =
                        (lastComparison != null && (lastComparison.baselineCampaignId().equals(report.metadata().campaignId())
                                || lastComparison.candidateCampaignId().equals(report.metadata().campaignId())))
                                ? lastComparison : null;
                ReportExporter.exportMarkdownToFile(report, cmpForReport, target.toPath());
                showNotice("Rapport enregistré : " + target.getAbsolutePath());
            } catch (Exception ex) {
                showNotice("Erreur d'export : " + ex.getMessage());
            }
        }
    }

    private void showNotice(String msg) {
        statusNotice.setText(msg);
        statusNotice.setManaged(true);
        statusNotice.setVisible(true);
    }

    private static Label fieldLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("field-label");
        return l;
    }
}
