package mw.mapreduce.jobs.friendcount;

import mw.mapreduce.core.MWContext;
import mw.mapreduce.core.MWReducer;

/**
 * Reducer für friendcount.
 *
 * Erwartete Values pro ID:
 *   - N:<Name> (0 oder 1-mal; wenn mehrfach, wird der erste verwendet)
 *   - F:1      (beliebig oft; wird gezählt)
 *
 * Output:
 *   <Name>\t<#Freunde>
 *
 * Wichtig: '|' kommt in der Ausgabe nicht vor.
 */
public class MWFriendCountReducer extends MWReducer {

    @Override
    protected void reduce(String key,
                          Iterable<String> values,
                          MWContext<Iterable<String>> context) throws Exception {
        String name = null;
        int friendCount = 0;

        if (values != null) {
            for (String v : values) {
                if (v == null) {
                    continue;
                }

                if (v.startsWith("N:")) {
                    if (name == null) {
                        name = v.substring(2).trim();
                        // Sicherheitsmaßnahme: falls doch irgendwo '|' auftaucht
                        name = name.replace("|", "");
                    }
                } else if (v.startsWith("F:")) {
                    // Wir zählen jede Freundschaftszeile
                    friendCount++;
                }
            }
        }

        // Fallback, falls kein Name vorhanden ist
        if (name == null || name.isEmpty()) {
            name = "UNKNOWN(" + key + ")";
        }

        // Output-Key soll der Name sein, Value die Anzahl
        // -> keine Pipe in Output
        context.write(name, Integer.toString(friendCount));
    }
}

