package mw.mapreduce.core;

import java.io.IOException;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

/**
 * Basisklasse für alle Reducer in unserem MapReduce-Framework.
 *
 * Standardverhalten:
 *  - Liest aus dem Context-Reader Key -> Iterable<Values>,
 *  - ruft für jeden Schlüssel reduce(key, values, context) auf,
 *  - die Default-Implementierung von reduce(...) gibt alle Werte
 *    einzeln unter demselben Schlüssel wieder aus.
 *
 * Benutzerdefinierte Reducer sollen typischerweise nur reduce(...) überschreiben
 * und nicht run().
 */
public class MWReducer implements Runnable {

    /** Kontext dieses Reduce-Tasks (liefert Input und nimmt Output entgegen). */
    private MWContext<Iterable<String>> context;

    /**
     * Setzt den Kontext für diesen Reducer.
     * Muss vor Aufruf von run() gesetzt werden.
     *
     * @param context Reduce-Context mit Input-Reader und Output-Mechanismus
     */
    public void setContext(MWContext<Iterable<String>> context) {
        this.context = context;
    }

    /**
     * Hauptlogik des Reduce-Tasks:
     *  - liest gruppierte Eingabepaare (Key -> Iterable<Values>),
     *  - ruft reduce(...) für jede Gruppe auf,
     *  - signalisiert nach Abschluss outputComplete().
     *
     * Checked Exceptions werden in RuntimeExceptions verpackt.
     */
    @Override
    public void run() {
        if (context == null) {
            throw new IllegalStateException("MWReducer wurde ohne gesetzten Context gestartet");
        }

        MWReader<MWPair<String, Iterable<String>>> reader = context.getReader();

        try {
            MWPair<String, Iterable<String>> pair;
            // Solange der Reader Key -> Iterable<Values> liefert, reduce(...) aufrufen
            while ((pair = reader.read()) != null) {
                String key = pair.getKey();
                Iterable<String> values = pair.getValue();
                reduce(key, values, context);
            }

            // Nach erfolgreicher Verarbeitung aller Gruppen Ausgabekanal schließen
            context.outputComplete();

        } catch (IOException ioEx) {
            throw new RuntimeException("I/O-Fehler im Reduce-Task", ioEx);
        } catch (Exception ex) {
            throw new RuntimeException("Fehler in der Reduce-Funktion", ex);
        }
    }

    /**
     * Verarbeitet alle Werte zu einem Schlüssel.
     *
     * Default-Implementierung:
     *  - gibt jeden einzelnen Wert unter demselben Schlüssel wieder aus.
     *
     * Benutzerdefinierte Reducer überschreiben typischerweise nur diese Methode.
     *
     * @param key      Eingabeschlüssel
     * @param values   alle zugehörigen Werte als Iterable
     * @param context  Context zum Schreiben der Ausgabepaare
     * @throws Exception beliebige fachliche Fehler
     */
    protected void reduce(String key,
                          Iterable<String> values,
                          MWContext<Iterable<String>> context) throws Exception {
        if (values == null) {
            return;
        }
        for (String v : values) {
            context.write(key, v);
        }
    }
}

