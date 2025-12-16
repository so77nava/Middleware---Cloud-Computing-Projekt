package mw.mapreduce.jobs.friendcount;

import java.util.Comparator;

import mw.mapreduce.core.MWJob;
import mw.mapreduce.core.MWMapper;
import mw.mapreduce.core.MWReducer;

/**
 * Job-Factory für friendcount.
 */
public class MWFriendCountJob extends MWJob {

    @Override
    public MWMapper createMapper() {
        return new MWFriendCountMapper();
    }

    @Override
    public MWReducer createReducer() {
        return new MWFriendCountReducer();
    }

    @Override
    public Comparator<String> getComparator() {
        // Normale Sortierung nach ID (für die Gruppierung im ReduceReader)
        return String::compareTo;
    }
}

