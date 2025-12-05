package mw.mapreduce.core;

import mw.mapreduce.reader.MWKeyValueReader;
import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

import java.io.IOException;
import java.util.Comparator;

public abstract class MWJob {
    public MWMapper createMapper() {
        return new MWMapper();
    }

    public MWReducer createReducer() {
        return new MWReducer();
    }

    public MWReader<MWPair<String,String>> createInputReader(String inputFile,long start , long length) throws IOException {
        return new MWKeyValueReader(inputFile,start,length);
    }
    public Comparator<MWPair<String,String>> getComparator() {
        return Comparator.comparing(MWPair::getKey);
    }
}
