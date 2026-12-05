package com.banque.client;

import com.banque.client.model.AccountEventNotification;
import com.banque.client.model.AccountView;
import com.banque.client.model.TransactionView;
import com.banque.client.util.Money;
import io.grpc.StatusRuntimeException;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.chart.PieChart;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * CONTRÔLEUR du tableau de bord (ÉTAPES 5a, 5b, 5c) : comptes, solde, historique en flux,
 * dépôt, retrait, virement, actualisation.
 * Règle : tout appel serveur se fait dans une Task (thread de fond) ; toute modification de
 * l'écran se fait sur le thread d'interface (setOnSucceeded, setOnFailed, Platform.runLater).
 */
public class DashboardController {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    @FXML private Label userLabel;
    @FXML private Label detailTitle;
    @FXML private Label balanceLabel;
    @FXML private Label messageLabel;
    @FXML private Button depositButton;
    @FXML private Button withdrawButton;
    @FXML private Button transferButton;
    @FXML private Button refreshButton;
    @FXML private ListView<AccountView> accountsList;
    @FXML private TableView<TransactionView> historyTable;
    @FXML private TableColumn<TransactionView, String> dateColumn;
    @FXML private TableColumn<TransactionView, String> typeColumn;
    @FXML private TableColumn<TransactionView, String> counterpartyColumn;
    @FXML private TableColumn<TransactionView, TransactionView> amountColumn; // la colonne reçoit toute la ligne (couleur selon le type)
    @FXML private TableColumn<TransactionView, String> balanceAfterColumn;
    @FXML private Label totalInLabel;
    @FXML private Label totalOutLabel;
    @FXML private Label transactionCountLabel;
    @FXML private PieChart cashFlowChart;

    private String selectedAccountId; // compte actuellement affiché
    private Task<Void> historyTask;   // lecture de flux en cours (annulée si on change de compte)
    private long historyGeneration;   // numéro de génération monotone : évite tout doublon entre 2 flux rapprochés
    private boolean busy;             // vrai pendant un dépôt / retrait / virement (évite le double clic)
    private long totalIncomingCents;  // agrégats incrémentaux : pas de relecture complète à chaque ligne du flux
    private long totalOutgoingCents;

    @FXML
    private void initialize() {
        userLabel.setText(Main.client().fullName());
        configureAccountsList();
        configureHistoryTable();
        refreshButtons();   // aucun compte sélectionné au départ : les boutons d'opération sont grisés
        loadAccounts(null, null);
        startRealtimeSubscription();
    }

    // ---------- configuration des composants ----------

    private void configureAccountsList() {
        // CellFactory : « comment dessiner UNE ligne de la liste ». Réutilisée pour chaque compte.
        accountsList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(AccountView account, boolean empty) {
                super.updateItem(account, empty); // appel obligatoire : gère la sélection et l'état interne
                if (empty || account == null) {
                    setGraphic(null);
                    return;
                }
                Label id = new Label(account.id());
                id.getStyleClass().add("account-id");
                Label balance = new Label("Disponible  " + Money.format(account.balance()));
                balance.getStyleClass().add("account-balance");
                setGraphic(new VBox(3, id, balance));
            }
        });
        accountsList.getSelectionModel().selectedItemProperty().addListener((obs, old, account) -> {
            if (account != null) showAccount(account);
        });
    }

    private void configureHistoryTable() {
        // CellValueFactory : « quelle valeur affiche cette colonne pour une ligne donnée ».
        dateColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().date().format(DATE_FORMAT)));
        typeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().typeLabel()));
        counterpartyColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().counterpartyLabel()));
        balanceAfterColumn.setCellValueFactory(c -> new SimpleStringProperty(Money.format(c.getValue().balanceAfter())));
        amountColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue()));
        amountColumn.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(TransactionView t, boolean empty) {
                super.updateItem(t, empty);
                getStyleClass().removeAll("amount-in", "amount-out"); // les cellules sont recyclées : on nettoie
                if (empty || t == null) {
                    setText(null);
                    return;
                }
                setText((t.isCredit() ? "+ " : "- ") + Money.format(t.amount()));
                getStyleClass().add(t.isCredit() ? "amount-in" : "amount-out");
            }
        });
    }

    // ---------- chargements (fond) ----------

    /**
     * Recharge la liste des comptes depuis le serveur (soldes à jour), puis resélectionne `preferredId`
     * (ou le premier compte si null / disparu). Resélectionner relance showAccount : le solde affiché ET
     * l'historique sont donc relus : c'est le « rafraîchissement des écrans » de l'étape 5c.
     * `messageAfter` (peut être null) est affiché une fois la sélection faite : sélectionner appelle
     * loadHistory, qui efface les messages, donc on affiche le nôtre APRÈS.
     */
    private void loadAccounts(String preferredId, String messageAfter) {
        Task<List<AccountView>> task = new Task<>() {
            @Override
            protected List<AccountView> call() { // thread de FOND
                return Main.client().listAccounts();
            }
        };
        task.setOnSucceeded(e -> { // thread d'INTERFACE
            List<AccountView> list = task.getValue();
            // On vide d'abord la sélection : sinon JavaFX peut garder l'ancien index et ne rien déclencher.
            accountsList.getSelectionModel().clearSelection();
            accountsList.getItems().setAll(list);
            if (list.isEmpty()) {
                selectedAccountId = null;
                historyTable.getItems().clear();
                balanceLabel.setText("—");
                refreshButtons();
                showMessage("Aucun compte pour cet utilisateur.");
                return;
            }
            int index = 0;
            for (int i = 0; i < list.size(); i++) if (list.get(i).id().equals(preferredId)) index = i;
            accountsList.getSelectionModel().select(index); // déclenche showAccount via l'écouteur
            if (messageAfter != null) showMessage(messageAfter, false);
        });
        task.setOnFailed(e -> handleError(task.getException()));
        runInBackground(task, "load-accounts");
    }

    private void showAccount(AccountView account) {
        selectedAccountId = account.id();
        refreshButtons();
        detailTitle.setText("Compte " + account.id());
        balanceLabel.setText(Money.format(account.balance()));
        loadHistory(account.id());
    }

    private void loadHistory(String accountId) {
        if (historyTask != null) historyTask.cancel(); // l'utilisateur a changé de compte ou actualisé : on abandonne l'ancien flux
        final long expectedGeneration = ++historyGeneration;
        historyTable.getItems().clear();
        resetAnalytics();
        hideMessage();

        Task<Void> task = new Task<>() {
            @Override
            protected Void call() { // thread de FOND : lit le flux gRPC, bloquant
                Main.client().streamHistory(accountId, transaction -> {
                    if (isCancelled()) return false;
                    Platform.runLater(() -> { // retour sur le thread d'INTERFACE pour ajouter la ligne
                        // Double garde-fou : même compte ET même génération de rechargement (zéro doublon)
                        if (expectedGeneration == historyGeneration && accountId.equals(selectedAccountId)) {
                            historyTable.getItems().add(transaction);
                            updateAnalytics(transaction);
                        }
                    });
                    return true;
                });
                return null;
            }
        };
        task.setOnFailed(e -> {
            if (!task.isCancelled()) {
                handleError(task.getException());
            }
        });
        historyTask = task;
        runInBackground(task, "load-history");
    }

    /**
     * Démarre l'abonnement gRPC aux signaux d'actualisation après authentification.
     * La notification sert UNIQUEMENT de signal : tous les soldes et mouvements affichés sont relus
     * depuis le serveur via {@link #loadAccounts(String, String)}.
     */
    private void startRealtimeSubscription() {
        Main.client().startEventSubscription(
                event -> Platform.runLater(() -> handleIncomingAccountEvent(event)),
                () -> Platform.runLater(() -> {
                    if (historyTask != null) historyTask.cancel();
                    Main.client().logout();
                    Main.showScreen("login.fxml");
                })
        );
    }

    private void handleIncomingAccountEvent(AccountEventNotification event) {
        if (!Main.client().isLoggedIn()) {
            return;
        }
        if (event.isInitialHandshake()) {
            // Si le flux vient de se reconnecter après une coupure réseau, on resynchronise l'écran avec le serveur
            if (event.reconnectedAfterOutage() && !busy) {
                loadAccounts(selectedAccountId, null);
            }
            return;
        }
        // Si une opération locale (dépôt, retrait, virement initié ici) est déjà en train de recharger,
        // son propre setOnSucceeded relira tout depuis le serveur.
        if (busy) {
            return;
        }
        String infoBanner = event.isIncomingTransfer()
                ? "Nouveau virement reçu sur le compte " + event.accountId() + " — solde et historique actualisés."
                : null;
        loadAccounts(selectedAccountId, infoBanner);
    }

    /** Réinitialise les indicateurs au changement de compte ou au rechargement de l'historique. */
    private void resetAnalytics() {
        totalIncomingCents = 0L;
        totalOutgoingCents = 0L;
        transactionCountLabel.setText("0");
        totalInLabel.setText(Money.format(0));
        totalOutLabel.setText(Money.format(0));
        cashFlowChart.getData().clear();
        cashFlowChart.setTitle("En attente des mouvements…");
    }

    /**
     * Met à jour les indicateurs à chaque transaction reçue par streaming.
     * Les totaux sont incrémentaux : on ne reparcourt pas tout l'historique à chaque message.
     */
    private void updateAnalytics(TransactionView transaction) {
        if (transaction.isCredit()) {
            totalIncomingCents = Math.addExact(totalIncomingCents, transaction.amount());
        } else {
            totalOutgoingCents = Math.addExact(totalOutgoingCents, transaction.amount());
        }

        totalInLabel.setText(Money.format(totalIncomingCents));
        totalOutLabel.setText(Money.format(totalOutgoingCents));
        transactionCountLabel.setText(Integer.toString(historyTable.getItems().size()));

        cashFlowChart.getData().clear();
        cashFlowChart.setTitle(null);
        if (totalIncomingCents > 0L) {
            cashFlowChart.getData().add(new PieChart.Data(
                    "Entrées · " + Money.format(totalIncomingCents), totalIncomingCents / 100.0));
        }
        if (totalOutgoingCents > 0L) {
            cashFlowChart.getData().add(new PieChart.Data(
                    "Sorties · " + Money.format(totalOutgoingCents), totalOutgoingCents / 100.0));
        }
        if (totalIncomingCents == 0L && totalOutgoingCents == 0L) {
            cashFlowChart.setTitle("Aucun mouvement pour le moment");
        }
    }

    // ---------- opérations : dépôt, retrait (5b), virement (5c), actualisation ----------

    @FXML
    private void handleDeposit() {
        String id = selectedAccountId;
        if (id == null) return;
        OperationDialogs.askAmount(owner(), "Dépôt", "Déposer sur le compte " + id, "Déposer")
                .ifPresent(cents -> runOperation(
                        "Dépôt de " + Money.format(cents) + " effectué sur " + id + ".",
                        () -> Main.client().deposit(id, cents)));
    }

    @FXML
    private void handleWithdraw() {
        String id = selectedAccountId;
        if (id == null) return;
        OperationDialogs.askAmount(owner(), "Retrait", "Retirer du compte " + id, "Retirer")
                .ifPresent(cents -> runOperation(
                        "Retrait de " + Money.format(cents) + " effectué sur " + id + ".",
                        () -> Main.client().withdraw(id, cents)));
    }

    @FXML
    private void handleTransfer() {
        String id = selectedAccountId;
        if (id == null) return;
        List<String> otherOwnAccounts = new ArrayList<>(); // propositions : mes AUTRES comptes
        for (AccountView a : accountsList.getItems()) if (!a.id().equals(id)) otherOwnAccounts.add(a.id());

        OperationDialogs.askTransfer(owner(), id, otherOwnAccounts).ifPresent(data -> runOperation(
                "Virement de " + Money.format(data.cents()) + " de " + id + " vers " + data.toAccount() + " effectué.",
                () -> {
                    Main.client().transfer(id, data.toAccount(), data.cents());
                    return null; // Callable doit renvoyer quelque chose : ici rien d'utile
                }));
    }

    /** Relit tout auprès du serveur (comptes, soldes, historique) : utile si un autre appareil a opéré entre-temps. */
    @FXML
    private void handleRefresh() {
        loadAccounts(selectedAccountId, null);
    }

    /**
     * Schéma commun aux trois opérations : on grise les boutons, l'appel part dans un thread de FOND,
     * puis (thread d'INTERFACE) succès -> on relit TOUT depuis le serveur et on affiche la confirmation ;
     * échec -> message d'erreur. On n'affiche jamais un solde calculé localement : l'écran montre
     * toujours la vérité du serveur.
     */
    private <T> void runOperation(String successMessage, Callable<T> action) {
        setBusy(true);
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception { // thread de FOND
                return action.call();
            }
        };
        task.setOnSucceeded(e -> { // thread d'INTERFACE
            setBusy(false);
            loadAccounts(selectedAccountId, successMessage);
        });
        task.setOnFailed(e -> {
            setBusy(false);
            handleError(task.getException());
        });
        runInBackground(task, "operation");
    }

    private void setBusy(boolean value) {
        busy = value;
        refreshButtons();
    }

    /** Les boutons d'opération sont actifs seulement s'il y a un compte sélectionné ET aucun appel en cours. */
    private void refreshButtons() {
        boolean disabled = busy || selectedAccountId == null;
        depositButton.setDisable(disabled);
        withdrawButton.setDisable(disabled);
        transferButton.setDisable(disabled);
        refreshButton.setDisable(busy);
    }

    private Window owner() {
        return historyTable.getScene().getWindow();
    }

    // ---------- erreurs et navigation ----------

    private void handleError(Throwable error) {
        if (error instanceof StatusRuntimeException ex) {
            switch (ex.getStatus().getCode()) {
                case UNAUTHENTICATED -> { // jeton expiré (30 min) : retour à l'écran de connexion
                    Main.client().logout();
                    Main.showScreen("login.fxml");
                }
                // Ces 3 codes portent un message MÉTIER voulu par le serveur ("Solde insuffisant", "Compte introuvable : ...")
                case INVALID_ARGUMENT, FAILED_PRECONDITION, NOT_FOUND -> showMessage(
                        ex.getStatus().getDescription() == null || ex.getStatus().getDescription().isBlank()
                                ? "Opération refusée." : ex.getStatus().getDescription());
                case UNAVAILABLE -> showMessage("Serveur injoignable.");
                case DEADLINE_EXCEEDED -> showMessage("Le serveur met trop de temps à répondre.");
                default -> showMessage("Erreur inattendue (" + ex.getStatus().getCode() + ").");
            }
        } else {
            showMessage("Erreur inattendue.");
        }
    }

    @FXML
    private void handleLogout() {
        if (historyTask != null) historyTask.cancel();
        Main.client().stopEventSubscription();
        Main.client().logout();
        Main.showScreen("login.fxml");
    }

    private void showMessage(String text) {
        showMessage(text, true);
    }

    /** Bandeau sous le titre : rouge pour une erreur, vert pour une confirmation. */
    private void showMessage(String text, boolean isError) {
        messageLabel.setText(text);
        messageLabel.getStyleClass().removeAll("error", "success"); // on retire l'ancien style avant de poser le bon
        messageLabel.getStyleClass().add(isError ? "error" : "success");
        messageLabel.setManaged(true);
        messageLabel.setVisible(true);
    }

    private void hideMessage() {
        messageLabel.setManaged(false);
        messageLabel.setVisible(false);
    }

    private static void runInBackground(Task<?> task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }
}
