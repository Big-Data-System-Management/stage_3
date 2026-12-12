package bdsm.automation.architecture.domain;

import bdsm.automation.architecture.model.Settings;

public final class Images {

    private static final String REGISTRY = "ghcr.io/big-data-system-management/";

    private Images() {
    }

    public static String worker(Settings settings) {
        return REGISTRY + "stage3-worker:" + settings.imageTag();
    }

    public static boolean isProjectImage(String image) {
        return image != null && image.startsWith(REGISTRY) && !image.contains(" ");
    }

    public static String books(Settings settings) {
        return REGISTRY + "stage3-books:" + settings.booksTag();
    }
}
