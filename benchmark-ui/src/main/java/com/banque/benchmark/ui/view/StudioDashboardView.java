package com.banque.benchmark.ui.view;

import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.core.stats.LatencyStats;
import com.banque.benchmark.ui.service.StudioBenchmarkService;
import com.banque.benchmark.ui.state.StudioState;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;

/**
 * Écran 1 : Tableau de bord global de DAOBANK Benchmark Studio.
 *
 * <p>Présente en un coup d'œil : nombre de campagnes connues, nombre total d'appels mesurés,
 * dernière campagne, dernier résultat moyen/p95, statut temps réel du moteur et graphiques de synthèse.
 */
public final class StudioDashboardView {

    private final StudioState state;
    private final StudioBenchmarkService service;

    private final Label campaignCountValue = new Label("0");
    private final Label totalCallsValue = new Label("0");
    private final Label lastCampaignTitleValue = new Label("Aucune campagne");
    private final Label lastCampaignSubValue = new Label("Lancez une mesure ou importez un CSV");
    private final Label lastLatencyValue = new Label("—");
    private final Label lastLatencyHint = new Label("Moyenne inter-séries");
    private final Label engineStateBadge = new Label("Prêt");
    private final Label engineDetailLabel = new Label("Aucune exécution active");

    private final LineChart<String, Number> latestSeriesChart;
    private final BarChart<String, Number> recentCampaignsChart;

    private final ScrollPane root;

    public StudioDashboardView(StudioState state, StudioBenchmarkService service) {
        this.state = state;
        this.service = service;

        CategoryAxis xSeries = new CategoryAxis();
        xSeries.setLabel("Série");
        NumberAxis ySeries = new NumberAxis();
        ySeries.setLabel("Latence (ms)");
        this.latestSeriesChart = new LineChart<>(xSeries, ySeries);
        this.latestSeriesChart.setAnimated(false);
        this.latestSeriesChart.setPrefHeight(270);
        this.latestSeriesChart.setTitle("Profil par série — dernière campagne");

        CategoryAxis xCamp = new CategoryAxis();
        xCamp.setLabel("Campagne");
        NumberAxis yCamp = new NumberAxis();
        yCamp.setLabel("Moyenne (ms)");
        this.recentCampaignsChart = new BarChart<>(xCamp, yCamp);
        this.recentCampaignsChart.setAnimated(false);
        this.recentCampaignsChart.setLegendVisible(false);
        this.recentCampaignsChart.setPrefHeight(270);
        this.recentCampaignsChart.setTitle("Comparaison rapide des campagnes récentes");

        this.root = buildLayout();
        bindState();
        refreshMetrics();
    }

    public Node getView() {
        return root;
    }

    private ScrollPane buildLayout() {
        Label title = new Label("Tableau de bord des performances gRPC");
        title.getStyleClass().add("page-title");
        Label subtitle = new Label(
                "Vue synthétique des campagnes de latence séquentielle DAOBANK, de l'état du moteur et des derniers résultats.");
        subtitle.getStyleClass().add("page-subtitle");
        subtitle.setWrapText(true);

        Button newCampaignBtn = new Button("Nouvelle campagne");
        newCampaignBtn.getStyleClass().add("btn-primary");
        newCampaignBtn.setOnAction(e -> state.navigateTo(StudioState.Screen.CONFIGURATION));

        Button reloadBtn = new Button("Actualiser le dossier");
        reloadBtn.getStyleClass().add("btn-secondary");
        reloadBtn.setOnAction(e -> service.refreshWorkspaceCampaignsAsync(null));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(12, new VBox(4, title, subtitle), spacer, reloadBtn, newCampaignBtn);
        header.setAlignment(Pos.CENTER_LEFT);

        // Ligne des 4 cartes KPI principales
        GridPane kpiGrid = new GridPane();
        kpiGrid.setHgap(14);
        kpiGrid.setVgap(14);

        VBox kpi1 = createKpiCard("CAMPAGNES DISPONIBLES", campaignCountValue,
                new Label("Dossier actif + archives détectées"), false);
        VBox kpi2 = createKpiCard("TOTAL D'APPELS MESURÉS", totalCallsValue,
                new Label("Échantillons chronométrés cumulés"), false);
        VBox kpi3 = createKpiCard("DERNIÈRE CAMPAGNE", lastCampaignTitleValue, lastCampaignSubValue, false);
        VBox kpi4 = createKpiCard("DERNIER RÉSULTAT (MOYENNE)", lastLatencyValue, lastLatencyHint, true);

        for (int i = 0; i < 4; i++) {
            javafx.scene.layout.ColumnConstraints cc = new javafx.scene.layout.ColumnConstraints();
            cc.setPercentWidth(25);
            cc.setHgrow(Priority.ALWAYS);
            kpiGrid.getColumnConstraints().add(cc);
        }
        kpiGrid.add(kpi1, 0, 0);
        kpiGrid.add(kpi2, 1, 0);
        kpiGrid.add(kpi3, 2, 0);
        kpiGrid.add(kpi4, 3, 0);

        // Carte d'état du moteur
        Label engineSectionTitle = new Label("Statut du moteur de benchmark");
        engineSectionTitle.getStyleClass().add("section-title");
        engineStateBadge.getStyleClass().add("badge-ok");

        Button openExecBtn = new Button("Ouvrir l'écran Exécution");
        openExecBtn.getStyleClass().add("btn-secondary");
        openExecBtn.setOnAction(e -> state.navigateTo(StudioState.Screen.EXECUTION));

        Button openAnalysisBtn = new Button("Analyser la campagne sélectionnée");
        openAnalysisBtn.getStyleClass().add("btn-secondary");
        openAnalysisBtn.setOnAction(e -> state.navigateTo(StudioState.Screen.ANALYSIS));

        Region stSpacer = new Region();
        HBox.setHgrow(stSpacer, Priority.ALWAYS);
        HBox engineRow = new HBox(14, engineSectionTitle, engineStateBadge, engineDetailLabel,
                stSpacer, openExecBtn, openAnalysisBtn);
        engineRow.setAlignment(Pos.CENTER_LEFT);
        VBox engineCard = new VBox(engineRow);
        engineCard.getStyleClass().add("card");

        // Zone graphique double
        VBox leftChartCard = new VBox(8, latestSeriesChart);
        leftChartCard.getStyleClass().add("card");
        HBox.setHgrow(leftChartCard, Priority.ALWAYS);

        VBox rightChartCard = new VBox(8, recentCampaignsChart);
        rightChartCard.getStyleClass().add("card");
        HBox.setHgrow(rightChartCard, Priority.ALWAYS);

        HBox chartsRow = new HBox(16, leftChartCard, rightChartCard);

        Label methodBanner = new Label(
                "Rappel méthodologique : le moteur mesure la latence séquentielle de bout en bout d'un client unique "
                        + "(canal HTTP/2 ouvert et authentifié avant la mesure). La cadence affichée en appels/s "
                        + "correspond à 1000 / durée_série et non à un test de saturation multi-clients.");
        methodBanner.getStyleClass().add("banner-info");
        methodBanner.setWrapText(true);
        methodBanner.setMaxWidth(Double.MAX_VALUE);

        VBox container = new VBox(18, header, kpiGrid, engineCard, chartsRow, methodBanner);
        container.getStyleClass().add("screen-container");

        ScrollPane sp = new ScrollPane(container);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("screen-scroll");
        return sp;
    }

    private VBox createKpiCard(String captionText, Label mainValue, Label hintLabel, boolean accent) {
        Label cap = new Label(captionText);
        cap.getStyleClass().add(accent ? "kpi-caption-light" : "kpi-caption");
        mainValue.getStyleClass().add(accent ? "kpi-value-light" : "kpi-value");
        mainValue.setWrapText(true);
        hintLabel.getStyleClass().add(accent ? "kpi-hint-light" : "kpi-hint");
        hintLabel.setWrapText(true);

        VBox box = new VBox(6, cap, mainValue, hintLabel);
        box.getStyleClass().add(accent ? "kpi-card-accent" : "kpi-card");
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private void bindState() {
        state.campaigns().addListener((ListChangeListener<CampaignReport>) c -> refreshMetrics());
        state.selectedCampaignProperty().addListener((obs, oldV, newV) -> refreshMetrics());
        state.engineRunningProperty().addListener((obs, oldV, running) -> updateEngineBanner());
        state.engineStatusLabelProperty().addListener((obs, oldV, txt) -> updateEngineBanner());
    }

    private void updateEngineBanner() {
        engineStateBadge.getStyleClass().removeAll("badge-ok", "badge-warn", "badge-err");
        if (state.isEngineRunning()) {
            engineStateBadge.setText("EN COURS");
            engineStateBadge.getStyleClass().add("badge-warn");
        } else {
            engineStateBadge.setText("PRÊT");
            engineStateBadge.getStyleClass().add("badge-ok");
        }
        engineDetailLabel.setText(state.engineStatusLabelProperty().get());
    }

    private void refreshMetrics() {
        List<CampaignReport> list = state.campaigns();
        campaignCountValue.setText(Integer.toString(list.size()));

        long totalCalls = list.stream()
                .mapToLong(r -> r.metadata().totalMeasuredCalls())
                .sum();
        totalCallsValue.setText(String.format(Locale.FRANCE, "%,d", totalCalls));

        CampaignReport focus = state.getSelectedCampaign() != null
                ? state.getSelectedCampaign()
                : (list.isEmpty() ? null : list.get(0));

        latestSeriesChart.getData().clear();
        recentCampaignsChart.getData().clear();

        if (focus == null) {
            lastCampaignTitleValue.setText("Aucune");
            lastCampaignSubValue.setText("Configurez et lancez un benchmark");
            lastLatencyValue.setText("—");
            lastLatencyHint.setText("En attente de mesures");
            return;
        }

        lastCampaignTitleValue.setText(focus.metadata().scenario());
        lastCampaignTitleValue.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");
        lastCampaignSubValue.setText(focus.metadata().serverHost() + ":" + focus.metadata().serverPort()
                + " · " + focus.metadata().status());

        if (focus.interRunSummary().isPresent()) {
            LatencyStats.InterRunSummary sum = focus.interRunSummary().get();
            lastLatencyValue.setText(String.format(Locale.ROOT, "%.3f ms", sum.meanOfMeansMs()));
            lastLatencyHint.setText(String.format(Locale.ROOT,
                    "Médiane %.3f ms · Dérive S1→S%d : %.1f %%",
                    sum.medianOfMeansMs(), sum.runCount(), sum.firstToLastDriftPercent()));
        } else {
            lastLatencyValue.setText("Incomplet");
            lastLatencyHint.setText(focus.metadata().completedRuns() + " série(s) achevée(s)");
        }

        // Courbe moyenne + p95 par série pour la campagne mise en avant
        XYChart.Series<String, Number> meanSeries = new XYChart.Series<>();
        meanSeries.setName("Moyenne (ms)");
        XYChart.Series<String, Number> p95Series = new XYChart.Series<>();
        p95Series.setName("p95 (ms)");

        for (SeriesResult s : focus.series()) {
            String label = "S" + s.runIndex();
            meanSeries.getData().add(new XYChart.Data<>(label, s.meanMs()));
            p95Series.getData().add(new XYChart.Data<>(label, s.p95Ms()));
        }
        latestSeriesChart.setTitle("Profil par série — " + focus.metadata().campaignId());
        latestSeriesChart.getData().addAll(meanSeries, p95Series);

        // Histogramme comparatif jusqu'aux 6 campagnes les plus récentes (hors archives aberrantes > 50 ms si d'autres existent)
        XYChart.Series<String, Number> campBar = new XYChart.Series<>();
        int shown = 0;
        for (CampaignReport r : list) {
            if (r.interRunSummary().isEmpty()) continue;
            String shortId = r.metadata().campaignId();
            if (shortId.length() > 22) {
                shortId = shortId.substring(0, 22) + "…";
            }
            campBar.getData().add(new XYChart.Data<>(shortId, r.interRunSummary().get().meanOfMeansMs()));
            if (++shown >= 6) break;
        }
        recentCampaignsChart.getData().add(campBar);
    }
}
