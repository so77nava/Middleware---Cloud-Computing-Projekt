package mw.mapreduce.core;

import java.io.IOException;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

/**
 * Kontext-Interface für Map- und Reduce-Tasks.
 *
 * Der Typ-Parameter VALUETYPE beschreibt den Typ der Werte,
 * die über den Reader eingelesen werden:
 *  - Map-Phase: VALUETYPE = String
 *  - Reduce-Phase: VALUETYPE = Iterable<String>
 *
 * Die Ausgabewerte sind immer einfache Strings (Key/Value-Paare).
 */
public interface MWContext<VALUETYPE> {

    /**
     * Liefert den Eingabe-Reader für diesen Task.
     *
     * @return Reader, der Schlüssel-Wert-Paare liefert
     */
    MWReader<MWPair<String, VALUETYPE>> getReader();

    /**
     * Schreibt ein Schlüssel-Wert-Paar in den Output dieses Tasks.
     *
     * @param key   Ausgabeschlüssel
     * @param value Ausgabewert
     * @throws IOException bei I/O-Problemen
     */
    void write(String key, String value) throws IOException;

    /**
     * Signalisiert, dass alle Ausgaben dieses Tasks abgeschlossen sind.
     * Implementierungen sollen hier Puffer flushen und Ressourcen schließen.
     *
     * @throws IOException bei I/O-Problemen
     */
    void outputComplete() throws IOException;
}
