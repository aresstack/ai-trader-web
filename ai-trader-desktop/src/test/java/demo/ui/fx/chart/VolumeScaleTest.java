package demo.ui.fx.chart;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VolumeScaleTest {
    @Test void theLargestVolumeIsTheTopOfTheAxis() {
        double[] volumes = new double[500];
        for (int i = 0; i < volumes.length; i++) volumes[i] = 8_000 + i * 10;
        // A closing auction a hundred times a quiet minute belongs to the picture.
        volumes[499] = 900_000;
        assertEquals(900_000, VolumeScale.maximum(volumes));
    }

    @Test void aFigureFarBeyondAllOthersIsLeftOutOfTheScale() {
        double[] volumes = new double[512];
        for (int i = 0; i < volumes.length; i++) volumes[i] = 8_000 + i * 10;
        // The closing price of an index carries the volume of the whole day.
        volumes[511] = 11_025_045;
        assertEquals(8_000 + 510 * 10, VolumeScale.maximum(volumes));
    }

    @Test void fewBarsAreTakenAsTheyAre() {
        assertEquals(11_025_045, VolumeScale.maximum(new double[] {10_000, 12_000, 11_025_045}));
    }

    @Test void noVolumeGivesNoScale() {
        assertEquals(0, VolumeScale.maximum(new double[] {0, 0, 0}));
        assertEquals(0, VolumeScale.maximum(new double[0]));
    }
}
