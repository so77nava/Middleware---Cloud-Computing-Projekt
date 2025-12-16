package mw.mapreduce.core;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

/**
 * Kontext für einen Reduce-Task.
 *
 * Verantwortlichkeiten:
 *  - Bereitstellung des Eingabe-Readers (getReader())
 *  - Entgegennahme von Reduce-Outputs (write())
 *  - Schreiben der finalen Ergebnisse in eine Ausgabedatei
 */
public class MWReduceContext implements MWContext<Iterable<String>> {

    /** Eingabe-Reader für diesen Reducer (Key -> Iterable<Values>). */
    private final MWReader<MWPair<String, Iterable<String>>> reader;

    /** Writer für die Ergebnisdatei. */
    private final BufferedWriter writer;

    /** Flag, um Mehrfach-Aufrufe von outputComplete() zu vermeiden. */
    private boolean completed = false;

    /**
     * Konstruktor.
     *
     * @param reader    Eingabe-Reader für diesen Reducer
     * @param outPrefix Präfix für Ausgabedateien
     * @param reducerId ID dieses Reducers
     * @throws IOException bei I/O-Problemen
     */
    public MWReduceContext(MWReader<MWPair<String, Iterable<String>>> reader,
                           String outPrefix,
                           int reducerId) throws IOException {
        if (reader == null) {
            throw new IllegalArgumentException("reader darf nicht null sein");
        }
        if (outPrefix == null) {
            throw new IllegalArgumentException("outPrefix darf nicht null sein");
        }

        this.reader = reader;

        String filename = buildOutputFilename(outPrefix, reducerId);
        this.writer = new BufferedWriter(new FileWriter(filename));
    }

    /**
     * Liefert den Eingabe-Reader für diesen Reducer.
     */
    @Override
    public MWReader<MWPair<String, Iterable<String>>> getReader() {
        return reader;
    }

    /**
     * Schreibt ein Ergebnis-Key/Value-Paar in die Ausgabedatei.
     *
     * @param key   Ausgabeschlüssel
     * @param value Ausgabewert
     */
    @Override
    public void write(String key, String value) throws IOException {
        if (completed) {
            throw new IllegalStateException("outputComplete() wurde bereits aufgerufen");
        }
        if (key == null) {
            key = "";
        }
        if (value == null) {
            value = "";
        }

        writer.write(key);
        writer.write('\t');
        writer.write(value);
        writer.newLine();
    }

    /**
     * Schließt die Ausgabedatei und sorgt dafür, dass alle Daten
     * persistiert wurden.
     */
    @Override
    public void outputComplete() throws IOException {
        if (completed) {
            return; // idempotent
        }
        completed = true;

        try {
            writer.flush();
        } finally {
            writer.close();
        }
    }

    /**
     * Erzeugt den Dateinamen für die Ergebnisdatei dieses Reducers.
     *
     * Du kannst dieses Format nach Bedarf anpassen.
     */
    protected String buildOutputFilename(String outPrefix, int reducerId) {
        // Beispiel: <outprefix>-r<reducerId>.out
        return outPrefix + "-r" + reducerId + ".out";
    }
}
