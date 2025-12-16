package mw.mapreduce.jobs.friendsort;

import java.util.Comparator;

import mw.mapreduce.core.MWJob;
import mw.mapreduce.core.MWMapper;
import mw.mapreduce.core.MWReducer;

/**
 * Job-Factory für friendsort.
 *
 * Verantwortlichkeiten:
 *  - Erzeugt Mapper/Reducer
 *  - Liefert Comparator für die Sortierung der Schlüssel (#Freunde) absteigend
 */
public class MWFriendSortJob extends MWJob {

    @Override
    public MWMapper createMapper() {
        return new MWFriendSortMapper();
    }

    @Override
    public MWReducer createReducer() {
        // Identitäts-Reducer ist ausreichend:
        // reduce(key=#Freunde, values=[ID1, ID2, ...]) -> gibt "#Freunde\tID" aus
        return new MWReducer();
    }

    @Override
    public Comparator<String> getComparator() {
        // Sortierung nach #Freunde numerisch ABSTEIGEND.
        // Bei nicht-numerischen Keys: fallback auf lexikographisch ABSTEIGEND.
        return (a, b) -> {
            Integer ia = tryParseInt(a);
            Integer ib = tryParseInt(b);

            if (ia != null && ib != null) {
                // absteigend
                return Integer.compare(ib, ia);
            }
            if (ia != null) {
                // Zahlen sollen vor Nicht-Zahlen kommen (bei absteigend sinnvoll)
                return -1;
            }
            if (ib != null) {
                return 1;
            }
            // Fallback: lexikographisch absteigend
            return b.compareTo(a);
        };
    }

    private static Integer tryParseInt(String s) {
        if (s == null) {
            return null;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
