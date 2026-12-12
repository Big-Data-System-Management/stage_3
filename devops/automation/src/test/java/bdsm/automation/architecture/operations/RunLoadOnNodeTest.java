package bdsm.automation.architecture.operations;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class RunLoadOnNodeTest {

    @Test
    void theCpuOfTheWarmUpIsLeftOut() {
        List<double[]> samples = List.of(new double[]{1_000, 100}, new double[]{5_000, 40}, new double[]{7_000, 60});

        assertArrayEquals(new double[]{50, 60, 2}, RunLoadOnNode.cpu(samples, 5_000));
    }

    @Test
    void withoutSamplesAfterTheWarmUpItUsesThemAll() {
        List<double[]> samples = List.of(new double[]{1_000, 20}, new double[]{2_000, 40});

        assertArrayEquals(new double[]{30, 40, 2}, RunLoadOnNode.cpu(samples, 9_000));
        assertArrayEquals(new double[]{-1, -1, 0}, RunLoadOnNode.cpu(List.of(), 0));
    }
}
