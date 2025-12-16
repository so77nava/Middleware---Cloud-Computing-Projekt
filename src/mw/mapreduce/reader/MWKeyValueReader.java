package mw.mapreduce.reader;

import mw.mapreduce.util.MWPair;

import mw.mapreduce.util.MWSplitTextFileInput;
import java.io.IOException;
import java.io.Closeable;

public class MWKeyValueReader implements MWReader<MWPair<String, String>>, Closeable{
    /** Eingabestrom zum zeilenweisen Lesen des Textes. */
    private final MWSplitTextFileInput input;

    /** Zähler für die relative Zeilennummer (beginnt bei 1). */
    private long lineNumber = 0L;

    /**
     * Konstruktor zum Lesen einer ganzen Datei.
     *
     * @param filename Pfad zur Eingabedatei
     * @throws IOException bei I/O-Problemen
     */
    public MWKeyValueReader(String filename) throws IOException {
        this.input = new MWSplitTextFileInput(filename);
    }

    /**
     * Konstruktor zum Lesen eines bestimmten Dateiabschnitts.
     * Der zugrunde liegende MWSplitTextFileInput stellt sicher,
     * dass an vollständigen Zeilen begonnen und beendet wird.
     *
     * @param filename Pfad zur Eingabedatei
     * @param start    Startposition in Bytes
     * @param length   Länge des zu lesenden Bereichs in Bytes
     * @throws IOException bei I/O-Problemen
     */
    public MWKeyValueReader(String filename, long start, long length) throws IOException {
        this.input = new MWSplitTextFileInput(filename, start, length);
    }

    /**
     * Liest die nächste Zeile und wandelt sie in ein Schlüssel-Wert-Paar um.
     *
     * Format der Eingabezeile:
     *   key \t value
     *
     * Sonderfall:
     *   - Kein Tab vorhanden ODER
     *   - Teil vor dem Tab ist leer
     *   => Schlüssel = relative Zeilennummer (als String),
     *      Wert     = komplette Zeile.
     */
    @Override
    public MWPair<String, String> read() throws IOException {
        String line = input.readLine();
        if (line == null) {
            // Ende des Eingabestroms
            return null;
        }

        lineNumber++;

        String key;
        String value;

        int tabIndex = line.indexOf('\t');

        // Kein Tab gefunden oder Schlüsselteil ist leer -> Zeilennummer als Schlüssel
        if (tabIndex <= 0) {
            key = Long.toString(lineNumber);
            value = line;
        } else {
            key = line.substring(0, tabIndex);
            value = line.substring(tabIndex + 1);
        }

        return new MWPair<>(key, value);
    }

    /**
     * Schließt den zugrunde liegenden Input.
     */
    @Override
    public void close() throws IOException {
        input.close();
    }
}
