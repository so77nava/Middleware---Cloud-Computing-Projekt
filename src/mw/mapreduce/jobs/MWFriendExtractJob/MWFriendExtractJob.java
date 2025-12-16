package mw.mapreduce.jobs.MWFriendExtractJob;

import mw.mapreduce.core.MWJob;
import mw.mapreduce.core.MWMapper;
import mw.mapreduce.core.MWReducer;
import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

import java.io.IOException;

public class MWFriendExtractJob extends MWJob {

    @Override
    public MWMapper createMapper() {
        return new MWFriendExtractMapper();
    }

    @Override
    public MWReducer createReducer() {
        return new MWFriendExtractReducer();
    }

    @Override
    public MWReader<MWPair<String,String>> createInputReader(String inputFile, long start , long length) throws IOException {
        return new MWFriendExtractReader(inputFile,start,length);
    }
}
