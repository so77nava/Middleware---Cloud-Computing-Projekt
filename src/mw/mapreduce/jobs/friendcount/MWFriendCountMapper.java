package mw.mapreduce.jobs.friendcount;

import mw.mapreduce.core.MWContext;
import mw.mapreduce.core.MWMapper;

/**
 * Mapper für friendcount.
 *
 * Input:
 *   1) Freundschaft: <ID>\t<ID_Friend>
 *   2) Name:         <ID>\t|<Name>
 *
 * Output (vereinheitlicht für Reducer):
 *   - Name:     <ID>\tN:<Name>
 *   - Friend:   <ID>\tF:1
 */
public class MWFriendCountMapper extends MWMapper {

    @Override
    protected void map(String key, String value, MWContext<String> context) throws Exception {
        if (key == null) {
            return;
        }
        if (value == null) {
            value = "";
        }

        String id = key.trim();
        String v = value.trim();

        if (id.isEmpty()) {
            return;
        }

        // Namensdatensatz: value beginnt mit '|'
        if (v.startsWith("|")) {
            String name = v.substring(1).trim(); // Pipe entfernen
            if (!name.isEmpty()) {
                context.write(id, "N:" + name);
            }
            return;
        }

        // Sonst: Freundschaftsdatensatz (ID\tFriendID)
        // FriendID brauchen wir zum reinen Zählen nicht -> nur Marker ausgeben
        if (!v.isEmpty()) {
            context.write(id, "F:1");
        }
    }
}

