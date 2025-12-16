package mw.mapreduce.core;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

/**
 * Kontext für einen Map-Task.
 *
 * Verantwortlichkeiten:
 *  - Bereitstellung des Eingabe-Readers (getReader())
 *  - Entgegennahme von Map-Outputs (write())
 *  - Partitionierung der Outputs auf Reducer
 *  - Sortierung der Outputs pro Reducer
 *  - Schreiben der Zwischenergebnisse in Dateien bei outputComplete()
 */
public class MWMapContext implements MWContext<String> {

    /** Eingabe-Reader für diesen Mapper. */
    private final MWReader<MWPair<String, String>> reader;

    /** Präfix für Zwischendateien (z. B. Pfad + basename). */
    private final String tmpPrefix;

    /** Eindeutige ID dieses Map-Tasks. */
    private final int mapperId;

    /** Anzahl der Reducer (Partitionen). */
    private final int numReducers;

    /** Comparator für die Sortierung der Schlüssel. */
    private final Comparator<String> keyComparator;

    /**
     * Puffer für Zwischenergebnisse pro Reducer.
     * Index = Reducer-ID.
     */
    private final List<MWPair<String, String>>[] partitions;

    /** Flag, um Mehrfach-Aufrufe von outputComplete() zu vermeiden. */
    private boolean completed = false;

    /**
     * Konstruktor.
     *
     * @param reader        Eingabe-Reader für diesen Mapper
     * @param tmpPrefix     Präfix für Zwischendateien
     * @param mapperId      ID dieses Mappers
     * @param numReducers   Anzahl der Reducer
     * @param keyComparator Comparator für Schlüssel-Sortierung
     */
    @SuppressWarnings("unchecked")
    public MWMapContext(MWReader<MWPair<String, String>> reader,
                        String tmpPrefix,
                        int mapperId,
                        int numReducers,
                        Comparator<String> keyComparator) {
        if (reader == null) {
            throw new IllegalArgumentException("reader darf nicht null sein");
        }
        if (tmpPrefix == null) {
            throw new IllegalArgumentException("tmpPrefix darf nicht null sein");
        }
        if (numReducers <= 0) {
            throw new IllegalArgumentException("numReducers muss > 0 sein");
        }
        if (keyComparator == null) {
            throw new IllegalArgumentException("keyComparator darf nicht null sein");
        }

        this.reader = reader;
        this.tmpPrefix = tmpPrefix;
        this.mapperId = mapperId;
        this.numReducers = numReducers;
        this.keyComparator = keyComparator;

        this.partitions = (List<MWPair<String, String>>[])
                new List<?>[numReducers];
        for (int i = 0; i < numReducers; i++) {
            partitions[i] = new ArrayList<>();
        }
    }

    /**
     * Liefert den Eingabe-Reader für diesen Mapper.
     */
    @Override
    public MWReader<MWPair<String, String>> getReader() {
        return reader;
    }

    /**
     * Nimmt ein Schlüssel-Wert-Paar aus der Map-Funktion entgegen
     * und legt es in der passenden Partition (Reducer) ab.
     *
     * @param key   Ausgabeschlüssel
     * @param value Ausgabewert
     */
    @Override
    public void write(String key, String value) {
        if (completed) {
            throw new IllegalStateException("outputComplete() wurde bereits aufgerufen");
        }
        if (key == null) {
            key = "";
        }
        if (value == null) {
            value = "";
        }

        int partitionIndex = getPartition(key);
        partitions[partitionIndex].add(new MWPair<>(key, value));
    }

    /**
     * Berechnet die Partition (Reducer-ID) für einen gegebenen Schlüssel.
     *
     * Standard-Strategie:
     *   hash(key) mod numReducers
     */
    protected int getPartition(String key) {
        int hash = key.hashCode();
        // Nur positive Werte benutzen
        int positiveHash = hash & Integer.MAX_VALUE;
        return positiveHash % numReducers;
    }

    /**
     * Schreibt alle gepufferten Zwischenergebnisse in sortierter Form
     * in Zwischendateien und schließt alle Ressourcen.
     */
    @Override
    public void outputComplete() throws IOException {
        if (completed) {
            return; // idempotent
        }
        completed = true;

        // Für jede Partition: sortieren und in eigene Datei schreiben
        for (int reducerId = 0; reducerId < numReducers; reducerId++) {
            List<MWPair<String, String>> list = partitions[reducerId];
            if (list.isEmpty()) {
                continue; // keine Datei notwendig
            }

            // Sortierung nach Schlüssel (und optional nach Value als Tie-Breaker)
            list.sort((p1, p2) -> {
                int cmp = keyComparator.compare(p1.getKey(), p2.getKey());
                if (cmp != 0) {
                    return cmp;
                }
                // optionaler Tie-Breaker nach Value, um deterministische Ordnung zu erzielen
                return p1.getValue().compareTo(p2.getValue());
            });

            String filename = buildTempFilename(mapperId, reducerId);
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(filename))) {
                for (MWPair<String, String> pair : list) {
                    writer.write(pair.getKey());
                    writer.write('\t');
                    writer.write(pair.getValue());
                    writer.newLine();
                }
            }
        }
    }

    /**
     * Erzeugt den Dateinamen für eine bestimmte Mapper/Reducer-Kombination.
     *
     * Du kannst dieses Format nach Bedarf anpassen,
     * solange es konsistent mit deinem MWMapReduce-Treiber ist.
     */
    protected String buildTempFilename(int mapperId, int reducerId) {
        // Beispiel: <tmpprefix>-m<mapperId>-r<reducerId>.tmp
        return tmpPrefix + "-m" + mapperId + "-r" + reducerId + ".tmp";
    }
}
