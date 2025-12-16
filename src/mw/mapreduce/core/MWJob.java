package mw.mapreduce.core;

import java.io.IOException;
import java.util.Comparator;

import mw.mapreduce.reader.MWKeyValueReader;
import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

/**
 * Beschreibt einen MapReduce-Job und fungiert als Factory
 * für Mapper, Reducer, Input-Reader und Comparator.
 */
public class MWJob {

    /**
     * Erzeugt eine neue Mapper-Instanz für diesen Job.
     *
     * Default: einfacher MWMapper (Identitäts-Mapper).
     */
    public MWMapper createMapper() {
        return new MWMapper();
    }

    /**
     * Erzeugt eine neue Reducer-Instanz für diesen Job.
     *
     * Default: einfacher MWReducer (Identitäts-Reducer).
     */
    public MWReducer createReducer() {
        return new MWReducer();
    }

    /**
     * Erzeugt einen Input-Reader für einen bestimmten Dateiabschnitt.
     *
     * @param inputFile Pfad zur Eingabedatei
     * @param start     Startposition (in Bytes) für diesen Split
     * @param length    Länge (in Bytes) für diesen Split
     *
     * Default: MWKeyValueReader über den angegebenen Dateiabschnitt.
     */
    public MWReader<MWPair<String, String>> createInputReader(String inputFile,
                                                              long start,
                                                              long length) throws IOException {
        return new MWKeyValueReader(inputFile, start, length);
    }

    /**
     * Comparator für die Sortierung der Schlüssel.
     *
     * Default: normale lexikographische String-Sortierung (aufsteigend).
     * Konkrete Jobs können hier z. B. numerisch oder absteigend sortieren.
     */
    public Comparator<String> getComparator() {
        return String::compareTo;
    }

    /**
     * Optional: Validierung oder Job-spezifische Initialisierung.
     * Default: keine Aktion.
     */
    public void validate() {
        // Default: nichts zu tun
    }
}
