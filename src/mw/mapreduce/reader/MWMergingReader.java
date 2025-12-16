package mw.mapreduce.reader;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

import mw.mapreduce.util.MWPair;

/**
 * Liest aus mehreren vorsortierten Textdateien und liefert einen
 * global sortierten Strom von Schlüssel-Wert-Paaren.
 *
 * Jede Eingabedatei muss bereits nach Schlüssel sortiert sein
 * (gemäß dem übergebenen Comparator).
 */
public class MWMergingReader implements MWReader<MWPair<String, String>>, Closeable {

    /**
     * Interner Eintrag im Merge-Heap:
     * hält das aktuelle Paar einer Datei sowie den zugehörigen Reader.
     */
    private static class SourceEntry {
        final int index; // zur stabilen Sortierung bei gleichen Schlüsseln
        final MWKeyValueReader reader;
        MWPair<String, String> current;

        SourceEntry(int index, MWKeyValueReader reader, MWPair<String, String> current) {
            this.index = index;
            this.reader = reader;
            this.current = current;
        }
    }

    /** Comparator zum Vergleich der Schlüssel. */
    private final Comparator<String> keyComparator;

    /** Heap für das k-Wege-Merge über alle Eingabeströme. */
    private final PriorityQueue<SourceEntry> heap;

    /** Liste aller Reader, damit sie später geschlossen werden können. */
    private final List<MWKeyValueReader> readers;

    /**
     * Konstruktor.
     *
     * @param inputFiles    Liste der Pfade zu vorsortierten Eingabedateien
     * @param keyComparator Comparator zur Sortierung der Schlüssel
     * @throws IOException bei I/O-Problemen
     */
    public MWMergingReader(List<String> inputFiles,
                           Comparator<String> keyComparator) throws IOException {
        if (keyComparator == null) {
            throw new IllegalArgumentException("keyComparator darf nicht null sein");
        }
        this.keyComparator = keyComparator;
        this.readers = new ArrayList<>(inputFiles.size());

        // PriorityQueue mit Vergleich über die aktuellen Schlüssel
        this.heap = new PriorityQueue<>(inputFiles.size(), (a, b) -> {
            String keyA = a.current.getKey();
            String keyB = b.current.getKey();

            int cmp = this.keyComparator.compare(keyA, keyB);
            if (cmp != 0) {
                return cmp;
            }
            // stabiler Vergleich bei gleichen Schlüsseln: nach Index
            return Integer.compare(a.index, b.index);
        });

        // Für jede Datei einen Reader anlegen und erstes Element einlesen
        int idx = 0;
        for (String file : inputFiles) {
            MWKeyValueReader reader = new MWKeyValueReader(file);
            readers.add(reader);

            MWPair<String, String> first = reader.read();
            if (first != null) {
                heap.add(new SourceEntry(idx, reader, first));
            }
            idx++;
        }
    }

    /**
     * Liest das nächste global kleinste Schlüssel-Wert-Paar über alle
     * Eingabedateien hinweg. Gibt null zurück, wenn alle Daten verbraucht sind.
     */
    @Override
    public MWPair<String, String> read() throws IOException {
        if (heap.isEmpty()) {
            return null;
        }

        // Aktuell kleinstes Element aus dem Heap nehmen
        SourceEntry entry = heap.poll();
        MWPair<String, String> result = entry.current;

        // Nächstes Element aus demselben Reader nachladen
        MWPair<String, String> next = entry.reader.read();
        if (next != null) {
            entry.current = next;
            heap.add(entry);
        } else {
            // Reader hat keine Daten mehr -> wird nicht zurück in den Heap gelegt
            entry.current = null;
        }

        return result;
    }

    /**
     * Schließt alle zugrunde liegenden Reader.
     */
    @Override
    public void close() throws IOException {
        IOException firstException = null;
        for (MWKeyValueReader reader : readers) {
            try {
                reader.close();
            } catch (IOException ex) {
                if (firstException == null) {
                    firstException = ex;
                }
            }
        }
        heap.clear();

        if (firstException != null) {
            throw firstException;
        }
    }
}
