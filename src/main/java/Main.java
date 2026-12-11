import org.knowm.xchart.BitmapEncoder;
import org.knowm.xchart.CategoryChart;
import org.knowm.xchart.CategoryChartBuilder;
import org.knowm.xchart.style.Styler;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

public class Main {

    private static final String CSV_PATH = "earthquakes.csv";
    private static final String DB_PATH = "earthquakes.db";

    public static void main(String[] args) {
        try {
            DatabaseManager db = new DatabaseManager(DB_PATH);
            db.initTables();

            List<Earthquake> earthquakes = db.loadAll();

            if (earthquakes.isEmpty()) {
                System.out.println("База пуста. Читаем CSV: " + CSV_PATH);
                File file = new File(CSV_PATH);
                if (!file.exists()) {
                    System.err.println("ОШИБКА: Файл " + CSV_PATH + " не найден в корне!");
                    return;
                }
                earthquakes = CsvParser.parse(CSV_PATH);
                System.out.println("Распарсено записей: " + earthquakes.size());

                System.out.println("Сохранение в SQLite (3-я нормальная форма)...");
                db.saveAll(earthquakes);
                System.out.println("Данные успешно сохранены в БД.");
            } else {
                System.out.println("Данные загружены из SQLite: " + earthquakes.size() + " записей.");
            }

            EarthquakeService service = new EarthquakeService(earthquakes);

            System.out.println("\n================ вариант 5, вывод ================");

            System.out.println("\n1) Количество землетрясений по годам:");
            Map<Integer, Long> byYear = service.getCountByYear();
            byYear.forEach((year, count) -> System.out.printf("  Год %d: %d землетрясений\n", year, count));

            ChartVisualizer.saveChart(byYear, "earthquakes_chart");
            System.out.println("-> Диаграмма сохранена: earthquakes_chart.png");

            System.out.println("\n2) Средняя магнитуда для штата 'West Virginia':");
            OptionalDouble avgMag = service.getAverageMagnitude("West Virginia");
            if (avgMag.isPresent()) {
                System.out.printf("  Результат: %.3f\n", avgMag.getAsDouble());
            } else {
                System.out.println("  Данные по штату не найдены.");
            }

            System.out.println("\n3) Штат с самым глубоким землетрясением в 2013 году:");
            Optional<String> deepestState = service.getDeepestEarthquakeState(2013);
            if (deepestState.isPresent()) {
                System.out.println("  Результат: " + deepestState.get());
            } else {
                System.out.println("  Данные за 2013 год отсутствуют.");
            }

            System.out.println("\n====================================================");

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static class State {
        private int id;
        private final String name;

        public State(int id, String name) {
            this.id = id;
            this.name = name;
        }

        public State(String name) {
            this.name = name;
        }

        public int getId() { return id; }
        public void setId(int id) { this.id = id; }
        public String getName() { return name; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof State s)) return false;
            return Objects.equals(name, s.name);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name);
        }
    }

    public static class Earthquake {
        private final String id;
        private final LocalDateTime dateTime;
        private final int year;
        private final double latitude;
        private final double longitude;
        private final double depth;
        private final double magnitude;
        private final State state;

        public Earthquake(String id, LocalDateTime dateTime, double latitude, double longitude,
                          double depth, double magnitude, State state) {
            this.id = id;
            this.dateTime = dateTime;
            this.year = dateTime != null ? dateTime.getYear() : 0;
            this.latitude = latitude;
            this.longitude = longitude;
            this.depth = depth;
            this.magnitude = magnitude;
            this.state = state;
        }

        public String getId() { return id; }
        public LocalDateTime getDateTime() { return dateTime; }
        public int getYear() { return year; }
        public double getLatitude() { return latitude; }
        public double getLongitude() { return longitude; }
        public double getDepth() { return depth; }
        public double getMagnitude() { return magnitude; }
        public State getState() { return state; }
    }

    public static class EarthquakeService {
        private final List<Earthquake> list;

        public EarthquakeService(List<Earthquake> list) {
            this.list = list;
        }

        public Map<Integer, Long> getCountByYear() {
            return list.stream()
                    .filter(e -> e.getYear() > 0)
                    .collect(Collectors.groupingBy(
                            Earthquake::getYear,
                            TreeMap::new,
                            Collectors.counting()
                    ));
        }

        public OptionalDouble getAverageMagnitude(String stateName) {
            return list.stream()
                    .filter(e -> e.getState() != null && e.getState().getName().equalsIgnoreCase(stateName))
                    .mapToDouble(Earthquake::getMagnitude)
                    .average();
        }

        public Optional<String> getDeepestEarthquakeState(int targetYear) {
            return list.stream()
                    .filter(e -> e.getYear() == targetYear)
                    .filter(e -> e.getState() != null)
                    .max(Comparator.comparingDouble(Earthquake::getDepth))
                    .map(e -> e.getState().getName());
        }
    }

    public static class DatabaseManager {
        private final String url;

        public DatabaseManager(String dbPath) {
            this.url = "jdbc:sqlite:" + dbPath;
        }

        public void initTables() throws SQLException {
            try (Connection conn = DriverManager.getConnection(url);
                 Statement stmt = conn.createStatement()) {

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS states (
                        id INTEGER PRIMARY KEY,
                        name TEXT UNIQUE NOT NULL
                    );
                """);

                stmt.execute("""
                    CREATE TABLE IF NOT EXISTS earthquakes (
                        id TEXT PRIMARY KEY,
                        date_time TEXT,
                        year INTEGER,
                        latitude REAL,
                        longitude REAL,
                        depth REAL,
                        magnitude REAL,
                        state_id INTEGER,
                        FOREIGN KEY (state_id) REFERENCES states(id)
                    );
                """);
            }
        }

        public void saveAll(List<Earthquake> earthquakes) throws SQLException {
            try (Connection conn = DriverManager.getConnection(url)) {
                conn.setAutoCommit(false);

                String stateSql = "INSERT OR IGNORE INTO states (id, name) VALUES (?, ?);";
                try (PreparedStatement pstmt = conn.prepareStatement(stateSql)) {
                    Set<State> states = new HashSet<>();
                    for (Earthquake eq : earthquakes) {
                        if (eq.getState() != null) states.add(eq.getState());
                    }
                    for (State s : states) {
                        pstmt.setInt(1, s.getId());
                        pstmt.setString(2, s.getName());
                        pstmt.addBatch();
                    }
                    pstmt.executeBatch();
                }

                String eqSql = """
                    INSERT OR REPLACE INTO earthquakes
                    (id, date_time, year, latitude, longitude, depth, magnitude, state_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?);
                """;
                try (PreparedStatement pstmt = conn.prepareStatement(eqSql)) {
                    for (Earthquake eq : earthquakes) {
                        pstmt.setString(1, eq.getId());
                        pstmt.setString(2, eq.getDateTime() != null ? eq.getDateTime().toString() : "");
                        pstmt.setInt(3, eq.getYear());
                        pstmt.setDouble(4, eq.getLatitude());
                        pstmt.setDouble(5, eq.getLongitude());
                        pstmt.setDouble(6, eq.getDepth());
                        pstmt.setDouble(7, eq.getMagnitude());
                        pstmt.setInt(8, eq.getState() != null ? eq.getState().getId() : 0);
                        pstmt.addBatch();
                    }
                    pstmt.executeBatch();
                }

                conn.commit();
            }
        }

        public List<Earthquake> loadAll() throws SQLException {
            List<Earthquake> list = new ArrayList<>();
            Map<Integer, State> states = new HashMap<>();

            try (Connection conn = DriverManager.getConnection(url);
                 Statement stmt = conn.createStatement()) {

                ResultSet rsStates = stmt.executeQuery("SELECT id, name FROM states;");
                while (rsStates.next()) {
                    states.put(rsStates.getInt("id"), new State(rsStates.getInt("id"), rsStates.getString("name")));
                }

                ResultSet rsEq = stmt.executeQuery("SELECT * FROM earthquakes;");
                while (rsEq.next()) {
                    String id = rsEq.getString("id");
                    String dtStr = rsEq.getString("date_time");
                    LocalDateTime dt = (dtStr != null && !dtStr.isBlank()) ? LocalDateTime.parse(dtStr) : null;
                    double lat = rsEq.getDouble("latitude");
                    double lon = rsEq.getDouble("longitude");
                    double depth = rsEq.getDouble("depth");
                    double mag = rsEq.getDouble("magnitude");
                    int stateId = rsEq.getInt("state_id");

                    list.add(new Earthquake(id, dt, lat, lon, depth, mag, states.get(stateId)));
                }
            }
            return list;
        }
    }

    public static class CsvParser {
        public static List<Earthquake> parse(String filePath) throws IOException {
            List<Earthquake> list = new ArrayList<>();
            Map<String, State> stateCache = new HashMap<>();
            int stateIdGen = 1;

            try (BufferedReader br = new BufferedReader(new FileReader(filePath, StandardCharsets.UTF_8))) {
                String headerLine = br.readLine();
                if (headerLine == null) return list;

                if (headerLine.startsWith("\uFEFF")) {
                    headerLine = headerLine.substring(1);
                }

                String[] headers = splitCsv(headerLine);
                Map<String, Integer> colIndex = new HashMap<>();
                for (int i = 0; i < headers.length; i++) {
                    colIndex.put(headers[i].trim().toLowerCase(), i);
                }

                System.out.println("Колонки в CSV: " + colIndex.keySet());

                String line;
                while ((line = br.readLine()) != null) {
                    if (line.isBlank()) continue;
                    try {
                        String[] cols = splitCsv(line);
                        String id = cols[colIndex.getOrDefault("id", 0)].trim();
                        double depth = Double.parseDouble(cols[colIndex.get("глубина в метрах")].trim().replace(",", "."));
                        double mag = Double.parseDouble(cols[colIndex.get("магнитуда")].trim().replace(",", "."));

                        String stateName = cols[colIndex.get("штат")].trim();
                        if (stateName.contains(",")) {
                            String[] parts = stateName.split(",");
                            stateName = parts[parts.length - 1].trim();
                        }

                        State state = stateCache.computeIfAbsent(stateName, State::new);
                        if (state.getId() == 0) {
                            state.setId(stateIdGen++);
                        }

                        String timeStr = cols[colIndex.get("время")].trim().replace("Z", "");
                        LocalDateTime dt = null;
                        try {
                            if (timeStr.contains("T")) {
                                dt = LocalDateTime.parse(timeStr.split("\\.")[0]);
                            } else {
                                dt = LocalDateTime.parse(timeStr.substring(0, 19), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                            }
                        } catch (Exception ignored) {
                        }

                        list.add(new Earthquake(id, dt, 0.0, 0.0, depth, mag, state));
                    } catch (Exception ignored) {
                    }
                }
            }
            return list;
        }

        private static String[] splitCsv(String line) {
            List<String> tokens = new ArrayList<>();
            StringBuilder sb = new StringBuilder();
            boolean inQuotes = false;
            for (char c : line.toCharArray()) {
                if (c == '\"') {
                    inQuotes = !inQuotes;
                } else if (c == ',' && !inQuotes) {
                    tokens.add(sb.toString());
                    sb.setLength(0);
                } else {
                    sb.append(c);
                }
            }
            tokens.add(sb.toString());
            return tokens.toArray(new String[0]);
        }
    }

    public static class ChartVisualizer {
        public static void saveChart(Map<Integer, Long> data, String fileName) throws IOException {
            if (data == null || data.isEmpty()) {
                System.err.println("Предупреждение: Нет данных для графика!");
                return;
            }

            List<Integer> xData = new ArrayList<>(data.keySet());
            List<Long> yData = new ArrayList<>(data.values());

            CategoryChart chart = new CategoryChartBuilder()
                    .width(1100)
                    .height(600)
                    .title("Количество землетрясений по годам")
                    .xAxisTitle("Год")
                    .yAxisTitle("Количество")
                    .theme(Styler.ChartTheme.Matlab)
                    .build();

            chart.getStyler().setXAxisLabelRotation(75);
//            chart.getStyler().setPlotGridVerticalLines(false);
            chart.getStyler().setLegendVisible(false);
            chart.getStyler().setAvailableSpaceFill(0.75);
            chart.addSeries("Землетрясения", xData, yData);

            BitmapEncoder.saveBitmap(chart, fileName, BitmapEncoder.BitmapFormat.PNG);
        }
    }
}