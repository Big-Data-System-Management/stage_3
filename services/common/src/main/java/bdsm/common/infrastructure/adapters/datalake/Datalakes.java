package bdsm.common.infrastructure.adapters.datalake;

import bdsm.common.architecture.ports.Datalake;
import bdsm.common.infrastructure.config.Config;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.UnaryOperator;

public final class Datalakes {

    private Datalakes() {
    }

    public static Datalake fromConfig() throws IOException {
        return fromConfig(Config.getPath("DATALAKE_PATH", "datalake"));
    }

    public static Datalake fromConfig(Path localRoot) throws IOException {
        return create(name -> Config.get(name, null), localRoot);
    }

    static Datalake create(UnaryOperator<String> settings, Path localRoot) throws IOException {
        String backend = valueOr(settings, "DATALAKE_BACKEND", "local").toLowerCase(Locale.ROOT);
        switch (backend) {
            case "local" -> {
                System.out.println("[Datalake] Local backend in " + localRoot.toAbsolutePath());
                return new TimeHierarchyDatalake(localRoot);
            }
            case "s3" -> {
                String endpoint = required(settings, "DATALAKE_S3_ENDPOINT");
                String bucket = valueOr(settings, "DATALAKE_S3_BUCKET", "datalake");
                String accessKey = required(settings, "DATALAKE_S3_ACCESS_KEY");
                String secretKey = required(settings, "DATALAKE_S3_SECRET_KEY");
                System.out.println("[Datalake] S3 backend, bucket " + bucket + " at " + endpoint);
                return new S3Datalake(endpoint, bucket, accessKey, secretKey);
            }
            default -> throw new IllegalStateException("DATALAKE_BACKEND must be local or s3, got: " + backend);
        }
    }

    private static String valueOr(UnaryOperator<String> settings, String name, String defaultValue) {
        String value = settings.apply(name);
        return value == null || value.isBlank() ? defaultValue : value.strip();
    }

    private static String required(UnaryOperator<String> settings, String name) {
        String value = settings.apply(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required when DATALAKE_BACKEND=s3");
        return value.strip();
    }
}
