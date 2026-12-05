package com.banque.benchmark.ui.view;

import com.banque.benchmark.ui.service.StudioBenchmarkService;
import com.banque.benchmark.ui.state.StudioState;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.Map;

/**
 * Cadre principal de navigation de DAOBANK Benchmark Studio : barre latérale gauche + zone centrale dynamique.
 */
public final class StudioMainShell {

    private final StudioState state;
    private final Map<StudioState.Screen, Node> screens = new EnumMap<>(StudioState.Screen.class);
    private final Map<StudioState.Screen, Button> navButtons = new EnumMap<>(StudioState.Screen.class);
    private final BorderPane root = new BorderPane();

    public StudioMainShell(StudioState state, StudioBenchmarkService service) {
        this.state = state;

        screens.put(StudioState.Screen.DASHBOARD, new StudioDashboardView(state, service).getView());
        screens.put(StudioState.Screen.CONFIGURATION, new ConfigurationView(state, service).getView());
        screens.put(StudioState.Screen.EXECUTION, new ExecutionView(state, service).getView());
        screens.put(StudioState.Screen.ANALYSIS, new AnalysisView(state, service).getView());
        screens.put(StudioState.Screen.HISTORY, new HistoryView(state, service).getView());

        root.getStyleClass().add("studio-root");
        root.setLeft(buildSidebar());
        root.setCenter(screens.get(StudioState.Screen.DASHBOARD));

        state.activeScreenProperty().addListener((obs, oldScreen, newScreen) -> {
            if (newScreen != null) {
                root.setCenter(screens.get(newScreen));
                updateActiveNavStyle(newScreen);
            }
        });
        updateActiveNavStyle(state.getActiveScreen());
    }

    public Parent getRoot() {
        return root;
    }

    private VBox buildSidebar() {
        Label badge = new Label("BS");
        badge.getStyleClass().add("studio-logo-badge");

        Label brandTitle = new Label("DAOBANK");
        brandTitle.getStyleClass().add("studio-brand-title");
        Label brandSub = new Label("Benchmark Studio");
        brandSub.getStyleClass().add("studio-brand-subtitle");

        HBox brandBox = new HBox(11, badge, new VBox(1, brandTitle, brandSub));
        brandBox.setAlignment(Pos.CENTER_LEFT);

        Label navCaption = new Label("ATELIER DE PERFORMANCE");
        navCaption.getStyleClass().add("nav-section-label");

        VBox menuBox = new VBox(5);
        for (StudioState.Screen screen : StudioState.Screen.values()) {
            Button btn = new Button(screen.titleFr());
            btn.setMaxWidth(Double.MAX_VALUE);
            btn.getStyleClass().add("nav-btn");
            btn.setOnAction(e -> state.navigateTo(screen));
            navButtons.put(screen, btn);
            menuBox.getChildren().add(btn);
        }

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        Label statusCap = new Label("ÉTAT DU MOTEUR");
        statusCap.getStyleClass().add("sidebar-status-caption");
        Label statusVal = new Label();
        statusVal.getStyleClass().add("sidebar-status-value");
        statusVal.textProperty().bind(state.engineStatusLabelProperty());

        VBox statusBox = new VBox(4, statusCap, statusVal);
        statusBox.getStyleClass().add("sidebar-status-box");

        VBox sidebar = new VBox(8, brandBox, navCaption, menuBox, spacer, statusBox);
        sidebar.getStyleClass().add("studio-sidebar");
        sidebar.setPrefWidth(245);
        sidebar.setMinWidth(225);
        return sidebar;
    }

    private void updateActiveNavStyle(StudioState.Screen active) {
        navButtons.forEach((screen, btn) -> {
            btn.getStyleClass().removeAll("nav-btn", "nav-btn-active");
            btn.getStyleClass().add(screen == active ? "nav-btn-active" : "nav-btn");
        });
    }
}
