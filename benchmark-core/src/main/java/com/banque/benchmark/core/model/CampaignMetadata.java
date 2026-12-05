package com.banque.benchmark.core.model;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.concurrent.TimeUnit;

/**
 * Métadonnées complètes décrivant les conditions expérimentales d'une campagne de benchmark.
 * Aucun secret (mot de passe ou jeton de session) n'y figure.
 */
public record CampaignMetadata(
        String campaignId,
        CampaignStatus status,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        String scenario,
        String rpcMethod,
        String measurementMode,
        String serverHost,
        int serverPort,
        String serverStateDeclared,
        String serverJavaVersion,
        String username,
        String accountId,
        String clientOs,
        String clientArch,
        int clientCpuCores,
        String clientJavaVersion,
        String clientJavaVendor,
        String clientJvm,
        String gitCommit,
        int warmupCallsPerRun,
        int measuredCallsPerRun,
        int plannedRuns,
        int deadlineSeconds,
        int completedRuns,
        long totalMeasuredCalls,
        String errorDetail
) {

    public static String detectCurrentClientOs() {
        return (System.getProperty("os.name", "inconnu") + " " + System.getProperty("os.version", "")).trim();
    }

    public static String detectCurrentJavaVersion() {
        return System.getProperty("java.version", "inconnue");
    }

    public static String detectCurrentJvm() {
        return System.getProperty("java.vm.name", "inconnue") + " ("
                + System.getProperty("java.vm.version", "") + ")";
    }

    public static String detectGitCommit() {
        try {
            Process p = new ProcessBuilder("git", "rev-parse", "--short", "HEAD")
                    .redirectErrorStream(true)
                    .start();
            if (!p.waitFor(2, TimeUnit.SECONDS) || p.exitValue() != 0) {
                return "inconnu";
            }
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line = r.readLine();
                return (line == null || line.isBlank()) ? "inconnu" : line.trim();
            }
        } catch (Exception e) {
            return "inconnu";
        }
    }
}
