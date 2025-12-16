package mw.mapreduce.jobs.MWFriendCountJob;

import mw.mapreduce.core.MWJob;
import mw.mapreduce.core.MWReducer;

public  class MWFriendCountJob extends MWJob {

    public MWReducer createReducer() {
        return new MWFriendCountJobReducer();
    }

}
