package com.banque.benchmark.ui.service;

import com.banque.benchmark.core.analysis.CampaignAnalyzer;
import com.banque.benchmark.core.model.CampaignMetadata;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.SeriesResult;
import com.banque.benchmark.core.stats.LatencyStats;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Générateur de rapports d'analyse Markdown en français (exportables depuis l'écran Historique ou Analyse
 * pour alimenter directement le compte rendu académique du TP).
 */
public final class ReportExporter {

    private ReportExporter() {}

    public static String buildMarkdownReport(CampaignReport report, CampaignAnalyzer.ComparisonResult optionalComparison) {
        if (report == null) {
            throw new IllegalArgumentException("Aucune campagne fournie pour l'export.");
        }
        CampaignMetadata m = report.metadata();
        StringBuilder md = new StringBuilder(2048);

        md.append("# DAOBANK Benchmark Studio — Rapport de campagne\n\n");
        md.append("- **Identifiant de campagne :** `").append(m.campaignId()).append("`\n");
        md.append("- **Statut :** `").append(m.status()).append("`\n");
        md.append("- **Scénario :** `").append(m.scenario()).append("`\n");
        md.append("- **Opération RPC mesurée :** `").append(m.rpcMethod()).append("`\n");
        md.append("- **Nature de la mesure :** `").append(m.measurementMode())
                .append("` (latence séquentielle de bout en bout d'un client unique, hors établissement de connexion)\n");
        md.append("- **Rapport généré le :** ")
                .append(OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)).append("\n\n");

        md.append("## 1. Conditions expérimentales et environnement\n\n");
        md.append("| Paramètre | Valeur |\n|---|---|\n");
        md.append("| Serveur cible | `").append(m.serverHost()).append(":").append(m.serverPort()).append("` |\n");
        md.append("| État déclaré du serveur | `").append(m.serverStateDeclared()).append("` |\n");
        md.append("| Compte bancaire interrogé | `").append(m.accountId()).append("` |\n");
        md.append("| Système client | ").append(m.clientOs()).append(" (").append(m.clientArch())
                .append(", ").append(m.clientCpuCores() > 0 ? m.clientCpuCores() + " cœurs" : "cœurs n/d").append(") |\n");
        md.append("| Version Java cliente | ").append(m.clientJavaVersion()).append(" — ").append(m.clientJvm()).append(" |\n");
        md.append("| Révision Git | `").append(m.gitCommit()).append("` |\n");
        md.append("| Appels d'échauffement / série | ")
                .append(m.warmupCallsPerRun() >= 0 ? m.warmupCallsPerRun() : "Non enregistré (archive)").append(" |\n");
        md.append("| Appels mesurés / série | ").append(m.measuredCallsPerRun()).append(" |\n");
        md.append("| Séries complétées | ").append(m.completedRuns()).append(" / ").append(m.plannedRuns())
                .append(" (").append(m.totalMeasuredCalls()).append(" appels mesurés au total) |\n");
        if (m.errorDetail() != null && !m.errorDetail().isBlank()) {
            md.append("| Détail d'incident / arrêt | ").append(m.errorDetail()).append(" |\n");
        }
        md.append("\n");

        if (report.interRunSummary().isPresent()) {
            LatencyStats.InterRunSummary sum = report.interRunSummary().get();
            md.append("## 2. Synthèse statistique inter-séries\n\n");
            md.append("| Indicateur | Valeur |\n|---|---|\n");
            md.append("| Moyenne des moyennes de série | **").append(fmt(sum.meanOfMeansMs())).append(" ms** |\n");
            md.append("| Médiane des moyennes de série | ").append(fmt(sum.medianOfMeansMs())).append(" ms |\n");
            md.append("| Série la plus rapide (moyenne min) | ").append(fmt(sum.minRunMeanMs())).append(" ms |\n");
            md.append("| Série la plus lente (moyenne max) | ").append(fmt(sum.maxRunMeanMs())).append(" ms |\n");
            md.append("| Écart-type inter-séries | ").append(fmt(sum.stdDevAcrossRunsMs())).append(" ms (CV ")
                    .append(String.format(Locale.ROOT, "%.1f %%", sum.cvAcrossRunsPercent())).append(") |\n");
            md.append("| Évolution Série 1 → Série ").append(sum.runCount()).append(" | ")
                    .append(String.format(Locale.ROOT, "%.1f %%", sum.firstToLastDriftPercent())).append(" |\n\n");
        }

        md.append("## 3. Détail par série mesurée\n\n");
        md.append("| Série | Appels | Total (ms) | Moyenne (ms) | Médiane (ms) | p95 (ms) | Min (ms) | Max (ms) | Appels/s séq. | JIT client (ms) | GC client (ms) |\n");
        md.append("|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        for (SeriesResult s : report.series()) {
            md.append("| ").append(s.runIndex())
                    .append(" | ").append(s.calls())
                    .append(" | ").append(String.format(Locale.ROOT, "%.2f", s.totalMs()))
                    .append(" | ").append(fmt(s.meanMs()))
                    .append(" | ").append(fmt(s.medianMs()))
                    .append(" | ").append(fmt(s.p95Ms()))
                    .append(" | ").append(fmt(s.minMs()))
                    .append(" | ").append(fmt(s.maxMs()))
                    .append(" | ").append(String.format(Locale.ROOT, "%.2f", s.serialCallsPerSecond()))
                    .append(" | ").append(s.clientJitTimeMsDelta() >= 0 ? "+" + s.clientJitTimeMsDelta() : "n/d")
                    .append(" | ").append(s.clientGcTimeMsDelta() >= 0 ? "+" + s.clientGcTimeMsDelta() : "n/d")
                    .append(" |\n");
        }
        md.append("\n");

        if (optionalComparison != null) {
            md.append("## 4. Comparaison avec une autre campagne\n\n");
            md.append("- ").append(optionalComparison.summaryFr()).append("\n");
            md.append("- **Conditions strictement comparables :** ")
                    .append(optionalComparison.strictlyComparableConditions() ? "Oui" : "Non (voir avertissements)").append("\n");
            if (!optionalComparison.methodologicalWarnings().isEmpty()) {
                md.append("- **Avertissements méthodologiques :**\n");
                for (String w : optionalComparison.methodologicalWarnings()) {
                    md.append("  - ").append(w).append("\n");
                }
            }
            md.append("\n");
        }

        md.append("## 5. Rappel méthodologique\n\n");
        md.append("Les valeurs ci-dessus représentent la latence séquentielle de bout en bout observée par un seul client ")
                .append("(transport HTTP/2 gRPC, réseau éventuel, intercepteur d'authentification et lecture H2). ")
                .append("La cadence `Appels/s séq.` est l'inverse de la durée moyenne d'un appel séquentiel et ne doit pas ")
                .append("être interprétée comme le débit maximal concurrent du serveur.\n");

        return md.toString();
    }

    public static void exportMarkdownToFile(
            CampaignReport report,
            CampaignAnalyzer.ComparisonResult optionalComparison,
            Path targetFile
    ) throws IOException {
        String content = buildMarkdownReport(report, optionalComparison);
        if (targetFile.getParent() != null) {
            Files.createDirectories(targetFile.getParent());
        }
        Files.writeString(targetFile, content, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }
}
