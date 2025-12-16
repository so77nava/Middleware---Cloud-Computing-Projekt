package mw.mapreduce.jobs.friendextract;

import java.io.IOException;
import java.util.Comparator;

import mw.mapreduce.core.MWJob;
import mw.mapreduce.core.MWMapper;
import mw.mapreduce.core.MWReducer;
import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

/**
 * Job-Factory für friendextract.
 */
public class MWFriendExtractJob extends MWJob {

    @Override
    public MWMapper createMapper() {
        return new MWFriendExtractMapper();
    }

    @Override
    public MWReducer createReducer() {
        // Identitäts-Reducer reicht: gibt (Key -> Values) als einzelne Zeilen aus
        return new MWReducer();
    }

    @Override
    public Comparator<String> getComparator() {
        // IDs lexikographisch sortieren (aufsteigend)
        return String::compareTo;
    }

    @Override
    public MWReader<MWPair<String, String>> createInputReader(String inputFile,
                                                              long start,
                                                              long length) throws IOException {
        // Profilweiser Reader mit forceReadLine()-Logik
        return new MWFriendExtractProfileReader(inputFile, start, length);
    }
}
