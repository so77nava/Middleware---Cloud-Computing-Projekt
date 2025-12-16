package mw.mapreduce.jobs.friendsort;

import mw.mapreduce.core.MWContext;
import mw.mapreduce.core.MWMapper;

/**
 * Mapper für friendsort:
 * Input:  <ID>\t<#Freunde>
 * Output: <#Freunde>\t<ID>
 */
public class MWFriendSortMapper extends MWMapper {

    @Override
    protected void map(String key, String value, MWContext<String> context) throws Exception {
        // Defensive: null vermeiden
        if (key == null) {
            key = "";
        }
        if (value == null) {
            value = "";
        }

        String id = key;
        String numFriends = value.trim();

        // Ausgabe invertieren: Key=#Freunde, Value=ID
        context.write(numFriends, id);
    }
}

