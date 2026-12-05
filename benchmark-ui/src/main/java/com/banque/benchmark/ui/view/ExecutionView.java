package com.banque.benchmark.ui.view;

import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.ui.service.StudioBenchmarkService;
import com.banque.benchmark.ui.state.StudioState;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.Locale;

/**
 * Écran 3 : Suivi en direct de l'exécution d'une campagne hors du thread JavaFX.
 *
 * <p>Affiche l'état de la campagne, la série en cours, le nombre d'appels effectués (échauffement + mesure),
 * la barre de progression globale, le temps écoulé, les erreurs éventuelles, le tableau des séries au fil de l'eau
 * et le bouton d'annulation coopérative.
 */
public final class ExecutionView {

    private final StudioState state;
    private final StudioBenchmarkService service;

    private final Label phaseLabel = new Label("En attente de lancement");
    private final Label runCounterLabel = new Label("0 / 0");
    private final Label callsCounterLabel = new Label("0 / 0");
    private final Label elapsedLabel = new Label("0,0 s");
    private final Label percentLabel = new Label("0 %");
    private final ProgressBar progressBar = new ProgressBar(0.0);
    private final Label errorBanner = new Label();

    private final Button cancelButton = new Button("Arrêter proprement la campagne");
    private final Button openAnalysisButton = new Button("Voir les graphiques d'analyse");
    private final TableView<SeriesResult> liveSeriesTable = new TableView<>();
    private final ListView<String> journalList = new ListView<>();

    private final ScrollPane root;

    public ExecutionView(StudioState state, StudioBenchmarkService service) {
        this.state = state;
        this.service = service;
        this.root = buildLayout();
        bindState();
    }

    public Node getView() {
        return root;
    }

    private ScrollPane buildLayout() {
        Label title = new Label("Exécution de la campagne en temps réel");
        title.getStyleClass().add("page-title");
        Label subtitle = new Label(
                "Les appels gRPC s'exécutent sur un thread dédié en arrière-plan ; chaque série validée est "
                        + "immédiatement sauvegardée sur disque.");
        subtitle.getStyleClass().add("page-subtitle");
        subtitle.setWrapText(true);

        cancelButton.getStyleClass().add("btn-danger");
        cancelButton.setDisable(true);
        cancelButton.setOnAction(e -> service.requestCancelActiveCampaign());

        openAnalysisButton.getStyleClass().add("btn-primary");
        openAnalysisButton.setOnAction(e -> state.navigateTo(StudioState.Screen.ANALYSIS));

        Region topSpacer = new Region();
        HBox.setHgrow(topSpacer, Priority.ALWAYS);
        HBox header = new HBox(12, new VBox(4, title, subtitle), topSpacer, cancelButton, openAnalysisButton);
        header.setAlignment(Pos.CENTER_LEFT);

        // Bandeau KPI temps réel
        GridPane liveGrid = new GridPane();
        liveGrid.setHgap(14);
        for (int i = 0; i < 4; i++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(25);
            cc.setHgrow(Priority.ALWAYS);
            liveGrid.getColumnConstraints().add(cc);
        }
        liveGrid.add(kpiBox("SÉRIE EN COURS", runCounterLabel), 0, 0);
        liveGrid.add(kpiBox("APPELS EFFECTUÉS (AVEC CHAUFFE)", callsCounterLabel), 1, 0);
        liveGrid.add(kpiBox("PROGRESSION GLOBALE", percentLabel), 2, 0);
        liveGrid.add(kpiBox("TEMPS ÉCOULÉ", elapsedLabel), 3, 0);

        // Carte de barre de progression
        phaseLabel.getStyleClass().add("section-title");
        progressBar.setMaxWidth(Double.MAX_VALUE);

        errorBanner.getStyleClass().add("banner-error");
        errorBanner.setWrapText(true);
        errorBanner.setMaxWidth(Double.MAX_VALUE);
        errorBanner.setVisible(false);
        errorBanner.setManaged(false);

        VBox progressCard = new VBox(10, phaseLabel, progressBar, errorBanner);
        progressCard.getStyleClass().add("card");

        // Tableau des séries validées en direct
        configureLiveSeriesTable();
        liveSeriesTable.setItems(state.liveSeriesResults());
        liveSeriesTable.setPrefHeight(220);
        liveSeriesTable.setPlaceholder(new Label("Aucune série achevée pour l'instant."));

        Label tableTitle = new Label("Séries enregistrées sur disque au fil de l'eau");
        tableTitle.getStyleClass().add("section-title");
        VBox tableCard = new VBox(10, tableTitle, liveSeriesTable);
        tableCard.getStyleClass().add("card");

        // Journal d'événements
        journalList.setItems(state.executionJournal());
        journalList.setPrefHeight(170);
        Label journalTitle = new Label("Journal d'exécution");
        journalTitle.getStyleClass().add("section-title");
        VBox journalCard = new VBox(10, journalTitle, journalList);
        journalCard.getStyleClass().add("card");

        VBox container = new VBox(16, header, liveGrid, progressCard, tableCard, journalCard);
        container.getStyleClass().add("screen-container");

        ScrollPane sp = new ScrollPane(container);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("screen-scroll");
        return sp;
    }

    private VBox kpiBox(String caption, Label valueLabel) {
        Label cap = new Label(caption);
        cap.getStyleClass().add("kpi-caption");
        valueLabel.getStyleClass().add("kpi-value");
        VBox box = new VBox(5, cap, valueLabel);
        box.getStyleClass().add("kpi-card");
        return box;
    }

    private void configureLiveSeriesTable() {
        TableColumn<SeriesResult, String> cRun = new TableColumn<>("Série");
        cRun.setCellValueFactory(d -> new SimpleStringProperty("Série " + d.getValue().runIndex()));
        cRun.setPrefWidth(80);

        TableColumn<SeriesResult, String> cCalls = new TableColumn<>("Appels");
        cCalls.setCellValueFactory(d -> new SimpleStringProperty(Integer.toString(d.getValue().calls())));
        cCalls.setPrefWidth(80);

        TableColumn<SeriesResult, String> cMean = new TableColumn<>("Moyenne (ms)");
        cMean.setCellValueFactory(d -> new SimpleStringProperty(fmt4(d.getValue().meanMs())));
        cMean.setPrefWidth(120);

        TableColumn<SeriesResult, String> cMed = new TableColumn<>("Médiane (ms)");
        cMed.setCellValueFactory(d -> new SimpleStringProperty(fmt4(d.getValue().medianMs())));
        cMed.setPrefWidth(120);

        TableColumn<SeriesResult, String> cP95 = new TableColumn<>("p95 (ms)");
        cP95.setCellValueFactory(d -> new SimpleStringProperty(fmt4(d.getValue().p95Ms())));
        cP95.setPrefWidth(110);

        TableColumn<SeriesResult, String> cMinMax = new TableColumn<>("Min / Max (ms)");
        cMinMax.setCellValueFactory(d -> new SimpleStringProperty(
                fmt4(d.getValue().minMs()) + " / " + fmt4(d.getValue().maxMs())));
        cMinMax.setPrefWidth(165);

        TableColumn<SeriesResult, String> cRate = new TableColumn<>("Appels/s séq.");
        cRate.setCellValueFactory(d -> new SimpleStringProperty(
                String.format(Locale.ROOT, "%.1f", d.getValue().serialCallsPerSecond())));
        cRate.setPrefWidth(120);

        TableColumn<SeriesResult, String> cJit = new TableColumn<>("JIT / GC client");
        cJit.setCellValueFactory(d -> new SimpleStringProperty(
                "+" + d.getValue().clientJitTimeMsDelta() + " ms / +" + d.getValue().clientGcTimeMsDelta() + " ms"));
        cJit.setPrefWidth(150);

        liveSeriesTable.getColumns().setAll(java.util.List.of(
                cRun, cCalls, cMean, cMed, cP95, cMinMax, cRate, cJit));
    }

    private void bindState() {
        phaseLabel.textProperty().bind(state.activePhaseLabelProperty());
        progressBar.progressProperty().bind(state.overallProgressProperty());

        state.currentRunProperty().addListener((o, a, b) -> updateCounters());
        state.totalRunsProperty().addListener((o, a, b) -> updateCounters());
        state.completedCallsProperty().addListener((o, a, b) -> updateCounters());
        state.totalPlannedCallsProperty().addListener((o, a, b) -> updateCounters());
        state.overallProgressProperty().addListener((o, a, frac) ->
                percentLabel.setText(String.format(Locale.FRANCE, "%.1f %%", frac.doubleValue() * 100.0)));
        state.elapsedMillisProperty().addListener((o, a, ms) ->
                elapsedLabel.setText(String.format(Locale.FRANCE, "%.1f s", ms.longValue() / 1000.0)));

        state.engineRunningProperty().addListener((o, a, running) -> {
            cancelButton.setDisable(!running);
            openAnalysisButton.setDisable(running);
        });

        state.lastErrorMessageProperty().addListener((o, a, msg) -> {
            boolean hasErr = msg != null && !msg.isBlank();
            errorBanner.setText(msg == null ? "" : msg);
            errorBanner.setManaged(hasErr);
            errorBanner.setVisible(hasErr);
        });
    }

    private void updateCounters() {
        runCounterLabel.setText(state.currentRunProperty().get() + " / " + state.totalRunsProperty().get());
        callsCounterLabel.setText(String.format(Locale.FRANCE, "%,d / %,d",
                state.completedCallsProperty().get(), state.totalPlannedCallsProperty().get()));
    }

    private static String fmt4(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }
}
