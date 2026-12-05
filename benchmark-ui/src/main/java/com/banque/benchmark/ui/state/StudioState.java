package com.banque.benchmark.ui.state;

import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.SeriesResult;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.LongProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.nio.file.Path;

/**
 * État observable partagé entre les cinq écrans de DAOBANK Benchmark Studio.
 *
 * <p>Toutes les propriétés JavaFX exposées ici ne doivent être modifiées que sur le thread graphique
 * (JavaFX Application Thread). Les tâches de fond passent par {@code Platform.runLater(...)}.
 */
public final class StudioState {

    /** Sections de navigation principales (dans l'ordre exact de la feuille de route). */
    public enum Screen {
        DASHBOARD("Tableau de bord"),
        CONFIGURATION("Configuration"),
        EXECUTION("Exécution"),
        ANALYSIS("Analyse"),
        HISTORY("Historique");

        private final String titleFr;

        Screen(String titleFr) {
            this.titleFr = titleFr;
        }

        public String titleFr() {
            return titleFr;
        }
    }

    private final ObjectProperty<Screen> activeScreen = new SimpleObjectProperty<>(Screen.DASHBOARD);
    private final ObjectProperty<Path> workspaceResultsDirectory =
            new SimpleObjectProperty<>(Path.of("benchmark-results"));

    // Campagnes chargées (depuis benchmark-results, archives ou imports manuels)
    private final ObservableList<CampaignReport> campaigns = FXCollections.observableArrayList();
    private final ObjectProperty<CampaignReport> selectedCampaign = new SimpleObjectProperty<>();
    private final ObjectProperty<CampaignReport> comparisonBaseline = new SimpleObjectProperty<>();
    private final ObjectProperty<CampaignReport> comparisonCandidate = new SimpleObjectProperty<>();

    // État temps réel du moteur pendant une exécution
    private final BooleanProperty engineRunning = new SimpleBooleanProperty(false);
    private final StringProperty engineStatusLabel = new SimpleStringProperty("Prêt (aucune campagne en cours)");
    private final StringProperty activePhaseLabel = new SimpleStringProperty("En attente");
    private final IntegerProperty currentRun = new SimpleIntegerProperty(0);
    private final IntegerProperty totalRuns = new SimpleIntegerProperty(0);
    private final LongProperty completedCalls = new SimpleLongProperty(0L);
    private final LongProperty totalPlannedCalls = new SimpleLongProperty(0L);
    private final DoubleProperty overallProgress = new SimpleDoubleProperty(0.0);
    private final LongProperty elapsedMillis = new SimpleLongProperty(0L);
    private final StringProperty lastErrorMessage = new SimpleStringProperty("");

    private final ObservableList<SeriesResult> liveSeriesResults = FXCollections.observableArrayList();
    private final ObservableList<String> executionJournal = FXCollections.observableArrayList();

    public ObjectProperty<Screen> activeScreenProperty() { return activeScreen; }
    public Screen getActiveScreen() { return activeScreen.get(); }
    public void navigateTo(Screen screen) { activeScreen.set(screen); }

    public ObjectProperty<Path> workspaceResultsDirectoryProperty() { return workspaceResultsDirectory; }
    public Path getWorkspaceResultsDirectory() { return workspaceResultsDirectory.get(); }
    public void setWorkspaceResultsDirectory(Path dir) { workspaceResultsDirectory.set(dir); }

    public ObservableList<CampaignReport> campaigns() { return campaigns; }

    public ObjectProperty<CampaignReport> selectedCampaignProperty() { return selectedCampaign; }
    public CampaignReport getSelectedCampaign() { return selectedCampaign.get(); }
    public void setSelectedCampaign(CampaignReport report) { selectedCampaign.set(report); }

    public ObjectProperty<CampaignReport> comparisonBaselineProperty() { return comparisonBaseline; }
    public ObjectProperty<CampaignReport> comparisonCandidateProperty() { return comparisonCandidate; }

    public BooleanProperty engineRunningProperty() { return engineRunning; }
    public boolean isEngineRunning() { return engineRunning.get(); }

    public StringProperty engineStatusLabelProperty() { return engineStatusLabel; }
    public StringProperty activePhaseLabelProperty() { return activePhaseLabel; }
    public IntegerProperty currentRunProperty() { return currentRun; }
    public IntegerProperty totalRunsProperty() { return totalRuns; }
    public LongProperty completedCallsProperty() { return completedCalls; }
    public LongProperty totalPlannedCallsProperty() { return totalPlannedCalls; }
    public DoubleProperty overallProgressProperty() { return overallProgress; }
    public LongProperty elapsedMillisProperty() { return elapsedMillis; }
    public StringProperty lastErrorMessageProperty() { return lastErrorMessage; }

    public ObservableList<SeriesResult> liveSeriesResults() { return liveSeriesResults; }
    public ObservableList<String> executionJournal() { return executionJournal; }

    /** Ajoute ou remplace une campagne dans la liste globale (sans doublon sur campaignId). */
    public void upsertCampaign(CampaignReport report) {
        if (report == null) return;
        String id = report.metadata().campaignId();
        for (int i = 0; i < campaigns.size(); i++) {
            if (campaigns.get(i).metadata().campaignId().equals(id)) {
                campaigns.set(i, report);
                return;
            }
        }
        campaigns.add(0, report);
    }
}
