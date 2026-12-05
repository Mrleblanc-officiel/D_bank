package com.banque.benchmark.ui.view;

import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.core.stats.LatencyStats;
import com.banque.benchmark.ui.service.ReportExporter;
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
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * Écran 4 : Analyse statistique et visuelle approfondie des résultats de benchmark.
 *
 * <p>Affiche les 6 indicateurs requis (Moyenne, Médiane, p95, Minimum, Maximum, Appels/s séquentiels)
 * ainsi que 4 visualisations complémentaires :
 * <ol>
 *   <li>Évolution de la latence par série (moyenne, médiane, p95) — met en évidence la dérive JIT.</li>
 *   <li>Distribution des latences (histogramme calculé à partir de {@code samples-*.csv}).</li>
 *   <li>Cadence séquentielle (appels/s) et temps de compilation JIT par série.</li>
 *   <li>Comparaison multi-campagnes / scénarios enregistrés.</li>
 * </ol>
 */
public final class AnalysisView {

    private final StudioState state;
    private final StudioBenchmarkService service;

    private final ComboBox<CampaignReport> campaignSelector = new ComboBox<>();
    private final Label kpiMean = new Label("—");
    private final Label kpiMedian = new Label("—");
    private final Label kpiP95 = new Label("—");
    private final Label kpiMin = new Label("—");
    private final Label kpiMax = new Label("—");
    private final Label kpiCallsPerSec = new Label("—");
    private final Label exportNotice = new Label();

    private final LineChart<String, Number> seriesLatencyChart;
    private final BarChart<String, Number> distributionHistogramChart;
    private final BarChart<String, Number> cadenceBySeriesChart;
    private final BarChart<String, Number> scenarioComparisonChart;

    private final ScrollPane root;

    public AnalysisView(StudioState state, StudioBenchmarkService service) {
        this.state = state;
        this.service = service;

        this.seriesLatencyChart = createLineChart("Évolution de la latence par série", "Série", "Latence (ms)");
        this.distributionHistogramChart = createBarChart(
                "Distribution des latences (échantillons bruts)", "Classe de latence (ms)", "Nombre d'appels", false);
        this.cadenceBySeriesChart = createBarChart(
                "Cadence séquentielle observée par série", "Série", "Appels / seconde (séquentiel)", false);
        this.scenarioComparisonChart = createBarChart(
                "Comparaison entre campagnes / scénarios", "Campagne", "Latence (ms)", true);

        this.root = buildLayout();
        bindState();
        refreshView();
    }

    public Node getView() {
        return root;
    }

    private ScrollPane buildLayout() {
        Label title = new Label("Analyse statistique et graphique");
        title.getStyleClass().add("page-title");
        Label subtitle = new Label(
                "Inspection détaillée des percentiles, de la distribution empirique et de l'évolution inter-séries.");
        subtitle.getStyleClass().add("page-subtitle");

        configureCampaignCombo();

        Button exportMdBtn = new Button("Exporter le rapport (.md)");
        exportMdBtn.getStyleClass().add("btn-secondary");
        exportMdBtn.setOnAction(e -> handleExportMarkdown());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox topBar = new HBox(12, new VBox(4, title, subtitle), spacer,
                new Label("Campagne analysée :"), campaignSelector, exportMdBtn);
        topBar.setAlignment(Pos.CENTER_LEFT);

        // Grille des 6 indicateurs statistiques obligatoires
        GridPane kpiGrid = new GridPane();
        kpiGrid.setHgap(12);
        kpiGrid.setVgap(12);
        for (int i = 0; i < 6; i++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(100.0 / 6.0);
            cc.setHgrow(Priority.ALWAYS);
            kpiGrid.getColumnConstraints().add(cc);
        }
        kpiGrid.add(statCard("MOYENNE", kpiMean, true), 0, 0);
        kpiGrid.add(statCard("MÉDIANE (p50)", kpiMedian, false), 1, 0);
        kpiGrid.add(statCard("PERCENTILE 95", kpiP95, false), 2, 0);
        kpiGrid.add(statCard("MINIMUM", kpiMin, false), 3, 0);
        kpiGrid.add(statCard("MAXIMUM", kpiMax, false), 4, 0);
        kpiGrid.add(statCard("APPELS / S (SÉQ.)", kpiCallsPerSec, false), 5, 0);

        exportNotice.getStyleClass().add("banner-info");
        exportNotice.setVisible(false);
        exportNotice.setManaged(false);
        exportNotice.setMaxWidth(Double.MAX_VALUE);

        // Ligne 1 de graphiques : Latence par série | Distribution des latences
        HBox chartsRow1 = new HBox(16, wrapChartCard(seriesLatencyChart), wrapChartCard(distributionHistogramChart));
        // Ligne 2 de graphiques : Cadence par série | Comparaison multi-campagnes
        HBox chartsRow2 = new HBox(16, wrapChartCard(cadenceBySeriesChart), wrapChartCard(scenarioComparisonChart));

        VBox container = new VBox(18, topBar, kpiGrid, exportNotice, chartsRow1, chartsRow2);
        container.getStyleClass().add("screen-container");

        ScrollPane sp = new ScrollPane(container);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("screen-scroll");
        return sp;
    }

    private void configureCampaignCombo() {
        campaignSelector.setPrefWidth(310);
        campaignSelector.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(CampaignReport item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null
                        : item.metadata().campaignId() + " [" + item.metadata().status() + "]");
            }
        });
        campaignSelector.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(CampaignReport item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "Aucune campagne"
                        : item.metadata().campaignId());
            }
        });
        campaignSelector.valueProperty().addListener((obs, oldV, selected) -> {
            if (selected != null && selected != state.getSelectedCampaign()) {
                state.setSelectedCampaign(selected);
            }
        });
    }

    private void bindState() {
        state.campaigns().addListener((ListChangeListener<CampaignReport>) c -> {
            campaignSelector.getItems().setAll(state.campaigns());
            if (state.getSelectedCampaign() != null) {
                campaignSelector.setValue(state.getSelectedCampaign());
            }
            refreshScenarioComparisonChart();
        });
        state.selectedCampaignProperty().addListener((obs, oldV, newV) -> {
            if (newV != null && campaignSelector.getValue() != newV) {
                campaignSelector.setValue(newV);
            }
            refreshView();
        });
    }

    private void refreshView() {
        campaignSelector.getItems().setAll(state.campaigns());
        CampaignReport report = state.getSelectedCampaign();

        seriesLatencyChart.getData().clear();
        distributionHistogramChart.getData().clear();
        cadenceBySeriesChart.getData().clear();
        refreshScenarioComparisonChart();

        if (report == null || report.series().isEmpty()) {
            kpiMean.setText("—");
            kpiMedian.setText("—");
            kpiP95.setText("—");
            kpiMin.setText("—");
            kpiMax.setText("—");
            kpiCallsPerSec.setText("—");
            distributionHistogramChart.setTitle("Distribution des latences (aucun échantillon)");
            return;
        }

        campaignSelector.setValue(report);
        List<SeriesResult> series = report.series();

        double avgMean = series.stream().mapToDouble(SeriesResult::meanMs).average().orElse(0.0);
        double avgMedian = series.stream().mapToDouble(SeriesResult::medianMs).average().orElse(0.0);
        double maxP95 = series.stream().mapToDouble(SeriesResult::p95Ms).max().orElse(0.0);
        double globalMin = series.stream().mapToDouble(SeriesResult::minMs).min().orElse(0.0);
        double globalMax = series.stream().mapToDouble(SeriesResult::maxMs).max().orElse(0.0);
        double avgCallsSec = series.stream().mapToDouble(SeriesResult::serialCallsPerSecond).average().orElse(0.0);

        kpiMean.setText(String.format(Locale.ROOT, "%.3f ms", avgMean));
        kpiMedian.setText(String.format(Locale.ROOT, "%.3f ms", avgMedian));
        kpiP95.setText(String.format(Locale.ROOT, "%.3f ms", maxP95));
        kpiMin.setText(String.format(Locale.ROOT, "%.3f ms", globalMin));
        kpiMax.setText(String.format(Locale.ROOT, "%.3f ms", globalMax));
        kpiCallsPerSec.setText(String.format(Locale.ROOT, "%.1f /s", avgCallsSec));

        // Graphique 1 : Moyenne, Médiane et p95 par série
        XYChart.Series<String, Number> sMean = new XYChart.Series<>();
        sMean.setName("Moyenne (ms)");
        XYChart.Series<String, Number> sMed = new XYChart.Series<>();
        sMed.setName("Médiane (ms)");
        XYChart.Series<String, Number> sP95 = new XYChart.Series<>();
        sP95.setName("p95 (ms)");
        XYChart.Series<String, Number> sCadence = new XYChart.Series<>();
        sCadence.setName("Appels/s séquentiels");

        for (SeriesResult s : series) {
            String key = "Série " + s.runIndex();
            sMean.getData().add(new XYChart.Data<>(key, s.meanMs()));
            sMed.getData().add(new XYChart.Data<>(key, s.medianMs()));
            sP95.getData().add(new XYChart.Data<>(key, s.p95Ms()));
            sCadence.getData().add(new XYChart.Data<>(key, s.serialCallsPerSecond()));
        }
        seriesLatencyChart.getData().addAll(sMean, sMed, sP95);
        cadenceBySeriesChart.getData().add(sCadence);

        // Graphique 2 : Histogramme chargé en tâche de fond depuis samples-*.csv
        if (report.samplesFile() != null) {
            distributionHistogramChart.setTitle("Chargement de la distribution…");
            CampaignReport expectedReport = report;
            service.loadSamplesForHistogramAsync(report.samplesFile(), 0, samplesNs -> {
                if (state.getSelectedCampaign() != expectedReport || samplesNs.length == 0) return;
                // Filtre au 99e percentile pour éviter qu'un seul pic extrême n'écrase toutes les barres visuelles
                LatencyStats fullStats = LatencyStats.fromNanoseconds(samplesNs);
                long capNs = Math.max(fullStats.p99Ns(), fullStats.p95Ns());
                long[] trimmed = java.util.Arrays.stream(samplesNs).filter(v -> v <= capNs).toArray();
                if (trimmed.length == 0) trimmed = samplesNs;

                LatencyStats.HistogramBin[] bins = LatencyStats.buildHistogramMs(trimmed, 14);
                XYChart.Series<String, Number> histSeries = new XYChart.Series<>();
                for (LatencyStats.HistogramBin bin : bins) {
                    String range = String.format(Locale.ROOT, "%.2f–%.2f", bin.lowerBoundMs(), bin.upperBoundMs());
                    histSeries.getData().add(new XYChart.Data<>(range, bin.count()));
                }
                distributionHistogramChart.setTitle(
                        "Distribution des latences (≤ p99 = " + String.format(Locale.ROOT, "%.2f ms", capNs / 1_000_000.0) + ")");
                distributionHistogramChart.getData().setAll(histSeries);
            }, err -> distributionHistogramChart.setTitle("Échantillons bruts indisponibles"));
        } else {
            distributionHistogramChart.setTitle("Aucun fichier samples-*.csv associé");
        }
    }

    private void refreshScenarioComparisonChart() {
        scenarioComparisonChart.getData().clear();
        List<CampaignReport> valid = state.campaigns().stream()
                .filter(r -> r.interRunSummary().isPresent())
                .limit(6)
                .toList();
        if (valid.isEmpty()) return;

        // Si une archive pré-correctif (> 50 ms) coexiste avec des campagnes < 10 ms, on privilégie l'échelle lisible
        boolean hasSub10Ms = valid.stream().anyMatch(r -> r.interRunSummary().orElseThrow().meanOfMeansMs() < 10.0);
        List<CampaignReport> plotted = hasSub10Ms
                ? valid.stream().filter(r -> r.interRunSummary().orElseThrow().meanOfMeansMs() < 50.0).toList()
                : valid;
        if (plotted.isEmpty()) plotted = valid;

        XYChart.Series<String, Number> meanBar = new XYChart.Series<>();
        meanBar.setName("Moyenne inter-séries (ms)");
        XYChart.Series<String, Number> medBar = new XYChart.Series<>();
        medBar.setName("Médiane inter-séries (ms)");

        for (CampaignReport r : plotted) {
            LatencyStats.InterRunSummary sum = r.interRunSummary().orElseThrow();
            String label = shorten(r.metadata().campaignId(), 20);
            meanBar.getData().add(new XYChart.Data<>(label, sum.meanOfMeansMs()));
            medBar.getData().add(new XYChart.Data<>(label, sum.medianOfMeansMs()));
        }
        scenarioComparisonChart.getData().addAll(meanBar, medBar);
    }

    private void handleExportMarkdown() {
        CampaignReport report = state.getSelectedCampaign();
        if (report == null) return;

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Exporter le rapport d'analyse Markdown");
        chooser.setInitialFileName("rapport-" + report.metadata().campaignId() + ".md");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Document Markdown (*.md)", "*.md"));
        Window win = root.getScene() != null ? root.getScene().getWindow() : null;
        File target = chooser.showSaveDialog(win);
        if (target != null) {
            try {
                ReportExporter.exportMarkdownToFile(report, null, target.toPath());
                exportNotice.setText("Rapport exporté avec succès : " + target.getAbsolutePath());
                exportNotice.setManaged(true);
                exportNotice.setVisible(true);
            } catch (Exception ex) {
                exportNotice.setText("Erreur lors de l'export : " + ex.getMessage());
                exportNotice.setManaged(true);
                exportNotice.setVisible(true);
            }
        }
    }

    private static VBox statCard(String label, Label value, boolean accent) {
        Label cap = new Label(label);
        cap.getStyleClass().add(accent ? "kpi-caption-light" : "kpi-caption");
        value.getStyleClass().add(accent ? "kpi-value-light" : "kpi-value");
        value.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");
        VBox box = new VBox(5, cap, value);
        box.getStyleClass().add(accent ? "kpi-card-accent" : "kpi-card");
        return box;
    }

    private static VBox wrapChartCard(Node chart) {
        VBox box = new VBox(chart);
        box.getStyleClass().add("card");
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private static LineChart<String, Number> createLineChart(String title, String xLabel, String yLabel) {
        CategoryAxis x = new CategoryAxis();
        x.setLabel(xLabel);
        NumberAxis y = new NumberAxis();
        y.setLabel(yLabel);
        LineChart<String, Number> chart = new LineChart<>(x, y);
        chart.setTitle(title);
        chart.setAnimated(false);
        chart.setPrefHeight(285);
        return chart;
    }

    private static BarChart<String, Number> createBarChart(
            String title, String xLabel, String yLabel, boolean showLegend) {
        CategoryAxis x = new CategoryAxis();
        x.setLabel(xLabel);
        NumberAxis y = new NumberAxis();
        y.setLabel(yLabel);
        BarChart<String, Number> chart = new BarChart<>(x, y);
        chart.setTitle(title);
        chart.setAnimated(false);
        chart.setLegendVisible(showLegend);
        chart.setPrefHeight(285);
        return chart;
    }

    private static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
