package mw.mapreduce.jobs.MWFriendExtractJob;

import mw.mapreduce.core.MWContext;
import mw.mapreduce.core.MWReducer;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

public class MWFriendExtractReducer extends MWReducer {

    @Override
    protected void reduce(String key, Iterable<String> values, MWContext<Iterable<String>> context) {
        Set<String> uniqueValues = new HashSet<>();
        for (String value : values) {
            uniqueValues.add(value);
        }
        try {
            for (String value : uniqueValues) {
                context.write(key, value);
            }
        } catch (IOException e) {
            System.out.printf("reduce %s couldn't be written to output file\n", key);
        }
    }
}

