package com.routecontee.app;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import static org.junit.Assert.*;

/** Le catalogue hors ligne ne doit annoncer ni département manquant ni audio inventé. */
public class LibraryCatalogTest {
    private Path assets() {
        Path p = Paths.get("src/main/assets");
        return Files.exists(p) ? p : Paths.get("app/src/main/assets");
    }
    private String read(String name) throws Exception { return new String(Files.readAllBytes(assets().resolve(name)), StandardCharsets.UTF_8); }
    @Test public void allMetropolitanDepartmentsAreListedOnce() throws Exception {
        Set<String> codes = new HashSet<>();
        String[] rows = read("departements-design.tsv").trim().split("\n");
        for (int i = 1; i < rows.length; i++) {
            String[] p = rows[i].split("\t"); assertTrue(p[0], p.length >= 3);
            assertTrue("Code unique : " + p[1], codes.add(p[1]));
        }
        assertEquals(96, codes.size()); assertTrue(codes.contains("2A")); assertTrue(codes.contains("2B")); assertTrue(codes.contains("85"));
    }
    @Test public void publishedCountsMatchBundledStoriesAndHaveCredits() throws Exception {
        List<Library.Department> departments = Library.departments(read("bibliotheque/departements.tsv"));
        Set<String> codes = new HashSet<>();
        for (Library.Department d : departments) {
            assertTrue(codes.add(d.code));
            List<Library.Story> stories = Library.stories(d.code, read("bibliotheque/" + d.code + ".tsv"));
            assertEquals(d.name, d.count, stories.size());
            assertTrue(d.name, Files.size(assets().resolve("bibliotheque/SOURCES-" + d.code + ".md")) > 0);
            Set<Long> ids = new HashSet<>();
            for (Library.Story s : stories) {
                assertTrue(s.poi.title, ids.add(s.poi.id)); assertTrue(s.poi.title, s.seconds > 0);
                assertFalse(s.poi.title.trim().isEmpty()); assertFalse(s.poi.text.trim().isEmpty());
                assertTrue(Math.abs(s.poi.lat) <= 90); assertTrue(Math.abs(s.poi.lon) <= 180);
            }
        }
        assertFalse(departments.isEmpty());
    }
}
