package io.app.demo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** File CSV a cui si aggiungono righe. Il separatore è ";", quello di Excel in italiano. */
final class CsvFile {

    private CsvFile() {
    }

    /**
     * @param rows nome e valore di ogni colonna, nello stesso ordine in tutte le righe
     * @throws IllegalStateException se il file esiste già con altre colonne: i nuovi valori
     *                               finirebbero sotto l'intestazione sbagliata
     */
    static void append(Path file, List<Map<String, Object>> rows) throws IOException {
        List<String> lines = new ArrayList<>();
        String header = line(rows.getFirst().keySet());
        if (Files.notExists(file)) {
            Files.createDirectories(file.toAbsolutePath().getParent());
            lines.add(header);
        } else if (!header.equals(firstLine(file))) {
            throw new IllegalStateException("Il file " + file
                    + " ha colonne diverse: spostalo o rinominalo, poi ripeti la prova");
        }
        rows.forEach(row -> lines.add(line(row.values())));
        Files.write(file, lines, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static String firstLine(Path file) throws IOException {
        try (var lines = Files.lines(file)) {
            return lines.findFirst().orElse("");
        }
    }

    private static String line(Collection<?> values) {
        return values.stream().map(String::valueOf).map(CsvFile::escape)
                .collect(Collectors.joining(";"));
    }

    private static String escape(String value) {
        return value.matches("(?s).*[;\"\\r\\n].*") ? '"' + value.replace("\"", "\"\"") + '"' : value;
    }
}
