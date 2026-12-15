package dev.essence.core.updatecheck;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.adventure.ComponentHolder;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public final class UpdateChecker {
    private static final String REPO = "Unanimous-Inc/essence";
    private static final String BRANCH = "main";

    private static final String LATEST_RELEASE_URL = "https://api.github.com/repos/" + REPO + "/releases/latest";
    // 0 = base for comparison, 1 = head for comparison - *not* the same as what this class calls them
    private static final String DISTANCE_URL = "https://api.github.com/repos/" + REPO + "/compare/{0}...{1}";
    private static final String RELEASES_URL = "https://github.com/" + REPO + "/releases";

    private final Essence ess;
    private final String versionIdentifier;
    private final String versionBranch;
    private final boolean devBuild;

    private long lastFetchTime = 0;
    private CompletableFuture<RemoteVersion> pendingDevFuture;
    private CompletableFuture<RemoteVersion> pendingReleaseFuture;
    private String latestRelease = null;
    private RemoteVersion cachedDev = null;
    private RemoteVersion cachedRelease = null;

    public UpdateChecker(Essence ess) {
        String identifier = "INVALID";
        String branch = "INVALID";
        boolean dev = false;

        final InputStream inputStream = UpdateChecker.class.getClassLoader().getResourceAsStream("release");
        if (inputStream != null) {
            final List<String> versionStr = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8)).lines().collect(Collectors.toList());
            if (versionStr.size() == 2) {
                if (versionStr.get(0).matches("\\d+\\.\\d+\\.\\d+-(?:dev|rc|beta|alpha)\\+\\d+-[0-9a-f]{7,40}")) {
                    identifier = versionStr.get(0).split("-")[2];
                    dev = true;
                } else {
                    identifier = versionStr.get(0);
                }
                branch = versionStr.get(1);
            }
        }

        this.ess = ess;
        this.versionIdentifier = identifier;
        this.versionBranch = branch;
        this.devBuild = dev;
    }

    public boolean isDevBuild() {
        return devBuild;
    }

    public CompletableFuture<RemoteVersion> fetchLatestDev() {
        if (cachedDev == null || System.currentTimeMillis() - lastFetchTime > 1800000L) {
            if (pendingDevFuture != null) {
                return pendingDevFuture;
            }
            final CompletableFuture<RemoteVersion> future = new CompletableFuture<>();
            pendingDevFuture = future;
            ess.runTaskAsynchronously(() -> {
                RemoteVersion result = new RemoteVersion(BranchStatus.ERROR);
                try {
                    result = fetchDistance(BRANCH, getVersionIdentifier());
                    cachedDev = result;
                } catch (RuntimeException e) {
                    // An empty or non-object 200 body makes the JSON accessors inside fetchDistance
                    // throw, and the release path below answers that with an ERROR status. Complete the
                    // future the same way: getVersionMessages joins it, so leaving it open would block
                    // every later /essence version and every joining player with essence.updatecheck.
                    e.printStackTrace();
                } finally {
                    // Clear the slot before completing, never after. A caller woken by the completion
                    // re-enters fetchLatestDev and reads pendingDevFuture here; clearing afterwards left
                    // a window where a failed fetch had completed but was still pending, so the next
                    // call returned the dead future and never refetched. Writing the clear first lets
                    // the future's happens-before edge publish it to the woken caller.
                    pendingDevFuture = null;
                    lastFetchTime = System.currentTimeMillis();
                    future.complete(result);
                }
            });
            return future;
        }
        return CompletableFuture.completedFuture(cachedDev);
    }

    public CompletableFuture<RemoteVersion> fetchLatestRelease() {
        if (cachedRelease == null || System.currentTimeMillis() - lastFetchTime > 1800000L) {
            if (pendingReleaseFuture != null) {
                return pendingReleaseFuture;
            }
            final CompletableFuture<RemoteVersion> future = new CompletableFuture<>();
            pendingReleaseFuture = future;
            ess.runTaskAsynchronously(() -> {
                RemoteVersion result = new RemoteVersion(BranchStatus.ERROR);
                catchBlock:
                try {
                    final HttpURLConnection connection = openConnection(LATEST_RELEASE_URL);

                    if (connection.getResponseCode() == HttpURLConnection.HTTP_NOT_FOUND) {
                        // Locally built?
                        result = new RemoteVersion(BranchStatus.UNKNOWN);
                        cachedRelease = result;
                        break catchBlock;
                    } else if (connection.getResponseCode() == HttpURLConnection.HTTP_INTERNAL_ERROR || connection.getResponseCode() == HttpURLConnection.HTTP_FORBIDDEN) {
                        // GitHub is down or rate limit exceeded
                        break catchBlock;
                    }

                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                        latestRelease = new Gson().fromJson(reader, JsonObject.class).get("tag_name").getAsString();
                        result = fetchDistance(latestRelease, releaseRef());
                        cachedRelease = result;
                    } catch (JsonSyntaxException | NumberFormatException e) {
                        e.printStackTrace();
                    }
                } catch (IOException | RuntimeException e) {
                    e.printStackTrace();
                } finally {
                    // Clear the slot before completing, never after, as fetchLatestDev does. A caller
                    // woken by the completion re-enters fetchLatestRelease and reads pendingReleaseFuture
                    // here; clearing afterwards left a window where a failed fetch had completed but was
                    // still pending, so the next call returned the dead future and never refetched.
                    pendingReleaseFuture = null;
                    lastFetchTime = System.currentTimeMillis();
                    future.complete(result);
                }
            });
            return future;
        }
        return CompletableFuture.completedFuture(cachedRelease);
    }

    public String getVersionIdentifier() {
        return versionIdentifier;
    }

    public String getVersionBranch() {
        return versionBranch;
    }

    public String getBuildInfo() {
        return "id:'" + getVersionIdentifier() + "' branch:'" + getVersionBranch() + "' isDev:" + isDevBuild();
    }

    public String getLatestRelease() {
        return latestRelease;
    }

    // Package-private so a test can force the release fetch to fail without reaching GitHub.
    HttpURLConnection openConnection(final String url) throws IOException {
        final HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.connect();
        return connection;
    }

    /**
     * A release build identifies itself by its version, and this repository tags releases with a
     * leading v, so the comparison has to ask for the tag rather than the bare version string.
     */
    private String releaseRef() {
        final String identifier = getVersionIdentifier();
        if (identifier.matches("\\d+\\.\\d+\\.\\d+.*")) {
            return "v" + identifier;
        }
        return identifier;
    }

    private RemoteVersion tryProcessDistance(final HttpURLConnection connection) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
            final JsonObject obj = new Gson().fromJson(reader, JsonObject.class);
            switch (obj.get("status").getAsString()) {
                case "identical": {
                    return new RemoteVersion(BranchStatus.IDENTICAL, 0);
                }
                case "ahead": {
                    return new RemoteVersion(BranchStatus.AHEAD, 0);
                }
                case "behind": {
                    return new RemoteVersion(BranchStatus.BEHIND, obj.get("behind_by").getAsInt());
                }
                case "diverged": {
                    return new RemoteVersion(BranchStatus.DIVERGED, obj.get("behind_by").getAsInt());
                }
                default: {
                    return new RemoteVersion(BranchStatus.UNKNOWN);
                }
            }
        } catch (JsonSyntaxException | NumberFormatException e) {
            e.printStackTrace();
            return new RemoteVersion(BranchStatus.ERROR);
        }
    }

    // Package-private so a test can force the dev fetch to fail without reaching GitHub.
    RemoteVersion fetchDistance(final String head, final String hash) {
        try {
            final HttpURLConnection connection = openConnection(MessageFormat.format(DISTANCE_URL, head, hash));

            if (connection.getResponseCode() == HttpURLConnection.HTTP_NOT_FOUND) {
                // Locally built?
                return new RemoteVersion(BranchStatus.UNKNOWN);
            } else if (connection.getResponseCode() == HttpURLConnection.HTTP_INTERNAL_ERROR || connection.getResponseCode() == HttpURLConnection.HTTP_FORBIDDEN) {
                // GitHub is down or we hit a local rate limit
                return new RemoteVersion(BranchStatus.ERROR);
            }

            return tryProcessDistance(connection);
        } catch (IOException e) {
            e.printStackTrace();
            return new RemoteVersion(BranchStatus.ERROR);
        }
    }

    public ComponentHolder[] getVersionMessages(final boolean sendLatestMessage, final boolean verboseErrors, final CommandSource source) {
        if (!ess.getSettings().isUpdateCheckEnabled()) {
            return new ComponentHolder[] {source.tlComponent("versionCheckDisabled")};
        }

        if (this.isDevBuild()) {
            final RemoteVersion latestDev = this.fetchLatestDev().join();
            switch (latestDev.getBranchStatus()) {
                case IDENTICAL: {
                    return sendLatestMessage ? new ComponentHolder[] {source.tlComponent("versionDevLatest")} : new ComponentHolder[] {};
                }
                case BEHIND: {
                    return new ComponentHolder[] {source.tlComponent("versionDevBehind", latestDev.getDistance()),
                            source.tlComponent("versionReleaseNewLink", RELEASES_URL)};
                }
                case AHEAD:
                case DIVERGED: {
                    return new ComponentHolder[] {source.tlComponent(latestDev.getDistance() == 0 ? "versionDevDivergedLatest" : "versionDevDiverged", latestDev.getDistance()),
                            source.tlComponent("versionDevDivergedBranch", this.getVersionBranch()) };
                }
                case UNKNOWN: {
                    return verboseErrors ? new ComponentHolder[] {source.tlComponent("versionCustom", this.getBuildInfo())} : new ComponentHolder[] {};
                }
                case ERROR: {
                    return new ComponentHolder[] {source.tlComponent(verboseErrors ? "versionError" : "versionErrorPlayer", this.getBuildInfo())};
                }
                default: {
                    return new ComponentHolder[] {};
                }
            }
        } else {
            final RemoteVersion latestRelease = this.fetchLatestRelease().join();
            switch (latestRelease.getBranchStatus()) {
                case IDENTICAL: {
                    return sendLatestMessage ? new ComponentHolder[] {source.tlComponent("versionReleaseLatest")} : new ComponentHolder[] {};
                }
                case BEHIND: {
                    return new ComponentHolder[] {source.tlComponent("versionReleaseNew", this.getLatestRelease()),
                            source.tlComponent("versionReleaseNewLink", RELEASES_URL + "/latest")};
                }
                case DIVERGED: //WhatChamp
                case AHEAD: //monkaW?
                case UNKNOWN: {
                    return verboseErrors ? new ComponentHolder[] {source.tlComponent("versionCustom", this.getBuildInfo())} : new ComponentHolder[] {};
                }
                case ERROR: {
                    return new ComponentHolder[] {source.tlComponent(verboseErrors ? "versionError" : "versionErrorPlayer", this.getBuildInfo())};
                }
                default: {
                    return new ComponentHolder[] {};
                }
            }
        }
    }

    static class RemoteVersion {
        private final BranchStatus branchStatus;
        private final int distance;

        RemoteVersion(BranchStatus branchStatus) {
            this(branchStatus, 0);
        }

        RemoteVersion(BranchStatus branchStatus, int distance) {
            this.branchStatus = branchStatus;
            this.distance = distance;
        }

        public BranchStatus getBranchStatus() {
            return branchStatus;
        }

        public int getDistance() {
            return distance;
        }
    }

    enum BranchStatus {
        IDENTICAL,
        AHEAD,
        BEHIND,
        DIVERGED,
        ERROR,
        UNKNOWN
    }
}
