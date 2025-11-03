package mw.path;

import java.util.Arrays;

/**
 * Ergebnisobjekt des Pfad-Dienstes.
 * Wird als JSON zurückgegeben.
 */
public class MWPath {
    // Öffentliche Felder genügen für (de-)Serialisierung mit Jersey/Jackson
    public String[] path;        // der kürzeste Pfad (IDs, inkl. startID und endID)
    public int numberOfIDs;      // wie viele verschiedene IDs sind im betrachteten Teilgraph enthalten
    public int numberOfCalls;    // wie viele Facebook-Service-Aufrufe wurden benötigt

    public MWPath() { } // für JSON

    public MWPath(String[] path, int numberOfIDs, int numberOfCalls) {
        this.path = path;
        this.numberOfIDs = numberOfIDs;
        this.numberOfCalls = numberOfCalls;
    }

    @Override
    public String toString() {
        return "MWPath{path=" + Arrays.toString(path)
                + ", numberOfIDs=" + numberOfIDs
                + ", numberOfCalls=" + numberOfCalls + "}";
    }
}
