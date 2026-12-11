package bdsm.common.infrastructure.process;

import java.util.function.IntConsumer;

public final class Startup {

    private Startup() {
    }

    public static void run(String service, Step step) {
        run(service, step, System::exit);
    }

    static void run(String service, Step step, IntConsumer exit) {
        try {
            step.run();
        } catch (Exception e) {
            System.err.printf("[%s] Startup failed, exiting: %s%n", service, e);
            e.printStackTrace();
            exit.accept(1);
        }
    }

    @FunctionalInterface
    public interface Step {
        void run() throws Exception;
    }
}
