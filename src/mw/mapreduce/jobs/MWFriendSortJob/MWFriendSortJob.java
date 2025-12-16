package mw.mapreduce.jobs.MWFriendSortJob;

import mw.mapreduce.core.MWJob;
import mw.mapreduce.core.MWMapper;
import mw.mapreduce.util.MWPair;

import java.util.Comparator;

public class MWFriendSortJob extends MWJob {

    public MWMapper createMapper() {
        return new MWFriendSortMapper();
    }

    @Override
    public Comparator<String> getComparator(){
        return super.getComparator().reversed();
    }
}