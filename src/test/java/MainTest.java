import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.*;

public class MainTest {

    private Main.EarthquakeService service;

    @BeforeEach
    void setUp() {
        Main.State wv = new Main.State(1, "West Virginia");
        Main.State ca = new Main.State(2, "California");

        List<Main.Earthquake> dummyData = List.of(
                new Main.Earthquake("1", LocalDateTime.of(2013, 1, 1, 10, 0), 0, 0, 10.0, 3.0, wv),
                new Main.Earthquake("2", LocalDateTime.of(2013, 2, 1, 10, 0), 0, 0, 95.0, 4.0, ca),
                new Main.Earthquake("3", LocalDateTime.of(2013, 3, 1, 10, 0), 0, 0, 20.0, 5.0, wv),
                new Main.Earthquake("4", LocalDateTime.of(2014, 4, 1, 10, 0), 0, 0, 15.0, 2.5, ca)
        );

        service = new Main.EarthquakeService(dummyData);
    }

    @Test
    void testCountByYear() {
        Map<Integer, Long> byYear = service.getCountByYear();
        assertEquals(3, byYear.get(2013));
        assertEquals(1, byYear.get(2014));
    }

    @Test
    void testAverageMagnitudeWestVirginia() {
        OptionalDouble avg = service.getAverageMagnitude("West Virginia");
        assertTrue(avg.isPresent());
        assertEquals(4.0, avg.getAsDouble(), 0.001);
    }

    @Test
    void testDeepestStateIn2013() {
        Optional<String> state = service.getDeepestEarthquakeState(2013);
        assertTrue(state.isPresent());
        assertEquals("California", state.get());
    }
}