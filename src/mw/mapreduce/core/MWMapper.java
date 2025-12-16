package mw.mapreduce.core;

import java.io.IOException;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

/**
 * Basisklasse für alle Mapper in unserem MapReduce-Framework.
 *
 * Standardverhalten:
 *  - Liest alle Eingabe-Key/Value-Paare aus dem Context-Reader.
 *  - Ruft für jedes Paar die Methode map(key, value, context) auf.
 *  - Die Default-Implementierung von map(...) schreibt das Paar unverändert weiter.
 *
 * Benutzerdefinierte Mapper sollen typischerweise nur map(...) überschreiben
 * und nicht run().
 */
public class MWMapper implements Runnable {

    /** Kontext dieses Map-Tasks (liefert Input und nimmt Output entgegen). */
    private MWContext<String> context;

    /**
     * Setzt den Kontext für diesen Mapper.
     * Muss vor Aufruf von run() gesetzt werden.
     *
     * @param context Map-Context mit Input-Reader und Output-Mechanismus
     */
    public void setContext(MWContext<String> context) {
        this.context = context;
    }

    /**
     * Hauptlogik des Map-Tasks:
     *  - liest Eingabepaare,
     *  - ruft map(...) für jedes Paar auf,
     *  - signalisiert nach Abschluss outputComplete().
     *
     * Checked Exceptions aus map()/write()/read() werden in RuntimeExceptions
     * verpackt, da die Runnable-Schnittstelle keine Exceptions zulässt.
     */
    @Override
    public void run() {
        if (context == null) {
            throw new IllegalStateException("MWMapper wurde ohne gesetzten Context gestartet");
        }

        MWReader<MWPair<String, String>> reader = context.getReader();

        try {
            MWPair<String, String> pair;
            // Solange der Reader Datensätze liefert, map(...) aufrufen
            while ((pair = reader.read()) != null) {
                String key = pair.getKey();
                String value = pair.getValue();
                map(key, value, context);
            }

            // Nach erfolgreicher Verarbeitung aller Einträge Ausgabekanal schließen
            context.outputComplete();

        } catch (IOException ioEx) {
            // I/O-Fehler im Reader oder Context-Output
            throw new RuntimeException("I/O-Fehler im Map-Task", ioEx);
        } catch (Exception ex) {
            // Allgemeine Fehler aus map(...)
            throw new RuntimeException("Fehler in der Map-Funktion", ex);
        }
    }

    /**
     * Verarbeitet ein einzelnes Eingabe-Key/Value-Paar.
     *
     * Default-Implementierung:
     *  - schreibt das Paar unverändert in den Output.
     *
     * Benutzerdefinierte Mapper überschreiben typischerweise nur diese Methode.
     *
     * @param key      Eingabeschlüssel
     * @param value    Eingabewert
     * @param context  Context zum Schreiben der Ausgabepaare
     * @throws Exception beliebige fachliche Fehler
     */
    protected void map(String key, String value, MWContext<String> context) throws Exception {
        context.write(key, value);
    }
}
